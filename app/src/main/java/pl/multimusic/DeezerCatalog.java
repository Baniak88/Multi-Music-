package pl.multimusic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.json.JSONArray;
import org.json.JSONObject;

/** Public REST search routes and category mapping adapted from OpenDeezer internal/deezer/client.go. */
final class DeezerCatalog implements MusicProvider {
    static final String ID = "Deezer";
    static final int PREVIEW_SECONDS = 30;
    private static final HttpUrl API = HttpUrl.get("https://api.deezer.com/");
    private final OkHttpClient http;

    DeezerCatalog(OkHttpClient client) {
        http = client.newBuilder().followRedirects(false).build();
    }

    @Override public String id() { return ID; }
    @Override public String version() { return "REST · publiczny katalog"; }

    @Override public List<Item> search(String query, Kind kind) throws Exception {
        var path = API.newBuilder().addPathSegment("search");
        if (kind != Kind.TRACK) path.addPathSegment(category(kind));
        var url = path.addQueryParameter("q", query).addQueryParameter("limit", "20").build();
        return readItems(get(url).getJSONArray("data"), kind);
    }

    @Override public List<Item> contents(Item item) throws Exception {
        if (item.kind() == Kind.TRACK || !validId(item.id())) return List.of();
        var url = API.newBuilder().addPathSegment(category(item.kind())).addPathSegment(item.id())
            .addPathSegment(item.kind() == Kind.ARTIST ? "top" : "tracks")
            .addQueryParameter("limit", "30").build();
        return readItems(get(url).getJSONArray("data"), Kind.TRACK);
    }

    @Override public List<Stream> streams(Item track) throws Exception {
        if (track.kind() != Kind.TRACK || !validId(track.id())) return List.of();
        var url = API.newBuilder().addPathSegment("track").addPathSegment(track.id()).build();
        var preview = previewUrl(get(url));
        return preview == null ? List.of() : List.of(new Stream(preview.toString(), "audio/mpeg", 0, 0));
    }

    private JSONObject get(HttpUrl url) throws Exception {
        try (var response = http.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful()) throw new SourceManager.HttpFailure(response.code());
            var body = response.body();
            if (body == null || body.source().request(524_289)) throw new IOException("Rozmiar odpowiedzi Deezer");
            var json = new JSONObject(body.source().readUtf8());
            if (json.has("error")) throw new IOException("Błąd publicznego API Deezer");
            return json;
        }
    }

    private List<Item> readItems(JSONArray data, Kind kind) {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < Math.min(data.length(), 30); i++) {
            var value = data.optJSONObject(i);
            if (value == null) continue;
            String id = value.optString("id");
            String title = value.optString(kind == Kind.ARTIST ? "name" : "title");
            if (!validId(id) || title.isBlank()) continue;
            JSONObject artist = value.optJSONObject(kind == Kind.PLAYLIST ? "user" : "artist");
            if (artist == null && kind == Kind.PLAYLIST) artist = value.optJSONObject("creator");
            String author = artist == null ? "" : artist.optString("name");
            JSONObject art = kind == Kind.TRACK ? value.optJSONObject("album") : value;
            String key = kind == Kind.TRACK || kind == Kind.ALBUM ? "cover" : "picture";
            String artwork = art == null ? "" : art.optString(key + "_big", art.optString(key + "_medium"));
            int seconds = kind == Kind.TRACK && previewUrl(value) != null ? PREVIEW_SECONDS : 0;
            items.add(new Item(ID, id, kind, title, author, seconds, value.optString("isrc"), artwork, ""));
        }
        return items;
    }

    private static String category(Kind kind) {
        return kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean validId(String id) { return id.matches("[0-9]{1,20}"); }

    private static HttpUrl previewUrl(JSONObject track) {
        var url = HttpUrl.parse(track.optString("preview"));
        if (url == null || !url.isHttps() || !url.username().isEmpty() || !url.password().isEmpty()
                || !(url.host().equals("dzcdn.net") || url.host().endsWith(".dzcdn.net"))) return null;
        return url;
    }
}
