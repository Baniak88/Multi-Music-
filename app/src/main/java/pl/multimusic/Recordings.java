package pl.multimusic;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import static pl.multimusic.MusicProvider.*;

final class Recordings {
    private static final Pattern PRESENTATION = Pattern.compile(
        "\\s*[\\[(](?:official (?:music )?video|official audio|lyrics?|visualizer|audio)[\\])]\\s*$",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern VARIANT = Pattern.compile(
        "\\b(remix|live|concert|extended|radio edit|acoustic|instrumental|cover|remaster(?:ed)?|sped up|slowed|demo|karaoke)\\b");

    static String normalized(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
            .replaceAll("\\p{M}+", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static boolean same(Item a, Item b) {
        if (a.kind() != b.kind()) return false;
        if (a.provider().equals(b.provider()) && a.id().equals(b.id())) return true;
        if (a.kind() != Kind.TRACK || DeezerCatalog.ID.equals(a.provider())
                || DeezerCatalog.ID.equals(b.provider())) return false;
        String at = normalized(PRESENTATION.matcher(a.title()).replaceFirst(""));
        String bt = normalized(PRESENTATION.matcher(b.title()).replaceFirst(""));
        boolean aVariant = VARIANT.matcher(at).find();
        boolean bVariant = VARIANT.matcher(bt).find();
        if ((aVariant || bVariant) && !at.equals(bt)) return false;
        if (a.seconds() > 0 && b.seconds() > 0 && Math.abs(a.seconds() - b.seconds()) > 4) return false;
        String ai = normalized(a.isrc()).replace(" ", "");
        String bi = normalized(b.isrc()).replace(" ", "");
        if (!ai.isEmpty() && !bi.isEmpty()) return ai.equals(bi);
        String aa = normalized(a.artist()).replaceFirst(" topic$", "");
        String ba = normalized(b.artist()).replaceFirst(" topic$", "");
        return !aa.isEmpty() && aa.equals(ba) && at.equals(bt) && a.seconds() > 0 && b.seconds() > 0;
    }

    static List<List<Item>> group(List<Item> items) {
        List<List<Item>> groups = new ArrayList<>();
        for (Item item : items) {
            List<Item> match = groups.stream().filter(group -> group.stream().allMatch(other -> same(item, other)))
                .findFirst().orElse(null);
            if (match == null) {
                match = new ArrayList<>();
                groups.add(match);
            }
            if (!match.contains(item)) match.add(item);
        }
        return groups;
    }
}
