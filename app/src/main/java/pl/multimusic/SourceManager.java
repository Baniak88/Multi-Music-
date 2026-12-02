package pl.multimusic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import static pl.multimusic.MusicProvider.*;

final class SourceManager implements AutoCloseable {
    record Health(String version, long latencyMs, boolean requestOk, String playback, String error, long blockedUntil) {}
    record Resolved(Item item, Stream stream) {}
    private static final long CACHE_MS = 180_000;
    private static final long CLOCK_MARGIN_MS = 15_000;

    private final Map<String, MusicProvider> providers = new LinkedHashMap<>();
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Map<Item, Cached> cache = new LinkedHashMap<>(128, .75f, true);
    private final ExecutorService io = Executors.newFixedThreadPool(16);
    private final ExecutorService queries = Executors.newFixedThreadPool(16);
    private final long timeoutMs;
    private final long cooldownMs;

    private static final class State {
        long latency = -1;
        boolean requestOk;
        String playback = "Nie sprawdzono";
        String error = "";
        int failures;
        long blockedUntil;
        boolean probing;
    }
    private record Cached(List<Stream> streams, long until) {}

    SourceManager(List<MusicProvider> list) { this(list, 7_000, 45_000); }

    SourceManager(List<MusicProvider> list, long timeoutMs, long cooldownMs) {
        this.timeoutMs = timeoutMs;
        this.cooldownMs = cooldownMs;
        list.forEach(provider -> {
            providers.put(provider.id(), provider);
            states.put(provider.id(), new State());
        });
    }

    Health health(String id) {
        State state = states.get(id);
        synchronized (state) {
            return new Health(providers.get(id).version(), state.latency, state.requestOk,
                state.playback, state.error, state.blockedUntil);
        }
    }

    void playback(Item item, boolean ready, String error) {
        State state = states.get(item.provider());
        synchronized (state) {
            state.playback = ready ? "Odtwarza" : "Błąd odtwarzania";
            if (!ready) state.error = error;
        }
    }

    List<List<Item>> search(String query, Kind kind, List<String> priority) throws InterruptedException {
        return search(query, List.of(kind), priority);
    }

