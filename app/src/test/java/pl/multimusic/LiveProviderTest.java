package pl.multimusic;

import java.time.Duration;
import java.util.List;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;
import static pl.multimusic.MusicProvider.*;

public final class LiveProviderTest {
    private final OkHttpClient http = new OkHttpClient.Builder().callTimeout(Duration.ofSeconds(12)).build();

    private static void enabled(String name) {
        String configured = System.getenv("MULTIMUSIC_LIVE");
        assumeTrue("Set MULTIMUSIC_LIVE to audius, soundcloud, newpipe, innertube or all",
            configured != null && List.of(configured.split(",")).stream().anyMatch(value ->
                value.equals("all") || value.equals(name)));
    }

    @Test public void audiusSearchesAndServesMp3() throws Exception {
        enabled("audius");
        var provider = new AudiusProvider(http);
        assertFalse(provider.search("lofi", Kind.ARTIST).isEmpty());
        assertFalse(provider.search("lofi", Kind.PLAYLIST).isEmpty());
        var track = provider.search("lofi", Kind.TRACK).stream()
            .filter(item -> item.id().equals("ng9rl")).findFirst().orElseThrow();
        assertPlayable(provider.streams(track));
    }

    @Test public void soundCloudSearchesAndResolvesPublicAudio() throws Exception {
        enabled("soundcloud");
        NewPipeProvider.initialize(http);
        checkCatalog(new NewPipeProvider(true), "lofi hip hop");
    }

    @Test public void newPipeSearchesAndResolvesPublicAudio() throws Exception {
        enabled("newpipe");
        NewPipeProvider.initialize(http);
        checkCatalog(new NewPipeProvider(false), "Kevin MacLeod Carefree");
    }

    @Test public void innerTubeSearchesAndResolvesPublicAudio() throws Exception {
        enabled("innertube");
        checkCatalog(new InnerTubeProvider(http), "Kevin MacLeod Carefree");
    }

    private void checkCatalog(MusicProvider provider, String query) throws Exception {
        var tracks = provider.search(query, Kind.TRACK);
        assertFalse("No public search results", tracks.isEmpty());
        Exception last = null;
        for (Item track : tracks.subList(0, Math.min(3, tracks.size()))) {
            try {
                var streams = provider.streams(track);
                if (!streams.isEmpty()) {
                    assertPlayable(streams);
                    return;
                }
            } catch (Exception error) { last = error; }
        }
        throw new IllegalStateException("No verified stream for the first three results", last);
    }

    private void assertPlayable(List<Stream> streams) throws Exception {
        assertFalse("No streams", streams.isEmpty());
        Stream stream = streams.get(0);
        var request = new Request.Builder().url(stream.url()).header("Range", "bytes=0-8191").build();
        try (var response = http.newCall(request).execute()) {
            assertTrue("HTTP " + response.code(), response.isSuccessful());
            assertNotNull(response.body());
            String type = response.header("Content-Type", "").toLowerCase(java.util.Locale.ROOT);
            assertFalse("Server returned HTML or JSON", type.contains("html") || type.contains("json"));
            byte[] sample = response.body().byteStream().readNBytes(8192);
            assertTrue("Empty or truncated media", sample.length >= 256);
            if ("application/x-mpegURL".equals(stream.mimeType())) {
                assertTrue(new String(sample, java.nio.charset.StandardCharsets.UTF_8).startsWith("#EXTM3U"));
            }
        }
    }
}
