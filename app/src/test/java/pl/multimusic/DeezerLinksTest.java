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
}
