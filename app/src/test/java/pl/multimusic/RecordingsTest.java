package pl.multimusic;

import org.junit.Test;
import static org.junit.Assert.*;
import static pl.multimusic.MusicProvider.*;

public final class RecordingsTest {
    private Item track(String source, String title, String artist, long time, String isrc) {
        return new Item(source, title, Kind.TRACK, title, artist, time, isrc, "", "");
    }

    @Test public void groupsPresentationLabelsAndNormalizesNames() {
        var a = track("a", "Écho (Official Video)", "Kósa - Topic", 180, "");
        var b = track("b", "Echo", "Kosa", 182, "");
        assertTrue(Recordings.same(a, b));
        assertEquals(1, Recordings.group(java.util.List.of(a, b)).size());
    }

    @Test public void keepsVariantsAndDifferentDurationsApart() {
        var studio = track("a", "Echo", "Kosa", 180, "FR1234567890");
        for (String marker : new String[]{"Live", "Remix", "Extended", "Acoustic"}) {
            assertFalse(Recordings.same(studio, track("b", "Echo (" + marker + ")", "Kosa", 180, "FR1234567890")));
        }
        assertFalse(Recordings.same(studio, track("b", "Echo", "Kosa", 201, "FR1234567890")));
    }

    @Test public void usesIsrcWhenAvailableAndRejectsConflictingCodes() {
        var a = track("a", "Écho", "Kosa", 180, "FR-123-45-67890");
        assertTrue(Recordings.same(a, track("b", "Echo", "Kosa & Friends", 181, "fr1234567890")));
        assertFalse(Recordings.same(a, track("b", "Echo", "Kosa", 180, "FR1234567891")));
    }
}
