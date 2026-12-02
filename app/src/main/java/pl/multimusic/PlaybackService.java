package pl.multimusic;

import android.app.PendingIntent;
import android.app.SearchManager;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.Nullable;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.*;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
import java.util.concurrent.*;

import static pl.multimusic.MusicProvider.*;

@UnstableApi
public final class PlaybackService extends MediaLibraryService {
    private static final String ROOT = "library";
    static final String OPEN = "pl.multimusic.OPEN";
    static final String SEARCH = "pl.multimusic.SEARCH";
    static final String RETRY = "pl.multimusic.RETRY";
    static final String NEXT = "pl.multimusic.NEXT";
    static final String PREVIOUS = "pl.multimusic.PREVIOUS";
    static final String SHUFFLE = "pl.multimusic.SHUFFLE";
    static final String REPEAT = "pl.multimusic.REPEAT";
    record Launch(List<List<Item>> queue, int index) {}
    record Snapshot(List<List<Item>> queue, int index, String source, String status, boolean shuffle, int repeat) {}
    static Launch pendingLaunch;
    static Snapshot snapshot = new Snapshot(List.of(), 0, "", "", false, Player.REPEAT_MODE_OFF);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService resolver = Executors.newSingleThreadExecutor();
    private AppGraph graph;
    private ExoPlayer player;
    private MediaLibrarySession session;
    private QueuePlayer sessionPlayer;
    private ConnectivityManager connectivity;
    private Future<?> pending;
    private long generation;
    private List<List<Item>> queue = List.of();
    private int index;
    private long resumeAt;
    private Item active;
    private List<Item> alternatives = List.of();
    private final Set<Item> excluded = new HashSet<>();
    private final Set<Item> refreshed = new HashSet<>();
    private boolean expanded;
    private boolean waitingForNetwork;
    private boolean shuffle;
    private int repeat;
    private long lastSavedPosition = Long.MIN_VALUE;
    private final Random random = new Random();
    private final ArrayDeque<Integer> history = new ArrayDeque<>();

