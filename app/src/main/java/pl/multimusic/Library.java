package pl.multimusic;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static pl.multimusic.MusicProvider.*;

final class Library {
    static final String FAVORITES = "Ulubione";
    private final SharedPreferences prefs;
    private final List<String> providers;
    private final Map<String, List<List<Item>>> playlists = new LinkedHashMap<>();

    Library(Context context, List<MusicProvider> providers) {
        prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE);
        this.providers = providers.stream().map(MusicProvider::id).collect(java.util.stream.Collectors.toList());
        playlists.put(FAVORITES, new ArrayList<>());
        try {
            JSONArray data = new JSONArray(prefs.getString("playlists", "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject entry = data.getJSONObject(i);
                playlists.put(entry.getString("name"), decode(entry.getJSONArray("tracks")));
            }
        } catch (JSONException ignored) {}
    }

    synchronized List<String> priorities() {
        List<String> result = new ArrayList<>();
        for (String value : prefs.getString("order", "").split("\n")) {
            if (providers.contains(value) && !result.contains(value)) result.add(value);
        }
        for (String provider : providers) if (!result.contains(provider)) result.add(provider);
        return result;
    }

    synchronized List<String> enabled() {
        List<String> sorted = priorities();
        sorted.removeIf(id -> !isEnabled(id));
        return sorted;
    }

    boolean isEnabled(String id) { return prefs.getBoolean("enabled." + id, true); }
    void enable(String id, boolean enabled) { prefs.edit().putBoolean("enabled." + id, enabled).apply(); }

    synchronized void move(String id, int offset) {
        List<String> order = priorities();
        int from = order.indexOf(id);
        int to = from + offset;
        if (from >= 0 && to >= 0 && to < order.size()) {
            java.util.Collections.swap(order, from, to);
            prefs.edit().putString("order", String.join("\n", order)).apply();
        }
    }

    Quality quality() { return prefs.getBoolean("economy", false) ? Quality.ECONOMY : Quality.BEST; }
    void quality(Quality quality) { prefs.edit().putBoolean("economy", quality == Quality.ECONOMY).apply(); }

    boolean shuffle() { return prefs.getBoolean("shuffle", false); }
    int repeat() { return prefs.getInt("repeat", 0); }
    void playbackModes(boolean shuffle, int repeat) {
        prefs.edit().putBoolean("shuffle", shuffle).putInt("repeat", repeat).apply();
    }

    synchronized List<String> names() { return new ArrayList<>(playlists.keySet()); }

    synchronized List<List<Item>> tracks(String name) {
        return new ArrayList<>(playlists.getOrDefault(name, List.of()));
    }

    synchronized boolean create(String name) {
        if (name.isBlank() || playlists.containsKey(name)) return false;
        playlists.put(name, new ArrayList<>());
        save();
        return true;
    }

    synchronized boolean rename(String oldName, String name) {
        if (FAVORITES.equals(oldName) || name.isBlank() || playlists.containsKey(name)) return false;
        List<List<Item>> existing = playlists.remove(oldName);
        if (existing == null) return false;
        playlists.put(name, existing);
        save();
        return true;
    }

    synchronized void remove(String name) {
        if (!FAVORITES.equals(name) && playlists.remove(name) != null) save();
    }

    synchronized boolean contains(String name, List<Item> group) {
        return playlists.containsKey(name) && playlists.get(name).stream()
            .anyMatch(saved -> saved.stream().anyMatch(a -> group.stream().anyMatch(b -> Recordings.same(a, b))));
    }

    synchronized void add(String name, List<Item> group) {
        List<List<Item>> entries = playlists.get(name);
        if (entries != null && !group.isEmpty() && !contains(name, group)) {
            entries.add(List.copyOf(group));
            save();
        }
    }

    synchronized void removeTrack(String name, List<Item> group) {
        List<List<Item>> entries = playlists.get(name);
        if (entries == null || group.isEmpty()) return;
        if (entries.removeIf(saved -> saved.stream().anyMatch(a -> group.stream().anyMatch(b -> Recordings.same(a, b))))) {
            save();
        }
    }

    record Resume(List<List<Item>> queue, int index, long position) {}

    void remember(List<List<Item>> queue, int index, long position) {
        prefs.edit().putString("queue", encode(queue).toString()).putInt("queueIndex", index)
            .putLong("position", position).apply();
    }

    Resume resume() {
        try {
            return new Resume(decode(new JSONArray(prefs.getString("queue", "[]"))),
                prefs.getInt("queueIndex", 0), prefs.getLong("position", 0));
        } catch (JSONException ignored) {
            return new Resume(List.of(), 0, 0);
        }
    }

    private void save() {
        JSONArray data = new JSONArray();
        playlists.forEach((name, tracks) -> {
            try {
                data.put(new JSONObject().put("name", name).put("tracks", encode(tracks)));
            } catch (JSONException e) { throw new IllegalStateException(e); }
        });
        prefs.edit().putString("playlists", data.toString()).apply();
    }

    private static JSONArray encode(List<List<Item>> groups) {
        JSONArray tracks = new JSONArray();
        for (var group : groups) {
            JSONArray alternatives = new JSONArray();
            for (Item item : group) {
                try {
                    alternatives.put(new JSONObject().put("source", item.provider()).put("id", item.id())
                        .put("title", item.title()).put("artist", item.artist()).put("seconds", item.seconds())
                        .put("isrc", item.isrc()).put("art", item.artwork()).put("page", item.page()));
                } catch (JSONException e) { throw new IllegalStateException(e); }
            }
            tracks.put(alternatives);
        }
        return tracks;
    }

    private static List<List<Item>> decode(JSONArray tracks) throws JSONException {
        List<List<Item>> groups = new ArrayList<>();
        for (int i = 0; i < tracks.length(); i++) {
            JSONArray alternatives = tracks.getJSONArray(i);
            List<Item> group = new ArrayList<>();
            for (int j = 0; j < alternatives.length(); j++) {
                JSONObject item = alternatives.getJSONObject(j);
                group.add(new Item(item.getString("source"), item.getString("id"), Kind.TRACK,
                    item.getString("title"), item.optString("artist"), item.optLong("seconds"),
                    item.optString("isrc"), item.optString("art"), item.optString("page")));
            }
            if (!group.isEmpty()) groups.add(group);
        }
        return groups;
    }
}
