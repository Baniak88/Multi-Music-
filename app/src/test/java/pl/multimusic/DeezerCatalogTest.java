package pl.multimusic;

import java.util.List;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;
import static org.junit.Assert.*;
import static pl.multimusic.MusicProvider.Kind.*;

public final class DeezerCatalogTest {
    @Test public void trackSearchPreservesIdsAndKeepsPreviewsSeparate() throws Exception {
        var catalog = catalog("/search", """
            {"data":[{"id":111,"title":"Track 1","artist":{"name":"Artist 1"},
              "album":{"cover_medium":"https://cdn.example/cover.jpg"},
              "duration":180,"isrc":"TEST12345678","preview":"https://cdns-preview.dzcdn.net/clip.mp3"}]}
            """);
        var item = catalog.search("A & B", TRACK).get(0);
        assertEquals("111", item.id());
        assertEquals("Artist 1", item.artist());
        assertEquals("https://cdn.example/cover.jpg", item.artwork());
        assertEquals(30, item.seconds());
        var original = new MusicProvider.Item("YouTube", "x", TRACK, item.title(), item.artist(),
            30, item.isrc(), "", "");
        assertEquals(2, Recordings.group(List.of(original, item)).size());
    }

    @Test public void collectionAndArtistRoutesStayInCatalog() throws Exception {
        assertEquals("Artist", catalog("/search/artist", """
            {"data":[{"id":2,"name":"Artist"}]}
            """).search("A & B", ARTIST).get(0).title());
        var playlist = new MusicProvider.Item("Deezer", "42", PLAYLIST, "Playlist", "", 0, "", "", "");
        assertEquals("Track", catalog("/playlist/42/tracks", """
            {"data":[{"id":1,"title":"Track"}]}
            """).contents(playlist).get(0).title());
    }

    @Test public void resolvesOnlyDeezerPublicPreviewField() throws Exception {
        var track = new MusicProvider.Item("Deezer", "1", TRACK, "Track", "", 0, "", "", "");
        assertEquals("https://cdns-preview.dzcdn.net/clip.mp3",
            catalog("/track/1", """
                {"preview":"https://cdns-preview.dzcdn.net/clip.mp3"}
                """).streams(track).get(0).url());
        assertTrue(catalog("/track/1", """
            {"preview":"https://dzcdn.net.example.org/clip.mp3","stream":"https://dzcdn.net/full.mp3"}
            """).streams(track).isEmpty());
    }

    private DeezerCatalog catalog(String path, String data) {
        var client = new OkHttpClient.Builder().addInterceptor(chain -> {
            var request = chain.request();
            assertEquals("api.deezer.com", request.url().host());
            assertEquals(path, request.url().encodedPath());
            assertNull(request.header("Authorization"));
            assertNull(request.header("Cookie"));
            if (path.startsWith("/search")) assertEquals("A & B", request.url().queryParameter("q"));
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("test")
                .body(ResponseBody.create(data, MediaType.get("application/json"))).build();
        }).build();
        return new DeezerCatalog(client);
    }
}
