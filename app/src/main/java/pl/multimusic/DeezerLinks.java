package pl.multimusic;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.json.JSONObject;
import java.io.IOException;
import java.net.SocketTimeoutException;

final class DeezerLinks {
    private static final HttpUrl HOME = HttpUrl.get("https://www.deezer.com/");

    private DeezerLinks() {}

    static HttpUrl search(String query) {
        String trimmed = query.strip();
        if (trimmed.isEmpty()) return HOME;
        return HOME.newBuilder().addPathSegment("search").addPathSegment(trimmed).build();
    }

    static HttpUrl recording(MusicProvider.Item item) {
        return search(item.artist().isBlank() ? item.title() : item.title() + " " + item.artist());
    }
    static String checkCatalog(OkHttpClient client) {
        var request = new Request.Builder().url("https://api.deezer.com/search?limit=1&q=Daft%20Punk").build();
        try (var response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) return "Katalog Deezer zwrócił HTTP " + response.code() + ".";
            var body = response.body();
            if (body == null || body.source().request(65_537)) return "Nieoczekiwany rozmiar odpowiedzi katalogu.";
            var result = new JSONObject(body.source().readUtf8());
            if (result.has("error")) return "Katalog Deezer zwrócił błąd API.";
            if (result.optJSONArray("data") == null) return "Nieznany format odpowiedzi katalogu.";
            return "Publiczny katalog odpowiada. Test nie sprawdza konta ani odtwarzania.";
        } catch (SocketTimeoutException timeout) {
            return "Przekroczono limit czasu połączenia z katalogiem.";
        } catch (IOException unavailable) {
            return "Nie udało się połączyć z publicznym katalogiem Deezer.";
        } catch (org.json.JSONException invalid) {
            return "Nieznany format odpowiedzi katalogu.";
        }
    }
}
