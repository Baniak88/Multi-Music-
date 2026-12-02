package pl.multimusic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.json.JSONArray;
import org.json.JSONObject;
import static pl.multimusic.MusicProvider.Kind.*;

final class AudiusProvider implements MusicProvider {
    private static final HttpUrl BASE = HttpUrl.get("https://api.audius.co/v1/");
    private final OkHttpClient http;

    AudiusProvider(OkHttpClient http) { this.http = http; }
    @Override public String id() { return "Audius"; }
    @Override public String version() { return "REST v1"; }

    @Override public List<Item> search(String query, Kind kind) throws Exception {
        String entity = switch (kind) {
            case TRACK -> "tracks";
            case ARTIST -> "users";
            case ALBUM, PLAYLIST -> "playlists";
        };
        return items(get(url(entity + "/search").addQueryParameter("query", query)
            .addQueryParameter("limit", "30").build()), kind);
    }

    @Override public List<Item> contents(Item item) throws Exception {
        if (item.kind() == TRACK) return List.of(item);
        String path = item.kind() == ARTIST ? "users/" + item.id() + "/tracks"
            : "playlists/" + item.id() + "/tracks";
        return items(get(url(path).build()), TRACK);
    }

    private JSONArray get(HttpUrl url) throws Exception {
        try (var response = http.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful()) throw new SourceManager.HttpFailure(response.code());
            if (response.body() == null) throw new IOException("Pusta odpowiedź");
            return new JSONObject(response.body().string()).getJSONArray("data");
        }
    }

    private HttpUrl.Builder url(String path) {
        return BASE.resolve(path).newBuilder().addQueryParameter("app_name", "Multi-Music");
    }

    private List<Item> items(JSONArray data, Kind kind) {
        List<Item> found = new ArrayList<>();
        for (int i = 0; i < data.length() && found.size() < 40; i++) {
            JSONObject value = data.optJSONObject(i);
            if (value == null || value.optString("id").isEmpty()) continue;
            if (kind == TRACK && (value.optBoolean("is_stream_gated") || value.optBoolean("is_preview") || !value.optBoolean("is_available", true))) continue;
            if (kind == ALBUM && !value.optBoolean("is_album")) continue;
            if (kind == PLAYLIST && value.optBoolean("is_album")) continue;
            String title = switch (kind) {
                case TRACK -> value.optString("title");
                case ARTIST -> value.optString("name");
                case ALBUM, PLAYLIST -> value.optString("playlist_name");
            };
            if (title.isBlank()) continue;
            JSONObject user = value.optJSONObject("user");
            String artist = user == null ? "" : user.optString("name");
            JSONObject art = value.optJSONObject(kind == ARTIST ? "profile_picture" : "artwork");
            String artwork = art == null ? "" : art.optString("480x480", art.optString("150x150"));
            String permalink = value.optString("permalink");
            if (permalink.startsWith("/")) permalink = "https://audius.co" + permalink;
            else if (kind == ARTIST && permalink.isEmpty()) permalink = "https://audius.co/" + value.optString("handle");
            found.add(new Item(id(), value.optString("id"), kind, title, artist,
                value.optLong("duration"), value.optString("isrc"), artwork, permalink));
        }
        return found;
    }

    @Override public List<Stream> streams(Item track) {
        if (!track.id().matches("[a-zA-Z0-9]+")) return List.of();
        // Keep the official redirect URL so each playback obtains a current CDN URL.
        return List.of(new Stream(url("tracks/" + track.id() + "/stream").build().toString(),
            null, 0, 0));
    }
}
