package pl.multimusic;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DeezerLinksTest {
    @Test public void emptyQueryOpensOfficialHome() {
        assertEquals("https://www.deezer.com/", DeezerLinks.search("  ").toString());
    }

    @Test public void queryStaysWithinOneEncodedPathSegment() {
        var link = DeezerLinks.search("  Łódź / Jazz? — #1  ");
        assertEquals("www.deezer.com", link.host());
        assertEquals(java.util.List.of("search", "Łódź / Jazz? — #1"), link.pathSegments());
        assertEquals(null, link.query());
        assertEquals(null, link.fragment());
    }

    @Test public void recordingSearchIncludesTheArtistWhenPresent() {
        var item = new MusicProvider.Item("test", "1", MusicProvider.Kind.TRACK, "One More Time",
            "Daft Punk", 0, "", "", "");
        assertEquals("https://www.deezer.com/search/One%20More%20Time%20Daft%20Punk",
            DeezerLinks.recording(item).toString());
    }
    @Test public void catalogDiagnosticDistinguishesSuccessFromApiAndHttpErrors() {
        assertEquals("Publiczny katalog odpowiada. Test nie sprawdza konta ani odtwarzania.",
            DeezerLinks.checkCatalog(catalogReply(200, "{\"data\":[]}")));
        assertEquals("Katalog Deezer zwrócił błąd API.",
            DeezerLinks.checkCatalog(catalogReply(200, "{\"error\":{}}")));
        assertEquals("Katalog Deezer zwrócił HTTP 403.",
            DeezerLinks.checkCatalog(catalogReply(403, "{}")));
        assertEquals("Nieznany format odpowiedzi katalogu.",
            DeezerLinks.checkCatalog(catalogReply(200, "<html>")));
    }

    private static okhttp3.OkHttpClient catalogReply(int status, String json) {
        return new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> new okhttp3.Response.Builder()
            .request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(status).message("test")
            .body(okhttp3.ResponseBody.create(json, okhttp3.MediaType.get("application/json"))).build()).build();
    }
}