    private final Runnable checkpoint = new Runnable() {
        @Override public void run() {
            if (player.isPlaying() && !queue.isEmpty()) {
                long position = player.getCurrentPosition();
                if (lastSavedPosition == Long.MIN_VALUE || Math.abs(position - lastSavedPosition) >= 8_000) {
                    remember(position);
                }
            }
            handler.postDelayed(this, 4_000);
        }
    };
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                handler.post(() -> {
                    if (waitingForNetwork && !queue.isEmpty()) {
                        resetCandidates();
                        resolve(null);
                    }
                });
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        graph = AppGraph.get(this);
        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY && active != null) {
                    graph.sources.playback(active, true, "");
                    publish("");
                } else if (state == Player.STATE_ENDED && active != null) {
                    if (repeat == Player.REPEAT_MODE_ONE) open(index, 0);
                    else next(true);
                }
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (active == null) return;
                resumeAt = player.getCurrentPosition();
                graph.sources.playback(active, false, error.getErrorCodeName());
                remember(resumeAt);
                if (!online()) {
                    waitingForNetwork = true;
                    publish("Brak internetu · oczekiwanie na połączenie");
                    return;
                }
                Item failed = active;
                if (refreshed.add(failed)) resolve(failed);
                else {
                    excluded.add(failed);
                    resolve(null);
                }
            }
            @Override public void onIsPlayingChanged(boolean playing) {
                if (!playing && active != null && !queue.isEmpty()) remember(player.getCurrentPosition());
            }
        });
        PendingIntent intent = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        sessionPlayer = new QueuePlayer(player);
        session = new MediaLibrarySession.Builder(this, sessionPlayer, new Browse())
            .setSessionActivity(intent).build();
        connectivity = getSystemService(ConnectivityManager.class);
        connectivity.registerDefaultNetworkCallback(networkCallback);
        Library.Resume saved = graph.library.resume();
        queue = saved.queue();
        index = Math.min(Math.max(0, saved.index()), Math.max(0, queue.size() - 1));
        resumeAt = Math.max(0, saved.position());
        shuffle = graph.library.shuffle();
        repeat = graph.library.repeat();
        publish("");
        handler.post(checkpoint);
    }

    private boolean online() {
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    @Override public MediaLibrarySession onGetSession(MediaSession.ControllerInfo controllerInfo) { return session; }

    private void playSearch(@Nullable String phrase) {
        if (phrase == null || phrase.isBlank()) return;
        String query = phrase.substring(0, Math.min(phrase.length(), 180));
        if (pending != null) pending.cancel(true);
        long ticket = ++generation;
        waitingForNetwork = false;
        publish("Wyszukiwanie utworu…");
        var priorities = graph.library.enabled();
        pending = resolver.submit(() -> {
            try {
                var tracks = graph.sources.search(query, Kind.TRACK, priorities);
                handler.post(() -> {
                    if (generation != ticket) return;
                    if (tracks.isEmpty()) publish("Brak wyników wyszukiwania");
                    else start(tracks, 0);
                });
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void start(List<List<Item>> items, int startIndex) {
        if (items.isEmpty() || startIndex < 0 || startIndex >= items.size()) return;
        queue = List.copyOf(items);
        history.clear();
        open(startIndex, 0);
    }

    private void open(int next, long position) {
        if (queue.isEmpty()) return;
        active = null;
        player.stop();
        player.clearMediaItems();
        index = next;
        resumeAt = position;
        resetCandidates();
        remember(position);
        resolve(null);
    }

    private void resetCandidates() {
        alternatives = queue.get(index);
        excluded.clear();
        refreshed.clear();
        expanded = false;
    }

    private void next(boolean automatic) {
        if (queue.isEmpty()) return;
        int next = index + 1;
        if (shuffle && queue.size() > 1) next = (index + 1 + random.nextInt(queue.size() - 1)) % queue.size();
        if (next >= queue.size()) {
            if (repeat == Player.REPEAT_MODE_ALL) next = 0;
            else {
                if (automatic) {
                    player.pause();
                    remember(0);
                    publish("Koniec kolejki");
                }
                return;
            }
        }
        history.push(index);
        open(next, 0);
    }

    private void previous() {
        if (queue.isEmpty()) return;
        if (active != null && player.getCurrentPosition() > 3_000) player.seekTo(0);
        else open(history.isEmpty() ? Math.max(index - 1, 0) : history.pop(), 0);
    }

    private void resolve(@Nullable Item refresh) {
        if (pending != null) pending.cancel(true);
        long ticket = ++generation;
        waitingForNetwork = !online();
        if (waitingForNetwork) {
            publish("Brak internetu · oczekiwanie na połączenie");
            return;
        }
        publish(refresh == null ? "Wybieranie źródła…" : "Odświeżanie strumienia…");
        var options = List.copyOf(alternatives);
        var ignored = Set.copyOf(excluded);
        var priorities = graph.library.enabled();
        var quality = graph.library.quality();
        Item target = queue.get(index).get(0);
        boolean discover = !expanded && !priorities.isEmpty() && !DeezerCatalog.ID.equals(target.provider());
        pending = resolver.submit(() -> {
            List<Item> found = options;
            try {
                SourceManager.Resolved result;
                try {
                    result = graph.sources.resolve(found, priorities, ignored, refresh, quality);
                } catch (java.io.IOException failure) {
                    if (!discover) throw failure;
                    found = new ArrayList<>(options);
                    String query = target.title() + " " + target.artist();
                    for (var group : graph.sources.search(query.trim(), Kind.TRACK, priorities)) {
                        for (Item item : group) if (Recordings.same(target, item) && !found.contains(item)) found.add(item);
                    }
                    if (found.equals(options)) throw failure;
                    result = graph.sources.resolve(found, priorities, ignored, null, quality);
                }
                var selected = result;
                var updated = found;
                handler.post(() -> {
                    if (ticket != generation) return;
                    expanded |= !updated.equals(options);
                    alternatives = updated;
                    active = selected.item();
                    var media = metadata(active, "playing", false).buildUpon()
                        .setUri(selected.stream().url()).setMimeType(selected.stream().mimeType());
                    boolean preview = DeezerCatalog.ID.equals(active.provider());
                    long limit = DeezerCatalog.PREVIEW_SECONDS * 1_000L;
                    if (preview) media.setClippingConfiguration(
                        new MediaItem.ClippingConfiguration.Builder().setEndPositionMs(limit).build());
                    player.setMediaItem(media.build(), preview ? Math.min(resumeAt, limit - 1) : resumeAt);
                    player.prepare();
                    player.play();
                    publish("Buforowanie…");
                });
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                handler.post(() -> {
                    if (ticket != generation) return;
                    waitingForNetwork = !online();
                    active = null;
                    publish(waitingForNetwork ? "Brak internetu · oczekiwanie na połączenie"
                        : "Utwór niedostępny · wybierz Ponów");
                });
            }
        });
    }

    private void remember(long position) {
        graph.library.remember(queue, index, position);
        lastSavedPosition = position;
    }

    private void publish(String status) {
        snapshot = new Snapshot(queue, index, active == null ? "" : active.provider(), status, shuffle, repeat);
        sessionPlayer.queueChanged();
    }

    private MediaItem metadata(Item item, String mediaId, boolean browsable) {
        String title = DeezerCatalog.ID.equals(item.provider()) && item.kind() == Kind.TRACK
            ? item.title() + " · próbka Deezer" : item.title();
        var fields = new MediaMetadata.Builder().setTitle(title).setArtist(item.artist())
            .setIsBrowsable(browsable).setIsPlayable(!browsable)
            .setMediaType(browsable ? MediaMetadata.MEDIA_TYPE_PLAYLIST : MediaMetadata.MEDIA_TYPE_MUSIC);
        if (item.artwork().startsWith("https://")) fields.setArtworkUri(Uri.parse(item.artwork()));
        return new MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(fields.build()).build();
    }

    private MediaItem folder(String name, String id) {
        return metadata(new Item("", id, Kind.PLAYLIST, name, "", 0, "", "", ""), id, true);
    }

    private final class QueuePlayer extends ForwardingSimpleBasePlayer {
        QueuePlayer(Player inner) { super(inner); }

        void queueChanged() { invalidateState(); }

        @Override protected State getState() {
            var state = super.getState();
            var commands = state.availableCommands.buildUpon()
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, !queue.isEmpty())
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, !queue.isEmpty())
                .addIf(Player.COMMAND_SEEK_TO_NEXT, canSkipForward())
                .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, canSkipForward());
            return state.buildUpon().setAvailableCommands(commands.build()).build();
        }

        private boolean canSkipForward() {
            return !queue.isEmpty() && (index + 1 < queue.size() || repeat == Player.REPEAT_MODE_ALL
                || (shuffle && queue.size() > 1));
        }

        @Override protected ListenableFuture<?> handleSeek(int mediaIndex, long position, int command) {
            switch (command) {
                case Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> next(false);
                case Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> previous();
                default -> { return super.handleSeek(mediaIndex, position, command); }
            }
            return Futures.immediateVoidFuture();
        }

        @Override protected ListenableFuture<?> handleSetPlayWhenReady(boolean playWhenReady) {
            if (playWhenReady && active == null && !queue.isEmpty() && (pending == null || pending.isDone())) {
                open(index, resumeAt);
                return Futures.immediateVoidFuture();
            }
            if (!playWhenReady && (waitingForNetwork || (active == null && pending != null && !pending.isDone()))) {
                waitingForNetwork = false;
                generation++;
                if (pending != null) pending.cancel(true);
                publish("Wstrzymano");
                return Futures.immediateVoidFuture();
            }
            return super.handleSetPlayWhenReady(playWhenReady);
        }
    }

    private final class Browse implements MediaLibrarySession.Callback {
        @Override public MediaSession.ConnectionResult onConnect(MediaSession s, MediaSession.ControllerInfo controller) {
            var commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon();
            if (getPackageName().equals(controller.getPackageName())) {
                for (String action : List.of(OPEN, SEARCH, RETRY, NEXT, PREVIOUS, SHUFFLE, REPEAT)) {
                    commands.add(new SessionCommand(action, Bundle.EMPTY));
                }
            }
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(s)
                .setAvailableSessionCommands(commands.build()).build();
        }

        @Override public ListenableFuture<SessionResult> onCustomCommand(MediaSession s, MediaSession.ControllerInfo c,
                SessionCommand command, Bundle args) {
            switch (command.customAction) {
                case OPEN -> {
                    Launch launch = pendingLaunch;
                    pendingLaunch = null;
                    if (launch != null) start(launch.queue(), launch.index());
                }
                case SEARCH -> playSearch(args.getString(SearchManager.QUERY));
                case RETRY -> {
                    if (!queue.isEmpty()) {
                        long position = player.getPlaybackState() == Player.STATE_ENDED ? 0
                            : active != null && player.getPlayerError() == null ? player.getCurrentPosition() : resumeAt;
                        open(index, position);
                    }
                }
                case NEXT -> next(false);
                case PREVIOUS -> previous();
                case SHUFFLE -> {
                    shuffle = !shuffle;
                    graph.library.playbackModes(shuffle, repeat);
                    publish(snapshot.status());
                }
                case REPEAT -> {
                    repeat = (repeat + 1) % 3;
                    graph.library.playbackModes(shuffle, repeat);
                    publish(snapshot.status());
                }
                default -> { return Futures.immediateFuture(new SessionResult(SessionError.ERROR_NOT_SUPPORTED)); }
            }
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        }

        @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(
                MediaLibrarySession s, MediaSession.ControllerInfo c, @Nullable LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(folder("Multi-Music", ROOT), params));
        }

        @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(
                MediaLibrarySession s, MediaSession.ControllerInfo c, String parent, int page, int pageSize,
                @Nullable LibraryParams params) {
            List<MediaItem> children = new ArrayList<>();
            if (ROOT.equals(parent)) {
                for (String name : graph.library.names()) children.add(folder(name, "p:" + Uri.encode(name)));
            } else if (parent.startsWith("p:")) {
                var tracks = graph.library.tracks(Uri.decode(parent.substring(2)));
                for (int i = 0; i < tracks.size(); i++) children.add(metadata(tracks.get(i).get(0), parent + ":" + i, false));
            }
            int from = (int) Math.min((long) page * pageSize, children.size());
            return Futures.immediateFuture(LibraryResult.ofItemList(
                children.subList(from, (int) Math.min((long) from + pageSize, children.size())), params));
        }

        @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
                MediaSession s, MediaSession.ControllerInfo c, List<MediaItem> items, int startIndex, long startPositionMs) {
            if (!items.isEmpty()) {
                MediaItem requested = items.get(0);
                String query = requested.requestMetadata.searchQuery;
                if (query != null && !query.isBlank()) {
                    handler.post(() -> playSearch(query));
                    return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(
                        List.of(), C.INDEX_UNSET, C.TIME_UNSET));
                }
                String id = requested.mediaId;
                int boundary = id.lastIndexOf(':');
                if (id.startsWith("p:") && boundary > 1) {
                    try {
                        int track = Integer.parseInt(id.substring(boundary + 1));
                        var tracks = graph.library.tracks(Uri.decode(id.substring(2, boundary)));
                        handler.post(() -> start(tracks, track));
                    } catch (NumberFormatException ignored) {}
                }
            }
            return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(List.of(), C.INDEX_UNSET, C.TIME_UNSET));
        }
    }

    @Override public void onDestroy() {
        generation++;
        if (pending != null) pending.cancel(true);
        resolver.shutdownNow();
        connectivity.unregisterNetworkCallback(networkCallback);
        handler.removeCallbacksAndMessages(null);
        if (active != null && !queue.isEmpty()) remember(player.getCurrentPosition());
        session.release();
        player.release();
        super.onDestroy();
    }
}