    List<List<Item>> search(String query, List<Kind> kinds, List<String> priority) throws InterruptedException {
        List<Future<List<Item>>> pending = new ArrayList<>();
        for (Kind kind : kinds) {
            for (String id : priority) {
                MusicProvider provider = providers.get(id);
                if (provider != null) {
                    pending.add(queries.submit(() -> request(id, () -> provider.search(query, kind))));
                }
            }
        }
        List<Item> items = new ArrayList<>();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2 * timeoutMs + 900);
        try {
            for (Future<List<Item>> task : pending) {
                try {
                    items.addAll(task.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (ExecutionException | TimeoutException ignored) {
                    // Each provider reports independently through health().
                }
            }
            return Recordings.group(items);
        } finally {
            pending.forEach(task -> task.cancel(true));
        }
    }

    List<Item> contents(Item item) throws Exception {
        MusicProvider provider = providers.get(item.provider());
        return request(item.provider(), () -> provider.contents(item));
    }

    Resolved resolve(List<Item> alternatives, List<String> priority, Set<Item> excluded,
                     Item refresh, Quality quality) throws InterruptedException, IOException {
        List<Item> candidates = new ArrayList<>(new LinkedHashSet<>(alternatives));
        candidates.removeIf(item -> !priority.contains(item.provider()) || excluded.contains(item));
        if (refresh != null && candidates.remove(refresh)) candidates.add(0, refresh);
        else refresh = null;
        Item refreshCandidate = refresh;
        candidates.sort(Comparator.comparingInt(item -> item.equals(refreshCandidate) ? -1 : priority.indexOf(item.provider())));
        for (Item item : candidates) {
            try {
                return new Resolved(item, choose(item, item.equals(refreshCandidate), quality));
            } catch (InterruptedException interrupted) {
                throw interrupted;
            } catch (Exception unavailable) {
                // The item stays in the queue and can be retried after a network change.
            }
        }
        throw new IOException("Żadne włączone źródło nie udostępniło tego nagrania");
    }

    private Stream choose(Item item, boolean refresh, Quality quality) throws Exception {
        long now = System.currentTimeMillis();
        Cached saved;
        synchronized (cache) {
            if (refresh) cache.remove(item);
            saved = cache.get(item);
        }
        List<Stream> available = saved != null && saved.until > now ? usable(saved.streams) : List.of();
        if (available.isEmpty()) {
            available = usable(request(item.provider(), () -> providers.get(item.provider()).streams(item)));
            if (available.isEmpty()) {
                State state = states.get(item.provider());
                synchronized (state) {
                    state.playback = "Brak strumienia dla utworu";
                    state.error = "Brak publicznego strumienia";
                }
                throw new IOException("Brak publicznego strumienia");
            }
            synchronized (cache) {
                cache.put(item, new Cached(available, System.currentTimeMillis() + CACHE_MS));
                if (cache.size() > 128) cache.remove(cache.keySet().iterator().next());
            }
        }
        Comparator<Stream> byRate = Comparator.comparingInt(s -> s.kbps() > 0
            ? (quality == Quality.BEST ? s.kbps() : -s.kbps()) : Integer.MIN_VALUE);
        return available.stream().max(byRate).orElseThrow();
    }

    private List<Stream> usable(List<Stream> streams) {
        long margin = System.currentTimeMillis() + CLOCK_MARGIN_MS;
        return streams.stream().filter(s -> s.url().startsWith("https://")
            && (s.expiresAtMs() <= 0 || s.expiresAtMs() > margin)).collect(java.util.stream.Collectors.toList());
    }

    private <T> T request(String id, Callable<T> call) throws Exception {
        State state = states.get(id);
        boolean probe;
        synchronized (state) {
            probe = state.blockedUntil != 0;
            if (state.blockedUntil > System.currentTimeMillis() || (probe && state.probing)) {
                throw new IOException("Dostawca czasowo wstrzymany");
            }
            if (probe) state.probing = true;
        }
        long start = System.nanoTime();
        try {
            for (int attempt = 0; ; attempt++) {
                Future<T> task = io.submit(call);
                try {
                    T result = task.get(timeoutMs, TimeUnit.MILLISECONDS);
                    synchronized (state) {
                        state.latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                        state.requestOk = true;
                        state.failures = 0;
                        state.blockedUntil = 0;
                    }
                    return result;
                } catch (ExecutionException | TimeoutException failure) {
                    Throwable cause = failure instanceof ExecutionException ? failure.getCause() : failure;
                    boolean retryable = cause instanceof TimeoutException
                        || (cause instanceof IOException && !(cause instanceof HttpFailure http && !http.retryable()));
                    if (attempt == 0 && !probe && retryable) {
                        task.cancel(true);
                        Thread.sleep(250);
                        continue;
                    }
                    String message = cause instanceof TimeoutException ? "Przekroczono limit czasu"
                        : cause instanceof HttpFailure ? cause.getMessage() : cause.getClass().getSimpleName();
                    synchronized (state) {
                        state.latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                        state.requestOk = false;
                        state.error = message;
                        if (probe || ++state.failures >= 3) state.blockedUntil = System.currentTimeMillis() + cooldownMs;
                    }
                    throw new IOException(message, cause);
                } finally {
                    task.cancel(true);
                }
            }
        } finally {
            if (probe) synchronized (state) { state.probing = false; }
        }
    }

    static final class HttpFailure extends IOException {
        final int code;
        HttpFailure(int code) { super("HTTP " + code); this.code = code; }
        boolean retryable() { return code == 408 || code == 429 || code >= 500; }
    }

    @Override public void close() {
        queries.shutdownNow();
        io.shutdownNow();
    }
}
