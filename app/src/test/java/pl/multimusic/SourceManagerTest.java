package pl.multimusic;

import org.junit.Test;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;
import static pl.multimusic.MusicProvider.*;

public final class SourceManagerTest {
    private static final class Source implements MusicProvider {
        final String id;
        final Item track;
        final AtomicInteger requests = new AtomicInteger();
        List<Stream> output;
        Exception failure;
        CountDownLatch searchBarrier;
        long waitMs;
        Source(String id) {
            this.id = id;
            track = new Item(id, "id", Kind.TRACK, "Song", "Artist", 200, "", "", "");
            output = List.of(new Stream("https://example.org/" + id + ".mp3", "audio/mpeg", 192, 0));
        }
        @Override public String id() { return id; }
        @Override public String version() { return "test"; }
        @Override public List<Item> search(String query, Kind kind) throws Exception {
            if (searchBarrier != null) {
                searchBarrier.countDown();
                if (!searchBarrier.await(1, TimeUnit.SECONDS)) throw new IOException("sequential");
            }
            return List.of(track);
        }
        @Override public List<Stream> streams(Item track) throws Exception {
            requests.incrementAndGet();
            if (waitMs > 0) Thread.sleep(waitMs);
            if (failure != null) throw failure;
            return output;
        }
    }

    @Test public void parallelSearchReturnsOneRecordingWithTwoSources() throws Exception {
        var a = new Source("a");
        var b = new Source("b");
        a.searchBarrier = b.searchBarrier = new CountDownLatch(2);
        try (var manager = new SourceManager(List.of(a, b), 1_500, 500)) {
            assertEquals(List.of(List.of(a.track, b.track)), manager.search("Song", Kind.TRACK, List.of("a", "b")));
        }
    }

    @Test public void timeoutRetriesThenUsesAnotherSource() throws Exception {
        var a = new Source("a");
        var b = new Source("b");
        a.waitMs = 500;
        try (var manager = new SourceManager(List.of(a, b), 65, 500)) {
            var result = manager.resolve(List.of(a.track, b.track), List.of("a", "b"), Set.of(), null, Quality.BEST);
            assertEquals(b.track, result.item());
            assertEquals(2, a.requests.get());
            assertEquals("Przekroczono limit czasu", manager.health("a").error());
        }
    }

    @Test public void refreshBypassesCacheAndSkipsExpiredStreams() throws Exception {
        var a = new Source("a");
        try (var manager = new SourceManager(List.of(a))) {
            manager.resolve(List.of(a.track), List.of("a"), Set.of(), null, Quality.BEST);
            a.output = List.of(new Stream("https://example.org/expired", null, 320, 1),
                new Stream("https://example.org/current", null, 128, 0));
            var result = manager.resolve(List.of(a.track), List.of("a"), Set.of(), a.track, Quality.BEST);
            assertEquals("https://example.org/current", result.stream().url());
            assertEquals(2, a.requests.get());
        }
    }

    @Test public void breakerPausesThenProbesAfterNetworkRecovery() throws Exception {
        var a = new Source("a");
        a.failure = new SourceManager.HttpFailure(403);
        try (var manager = new SourceManager(List.of(a), 1_000, 100)) {
            for (int i = 0; i < 3; i++) assertThrows(IOException.class, () ->
                manager.resolve(List.of(a.track), List.of("a"), Set.of(), null, Quality.BEST));
            assertThrows(IOException.class, () ->
                manager.resolve(List.of(a.track), List.of("a"), Set.of(), null, Quality.BEST));
            assertEquals(3, a.requests.get());
            a.failure = null;
            Thread.sleep(120);
            assertEquals(a.track, manager.resolve(List.of(a.track), List.of("a"), Set.of(), null, Quality.BEST).item());
            assertEquals(0, manager.health("a").blockedUntil());
        }
    }
}
