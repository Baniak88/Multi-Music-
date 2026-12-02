package pl.multimusic;

import java.util.List;

public interface MusicProvider {
    enum Kind {
        TRACK("Utwory"), ALBUM("Albumy"), ARTIST("Wykonawcy"), PLAYLIST("Playlisty");
        final String label;
        Kind(String label) { this.label = label; }
    }
    enum Quality { ECONOMY, BEST }
    record Item(String provider, String id, Kind kind, String title, String artist,
                long seconds, String isrc, String artwork, String page) {}
    record Stream(String url, String mimeType, int kbps, long expiresAtMs) {}

    String id();
    String version();
    List<Item> search(String query, Kind kind) throws Exception;
    default List<Item> contents(Item item) throws Exception { return List.of(); }
    List<Stream> streams(Item track) throws Exception;
}
