package pl.multimusic;

import okhttp3.HttpUrl;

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
}
