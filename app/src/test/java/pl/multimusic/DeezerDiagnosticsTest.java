package pl.multimusic;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DeezerDiagnosticsTest {
    @Test public void catalogDiagnosticDistinguishesSuccessFromApiAndHttpErrors() {
        assertEquals("Publiczny katalog odpowiada. Test nie sprawdza konta ani odtwarzania.",
            DeezerDiagnostics.checkCatalog(catalogReply(200, "{\"data\":[]}")));
        assertEquals("Katalog Deezer zwrócił błąd API.",
            DeezerDiagnostics.checkCatalog(catalogReply(200, "{\"error\":{}}")));
        assertEquals("Katalog Deezer zwrócił HTTP 403.",
            DeezerDiagnostics.checkCatalog(catalogReply(403, "{}")));
        assertEquals("Nieznany format odpowiedzi katalogu.",
            DeezerDiagnostics.checkCatalog(catalogReply(200, "<html>")));
    }

    private static okhttp3.OkHttpClient catalogReply(int status, String json) {
        return new okhttp3.OkHttpClient.Builder().addInterceptor(chain -> new okhttp3.Response.Builder()
            .request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(status).message("test")
            .body(okhttp3.ResponseBody.create(json, okhttp3.MediaType.get("application/json"))).build()).build();
    }
}
