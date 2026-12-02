package pl.multimusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.provider.MediaStore;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.text.TextUtils;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.*;
import androidx.media3.session.MediaController;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
import java.util.concurrent.*;

import static pl.multimusic.MusicProvider.*;

@UnstableApi
public final class MainActivity extends Activity {
    private static final int BACKGROUND = 0xff151320, PANEL = 0xff242131, ACCENT = 0xfff4cb7f,
        PRIMARY = 0xfffaf5f0, SECONDARY = 0xffbfb5c9;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService tasks = Executors.newFixedThreadPool(3);
    private final ExecutorService images = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> artworkCache = new LruCache<>(16);
    private AppGraph graph;
    private MediaController controller;
    private ListenableFuture<MediaController> connection;
    private Future<?> runningSearch;
    private LinearLayout root, body;
    private TextView mini, playTitle, playArtist, playbackStatus, playPosition, durationLabel;
    private TextView pause, favorite, shuffle, repeat;
    private final Map<String, TextView> healthRows = new LinkedHashMap<>();
    private ImageView cover, previousArt, nextArt, backdrop, miniArt;
    private LinearLayout miniPlayer;
    private TextView miniToggle;
    private TextView queueCount;
    private ScrollView playerScroll;
    private String playerReturn = "Szukaj";
    private SeekBar seek;
    private LinearLayout nextTracks;
    private List<List<Item>> shownQueue;
    private int shownIndex = -1;
    private String tab = "Szukaj";
    private Kind kind;
    private String query = "";
    private String searchStatus = "Wpisz tytuł, wykonawcę, album lub playlistę.";
    private String savedPlaylist;
    private Item collection;
    private List<List<Item>> results = List.of();
    private PlaybackService.Launch queuedStart;
    private String queuedVoiceSearch;
    private boolean dragging;
    private long searchGeneration;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateNow();
            if (tab.equals("Źródła")) updateHealth();
            handler.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        graph = AppGraph.get(this);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        connection = new MediaController.Builder(this,
            new SessionToken(this, new ComponentName(this, PlaybackService.class))).buildAsync();
        connection.addListener(() -> {
            if (isDestroyed()) return;
            try {
                controller = connection.get();
                if (queuedStart != null) {
                    PlaybackService.pendingLaunch = queuedStart;
                    queuedStart = null;
                    send(PlaybackService.OPEN);
                }
                if (queuedVoiceSearch != null) {
                    sendVoiceSearch(queuedVoiceSearch);
                    queuedVoiceSearch = null;
                }
                updateNow();
            } catch (Exception error) {
                Toast.makeText(this, "Nie można połączyć się z odtwarzaczem", Toast.LENGTH_LONG).show();
            }
        }, command -> handler.post(command));
        render();
        handleVoiceIntent(getIntent());
        handler.post(tick);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleVoiceIntent(intent);
    }

    private void handleVoiceIntent(Intent intent) {
        if (intent == null || !MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(intent.getAction())) return;
        String phrase = intent.getStringExtra(SearchManager.QUERY);
        if (phrase == null || phrase.isBlank()) return;
        if (controller == null) queuedVoiceSearch = phrase;
        else sendVoiceSearch(phrase);
        show("Odtwarzacz");
    }

    private void sendVoiceSearch(String phrase) {
        Bundle args = new Bundle();
        args.putString(SearchManager.QUERY, phrase);
        controller.sendCustomCommand(new SessionCommand(PlaybackService.SEARCH, Bundle.EMPTY), args);
    }

    private int dp(float size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private LinearLayout vertical() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout horizontal() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView text(String label, int size, int color) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private TextView action(String label, Runnable click) {
        TextView view = text(label, 14, ACCENT);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(46));
        view.setPadding(dp(8), dp(4), dp(8), dp(4));
        view.setOnClickListener(v -> click.run());
        view.setFocusable(true);
        return view;
    }

    private void pad(LinearLayout view, int horizontal, int vertical) {
        view.setPadding(dp(horizontal), dp(vertical), dp(horizontal), dp(vertical));
    }

    private void addWeighted(LinearLayout row, View view) {
        row.addView(view, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    private void render() {
        root = vertical();
        boolean playerScreen = tab.equals("Odtwarzacz");
        FrameLayout scene = new FrameLayout(this);
        scene.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff38263d, 0xff292333, BACKGROUND}));
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= 31) {
            backdrop.setRenderEffect(RenderEffect.createBlurEffect(dp(35), dp(35), Shader.TileMode.CLAMP));
        }
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xd225192f, 0xbf272333, 0xf2151320, BACKGROUND}));
        scene.addView(root, new FrameLayout.LayoutParams(-1, -1));
        if (Build.VERSION.SDK_INT >= 30) {
            scene.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                var bars = windowInsets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                root.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return windowInsets;
            });
        }
        setContentView(scene);
        mini = null;
        miniArt = null;
        miniPlayer = null;
        cover = null;
        playTitle = null;
        shownQueue = null;
        healthRows.clear();

        if (playerScreen) {
            renderPlayer();
            updateNow();
            return;
        }

        LinearLayout top = horizontal();
        pad(top, 20, 9);
        TextView wordmark = text("Multi-Music", 22, PRIMARY);
        wordmark.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        addWeighted(top, wordmark);
        top.addView(playerButton("♫", "Otwórz odtwarzacz", 22, () -> show("Odtwarzacz")),
            new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = vertical();
        pad(body, 20, 8);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        switch (tab) {
            case "Biblioteka" -> library();
            case "Źródła" -> settings();
            default -> search();
        }
        miniPlayer = horizontal();
        pad(miniPlayer, 8, 5);
        miniPlayer.setBackground(surface(0xe32d2538, 16));
        miniArt = coverImage();
        miniPlayer.addView(miniArt, new LinearLayout.LayoutParams(dp(43), dp(43)));
        mini = action("", () -> show("Odtwarzacz"));
        mini.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        mini.setTextColor(PRIMARY);
        mini.setSingleLine();
        mini.setEllipsize(TextUtils.TruncateAt.END);
        addWeighted(miniPlayer, mini);
        miniArt.setOnClickListener(view -> show("Odtwarzacz"));
        miniToggle = playerButton("▶", "Odtwórz", 19, this::toggle);
        miniPlayer.addView(miniToggle, new LinearLayout.LayoutParams(dp(48), dp(48)));
        appendCard(root, miniPlayer, 12, 6);

        LinearLayout navigation = horizontal();
        pad(navigation, 12, 6);
        navigation.setBackground(surface(0xff211b2d, 18));
        for (String label : List.of("Szukaj", "Biblioteka", "Źródła")) {
            boolean selected = label.equals(tab);
            TextView button = action(label, () -> show(label));
            button.setTextColor(selected ? ACCENT : SECONDARY);
            button.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            button.setSelected(selected);
            if (selected) button.setBackground(background(0x26f4cb7f, 14));
            addWeighted(navigation, button);
        }
        appendCard(root, navigation, 12, 8);
        updateNow();
    }

    private void show(String screen) {
        if (screen.equals("Odtwarzacz") && !tab.equals(screen)) playerReturn = tab;
        if (screen.equals(tab)) return;
        tab = screen;
        render();
    }

    @Override public void onBackPressed() {
        if (tab.equals("Odtwarzacz")) show(playerReturn);
        else super.onBackPressed();
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable drawable = background(color, radius);
        drawable.setStroke(dp(1), 0x30cdb3d7);
        return drawable;
    }

    private void appendCard(LinearLayout parent, View view, int horizontalMargin, int bottomMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(horizontalMargin), 0, dp(horizontalMargin), dp(bottomMargin));
        parent.addView(view, params);
    }

    private LinearLayout labels(String title, String subtitle) {
        LinearLayout labels = vertical();
        TextView name = text(title, 16, PRIMARY);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(name);
        if (!subtitle.isBlank()) {
            TextView detail = text(subtitle, 13, SECONDARY);
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(detail);
        }
        return labels;
    }

    private void heading(String label) {
        TextView title = text(label, 25, PRIMARY);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, dp(7), 0, dp(10));
        body.addView(title);
    }

    private void note(String label) {
        TextView view = text(label, 15, SECONDARY);
        view.setPadding(dp(16), dp(14), dp(16), dp(14));
        view.setBackground(surface(0xa5292234, 15));
        appendCard(body, view, 0, 10);
    }

    private void search() {
        if (collection != null) {
            body.addView(action("‹ Wyniki wyszukiwania", () -> {
                collection = null;
                runSearch();
            }));
            heading(collection.title());
            if (results.isEmpty()) note(searchStatus);
            showTracks(results, null);
            return;
        }
        heading("Szukaj muzyki");
        LinearLayout input = horizontal();
        pad(input, 8, 2);
        input.setBackground(surface(0xe42d2638, 16));
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setHint("Tytuł, wykonawca, album…");
        field.setBackground(null);
        field.setMinHeight(dp(48));
        field.setPadding(dp(8), 0, dp(4), 0);
        field.setText(query);
        field.setTextColor(PRIMARY);
        field.setHintTextColor(SECONDARY);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        addWeighted(input, field);
        Runnable submit = () -> {
            query = field.getText().toString().trim();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
            runSearch();
        };
        field.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            submit.run();
            return true;
        });
        input.addView(action("Szukaj", submit));
        appendCard(body, input, 0, 10);

        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setFillViewport(true);
        LinearLayout filters = horizontal();
        List<Kind> categories = new ArrayList<>();
        categories.add(null);
        categories.addAll(List.of(Kind.values()));
        for (Kind category : categories) {
            TextView filter = action(category == null ? "Wszystko" : category.label, () -> {
                kind = category;
                query = field.getText().toString().trim();
                runSearch();
            });
            boolean selected = kind == category;
            filter.setTextSize(13);
            filter.setPadding(dp(12), 0, dp(12), 0);
            filter.setSingleLine();
            filter.setSelected(selected);
            filter.setTextColor(selected ? ACCENT : SECONDARY);
            filter.setBackground(surface(selected ? 0x32f4cb7f : 0xb52d2638, 16));
            var chip = new LinearLayout.LayoutParams(-2, dp(46));
            chip.rightMargin = dp(6);
            filters.addView(filter, chip);
        }
        filterScroll.addView(filters);
        appendCard(body, filterScroll, 0, 6);
        TextView source = action(searchProvider == null ? "Wszystkie źródła ▾" : searchProvider + " ▾",
            () -> chooseSearchProvider(field));
        source.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        body.addView(source);
        TextView deezerSearch = action("Wyszukaj w Deezerze ↗",
            () -> openDeezer(DeezerLinks.search(field.getText().toString())));
        deezerSearch.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        body.addView(deezerSearch);
        for (int i = 0; i < categories.size(); i++) {
            if (kind != categories.get(i)) continue;
            View selected = filters.getChildAt(i);
            filterScroll.post(() -> filterScroll.smoothScrollTo(selected.getLeft(), 0));
            break;
        }
        if (results.isEmpty()) note(searchStatus);
        List<Kind> visible = kind == null ? List.of(Kind.values()) : List.of(kind);
        for (Kind category : visible) {
            var groups = results.stream().filter(group -> group.get(0).kind() == category)
                .collect(java.util.stream.Collectors.toList());
            if (groups.isEmpty()) continue;
            if (kind == null) heading(category.label);
            if (category == Kind.TRACK) showTracks(groups, null);
            else for (List<Item> group : groups) {
                Item item = group.get(0);
                row(body, item, item.provider(), () -> openCollection(item), () -> openPage(item));
            }
        }
    }

    private String searchProvider;

    private void chooseSearchProvider(EditText input) {
        var providers = graph.library.priorities();
        var names = new ArrayList<String>();
        names.add("Wszystkie źródła");
        names.addAll(providers);
        int selected = searchProvider == null ? 0 : providers.indexOf(searchProvider) + 1;
        new AlertDialog.Builder(this, R.style.PlayerDialog).setTitle("Źródło wyszukiwania")
            .setSingleChoiceItems(names.toArray(new String[0]), selected, (dialog, index) -> {
                dialog.dismiss();
                searchProvider = index == 0 ? null : providers.get(index - 1);
                query = input.getText().toString().trim();
                runSearch();
            }).setNegativeButton("Anuluj", null).show();
    }

    private void runSearch() {
        if (runningSearch != null) runningSearch.cancel(true);
        long generation = ++searchGeneration;
        results = List.of();
        if (query.isBlank()) {
            searchStatus = "Wpisz tytuł, wykonawcę, album lub playlistę.";
            render();
            return;
        }
        searchStatus = "Wyszukiwanie…";
        render();
        String submitted = query;
        Kind category = kind;
        var enabled = graph.library.enabled();
        var sources = searchProvider == null ? enabled
            : enabled.stream().filter(searchProvider::equals).collect(java.util.stream.Collectors.toList());
        runningSearch = tasks.submit(() -> {
            try {
                var found = graph.sources.search(submitted, category == null ? List.of(Kind.values()) : List.of(category), sources);
                postSearch(generation, found, sources.isEmpty() ? "Włącz dostawcę w zakładce Źródła."
                    : "Brak wyników lub odpowiedzi dostawców.", null);
            } catch (InterruptedException canceled) { Thread.currentThread().interrupt(); }
        });
    }

    private void openCollection(Item item) {
        if (runningSearch != null) runningSearch.cancel(true);
        long generation = ++searchGeneration;
        collection = item;
        results = List.of();
        searchStatus = "Wczytywanie utworów…";
        render();
        runningSearch = tasks.submit(() -> {
            try {
                postSearch(generation, Recordings.group(graph.sources.contents(item)), "Brak dostępnych utworów.", item);
            } catch (InterruptedException canceled) {
                Thread.currentThread().interrupt();
            } catch (Exception error) {
                postSearch(generation, List.of(), "Nie udało się pobrać utworów.", item);
            }
        });
    }

    private void postSearch(long generation, List<List<Item>> found, String status, Item target) {
        if (Thread.currentThread().isInterrupted()) return;
        handler.post(() -> {
            if (isDestroyed() || generation != searchGeneration || !Objects.equals(collection, target)) return;
            results = found;
            searchStatus = status;
            if (tab.equals("Szukaj")) render();
        });
    }

    private void showTracks(List<List<Item>> tracks, String playlist) {
        for (int i = 0; i < tracks.size(); i++) {
            int index = i;
            List<Item> group = tracks.get(i);
            Item item = group.get(0);
            String detail = item.artist() + (item.seconds() > 0 ? "  ·  " + clock(item.seconds() * 1000) : "");
            detail = (detail.isBlank() ? "" : detail + "  ·  ") + item.provider();
            if (group.size() > 1) detail += "  +" + (group.size() - 1);
            row(body, item, detail, () -> launch(tracks, index), () -> trackMenu(group, playlist));
        }
    }

    private void row(LinearLayout parent, Item item, String detail, Runnable select, Runnable menu) {
        LinearLayout row = horizontal();
        pad(row, 8, 7);
        row.setBackground(surface(0xb42d2638, 14));
        ImageView image = coverImage();
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image, new LinearLayout.LayoutParams(dp(52), dp(52)));
        loadImage(image, item.artwork());
        LinearLayout labels = labels(item.title(), detail);
        labels.setPadding(dp(12), dp(3), dp(3), dp(3));
        addWeighted(row, labels);
        row.setFocusable(true);
        row.setOnClickListener(v -> select.run());
        TextView more = action("⋮", menu);
        more.setContentDescription("Opcje " + item.title());
        row.addView(more);
        appendCard(parent, row, 0, 6);
    }

    private void trackMenu(List<Item> group, String playlist) {
        List<String> actions = new ArrayList<>(List.of("Dodaj do playlisty", "Otwórz stronę dostawcy", "Wyszukaj w Deezerze"));
        if (playlist != null) actions.add("Usuń z playlisty");
        new AlertDialog.Builder(this, R.style.PlayerDialog).setTitle(group.get(0).title())
            .setItems(actions.toArray(new String[0]), (dialog, which) -> {
                if (which == 0) addToPlaylist(group);
                if (which == 1) openPage(group.get(0));
                if (which == 2) openDeezer(DeezerLinks.recording(group.get(0)));
                if (which == 3) { graph.library.removeTrack(playlist, group); render(); }
            }).show();
    }

    private void addToPlaylist(List<Item> group) {
        var names = graph.library.names();
        new AlertDialog.Builder(this, R.style.PlayerDialog).setTitle("Dodaj do playlisty")
            .setItems(names.toArray(new String[0]), (dialog, which) -> {
                graph.library.add(names.get(which), group);
                Toast.makeText(this, names.get(which), Toast.LENGTH_SHORT).show();
            }).setNeutralButton("Nowa playlista", (dialog, ignored) ->
                nameDialog("Nowa playlista", "", name -> {
                    if (graph.library.create(name)) graph.library.add(name, group);
                    else Toast.makeText(this, "Podaj unikalną nazwę", Toast.LENGTH_SHORT).show();
                })).show();
    }

    private void openDeezer(okhttp3.HttpUrl link) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link.toString())));
        } catch (android.content.ActivityNotFoundException unavailable) {
            Toast.makeText(this, "Do otwarcia Deezera potrzebna jest aplikacja Deezer lub przeglądarka.",
                Toast.LENGTH_LONG).show();
        }
    }

    private void openPage(Item item) {
        if (item.page().startsWith("https://")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.page()))); }
            catch (android.content.ActivityNotFoundException ignored) {}
        }
    }

    private void library() {
        if (savedPlaylist != null) {
            body.addView(action("‹ Wszystkie playlisty", () -> { savedPlaylist = null; render(); }));
            heading(savedPlaylist);
            var entries = graph.library.tracks(savedPlaylist);
            if (entries.isEmpty()) note("Na tej playliście nie ma jeszcze utworów.");
            showTracks(entries, savedPlaylist);
            return;
        }
        heading("Biblioteka");
        body.addView(action("＋ Nowa playlista", () -> nameDialog("Nowa playlista", "", name -> {
            if (!graph.library.create(name)) Toast.makeText(this, "Podaj unikalną nazwę", Toast.LENGTH_SHORT).show();
            render();
        })));
        for (String name : graph.library.names()) {
            LinearLayout row = horizontal();
            pad(row, 8, 7);
            row.setBackground(surface(0xb42d2638, 14));
            List<List<Item>> tracks = graph.library.tracks(name);
            Runnable open = () -> { savedPlaylist = name; render(); };
            LinearLayout entry = horizontal();
            entry.setFocusable(true);
            entry.setOnClickListener(view -> open.run());
            FrameLayout artwork = new FrameLayout(this);
            artwork.setBackground(background(0x30f4cb7f, 12));
            artwork.setClipToOutline(true);
            artwork.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (!tracks.isEmpty() && !tracks.get(0).get(0).artwork().isBlank()) {
                ImageView image = coverImage();
                artwork.addView(image, new FrameLayout.LayoutParams(-1, -1));
                loadImage(image, tracks.get(0).get(0).artwork());
            } else {
                TextView icon = text(name.equals(Library.FAVORITES) ? "♥" : "♫", 22, ACCENT);
                icon.setGravity(Gravity.CENTER);
                artwork.addView(icon, new FrameLayout.LayoutParams(-1, -1));
            }
            entry.addView(artwork, new LinearLayout.LayoutParams(dp(52), dp(52)));
            LinearLayout labels = labels(name, getResources().getQuantityString(R.plurals.track_count,
                tracks.size(), tracks.size()));
            labels.setPadding(dp(12), 0, dp(6), 0);
            addWeighted(entry, labels);
            addWeighted(row, entry);
            if (!name.equals(Library.FAVORITES)) row.addView(action("⋮", () ->
                new AlertDialog.Builder(this, R.style.PlayerDialog).setTitle(name).setItems(new String[]{"Zmień nazwę", "Usuń playlistę"},
                    (dialog, which) -> {
                        if (which == 0) nameDialog("Zmień nazwę", name, updated -> {
                            if (!graph.library.rename(name, updated)) Toast.makeText(this, "Podaj unikalną nazwę", Toast.LENGTH_SHORT).show();
                            render();
                        });
                        else new AlertDialog.Builder(this, R.style.PlayerDialog).setMessage("Usunąć playlistę „" + name + "”?")
                            .setNegativeButton("Anuluj", null).setPositiveButton("Usuń", (d, w) -> {
                                graph.library.remove(name);
                                render();
                            }).show();
                    }).show()));
            appendCard(body, row, 0, 8);
        }
    }

    private void nameDialog(String title, String initial, java.util.function.Consumer<String> onSave) {
        EditText field = new EditText(this);
        field.setSingleLine();
        field.setText(initial);
        new AlertDialog.Builder(this, R.style.PlayerDialog).setTitle(title).setView(field)
            .setNegativeButton("Anuluj", null).setPositiveButton("Zapisz",
                (dialog, which) -> onSave.accept(field.getText().toString().trim())).show();
    }

    private void settings() {
        heading("Źródła i jakość");
        Switch quality = new Switch(this);
        quality.setText("Oszczędzanie danych");
        quality.setTextColor(PRIMARY);
        quality.setChecked(graph.library.quality() == Quality.ECONOMY);
        quality.setOnCheckedChangeListener((view, checked) -> graph.library.quality(checked ? Quality.ECONOMY : Quality.BEST));
        quality.setMinHeight(dp(56));
        quality.setPadding(dp(14), 0, dp(14), 0);
        quality.setBackground(surface(0xb42d2638, 14));
        appendCard(body, quality, 0, 6);

        body.addView(action("Sprawdź dostępność wyszukiwania", () -> {
            var enabled = graph.library.enabled();
            tasks.submit(() -> {
                try { graph.sources.search("music", Kind.TRACK, enabled); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            });
        }));
        for (String id : graph.library.priorities()) {
            LinearLayout card = vertical();
            pad(card, 14, 10);
            card.setBackground(surface(0xbd2d2638, 15));
            LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(-1, -2);
            margins.bottomMargin = dp(9);
            body.addView(card, margins);

            LinearLayout controls = horizontal();
            Switch provider = new Switch(this);
            provider.setText(id);
            provider.setTextColor(PRIMARY);
            provider.setChecked(graph.library.isEnabled(id));
            provider.setOnCheckedChangeListener((button, checked) -> {
                graph.library.enable(id, checked);
                updateHealth();
            });
            addWeighted(controls, provider);
            TextView up = action("↑", () -> { graph.library.move(id, -1); render(); });
            up.setContentDescription("Podnieś priorytet " + id);
            controls.addView(up);
            TextView down = action("↓", () -> { graph.library.move(id, 1); render(); });
            down.setContentDescription("Obniż priorytet " + id);
            controls.addView(down);
            card.addView(controls);
            TextView health = text("", 13, SECONDARY);
            healthRows.put(id, health);
            card.addView(health);
        }
        note("Deezer otwiera się w osobnej aplikacji lub przeglądarce. Dostępność muzyki zależy od konta Deezer.");
        body.addView(action("Otwórz Deezer ↗", () -> openDeezer(DeezerLinks.search(""))));
        LinearLayout diagnostics = vertical();
        pad(diagnostics, 14, 8);
        diagnostics.setBackground(surface(0xbd2d2638, 15));
        TextView status = text("Dostęp do katalogu nie został sprawdzony.", 13, SECONDARY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView test = text("Sprawdź dostęp do katalogu Deezer", 14, ACCENT);
        test.setGravity(Gravity.CENTER);
        test.setMinHeight(dp(48));
        test.setFocusable(true);
        test.setOnClickListener(view -> {
            view.setEnabled(false);
            status.setText("Sprawdzanie publicznego katalogu…");
            tasks.submit(() -> {
                String result = DeezerLinks.checkCatalog(graph.http);
                handler.post(() -> {
                    if (isDestroyed() || !status.isAttachedToWindow()) return;
                    status.setText(result);
                    view.setEnabled(true);
                });
            });
        });
        diagnostics.addView(test);
        diagnostics.addView(status);
        appendCard(body, diagnostics, 0, 10);
        updateHealth();
    }

    private void updateHealth() {
        for (var entry : healthRows.entrySet()) {
            String id = entry.getKey();
            var health = graph.sources.health(id);
            String status = !graph.library.isEnabled(id) ? "Wyłączony"
                : health.blockedUntil() > System.currentTimeMillis() ? "Czasowo wstrzymany"
                : health.latencyMs() < 0 ? "Oczekuje na sprawdzenie"
                : health.requestOk() ? "Odpowiada" : "Błąd komunikacji";
            entry.getValue().setText(status + "  ·  " + health.version()
                + (health.latencyMs() >= 0 ? "  ·  " + health.latencyMs() + " ms" : "")
                + "\n" + health.playback() + (health.error().isEmpty() ? "" : "\nOstatni błąd · " + health.error()));
        }
    }

    private void renderPlayer() {
        LinearLayout header = horizontal();
        pad(header, 12, 6);
        TextView back = playerButton("‹", "Wróć", 35, () -> show(playerReturn));
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout captions = vertical();
        TextView title = text("Odtwarzacz", 19, PRIMARY);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(null, Typeface.BOLD);
        captions.addView(title);
        queueCount = text("", 12, SECONDARY);
        queueCount.setGravity(Gravity.CENTER);
        captions.addView(queueCount);
        addWeighted(header, captions);
        TextView queue = playerButton("☰", "Przejdź do kolejki", 21,
            () -> playerScroll.smoothScrollTo(0, nextTracks.getTop()));
        header.addView(queue, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        playerScroll = new ScrollView(this);
        playerScroll.setFillViewport(true);
        playerScroll.setClipToPadding(false);
        body = vertical();
        body.setPadding(dp(20), dp(8), dp(20), dp(20));
        playerScroll.addView(body);
        root.addView(playerScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        FrameLayout stack = new FrameLayout(this);
        stack.setClipChildren(false);
        body.addView(stack, new LinearLayout.LayoutParams(-1, -2));
        int available = getResources().getDisplayMetrics().widthPixels - dp(40);
        int width = Math.min(dp(380), (int) (available * .79f));
        int height = (int) (width * .94f);
        int peekWidth = Math.min(dp(47), Math.max(dp(16), (available - width) / 2 + dp(9)));
        previousArt = sideCover(stack, "Poprzedni utwór", Gravity.START, peekWidth, height,
            PlaybackService.PREVIOUS);
        nextArt = sideCover(stack, "Następny utwór", Gravity.END, peekWidth, height,
            PlaybackService.NEXT);

        FrameLayout card = new FrameLayout(this);
        card.setBackground(background(PANEL, 14));
        card.setClipToOutline(true);
        card.setElevation(dp(9));
        stack.addView(card, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        // Keep the edge covers adjacent to the main card on wider screens.
        stack.setLayoutParams(new LinearLayout.LayoutParams(Math.min(available, width + (peekWidth - dp(9)) * 2),
            height + dp(14)));
        LinearLayout.LayoutParams stackParams = (LinearLayout.LayoutParams) stack.getLayoutParams();
        stackParams.gravity = Gravity.CENTER_HORIZONTAL;
        stack.setLayoutParams(stackParams);

        cover = coverImage();
        card.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x480d0b14, 0x000d0b14, 0xf40d0b14}));
        card.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout metadata = vertical();
        pad(metadata, 14, 12);
        playTitle = text("", 20, PRIMARY);
        playTitle.setGravity(Gravity.CENTER);
        playTitle.setTypeface(null, Typeface.BOLD);
        playTitle.setMaxLines(2);
        playTitle.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(playTitle);
        playArtist = text("", 14, SECONDARY);
        playArtist.setGravity(Gravity.CENTER);
        playArtist.setSingleLine();
        playArtist.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(playArtist);
        card.addView(metadata, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        favorite = playerButton("♡", "Dodaj do ulubionych", 27, () -> {
            var group = current();
            if (group.isEmpty()) return;
            if (graph.library.contains(Library.FAVORITES, group)) graph.library.removeTrack(Library.FAVORITES, group);
            else graph.library.add(Library.FAVORITES, group);
            updateNow();
        });
        favorite.setBackground(background(0x9b161220, 30));
        var heartParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        heartParams.setMargins(dp(8), dp(8), dp(8), dp(8));
        card.addView(favorite, heartParams);

        LinearLayout timeline = horizontal();
        timeline.setPadding(0, dp(12), 0, dp(1));
        playPosition = text("0:00", 13, PRIMARY);
        durationLabel = text("−0:00", 13, PRIMARY);
        timeline.addView(playPosition);
        seek = new SegmentedSeekBar();
        seek.setContentDescription("Pozycja odtwarzania");
        seek.setMax(1_000);
        seek.setPadding(dp(10), 0, dp(10), 0);
        timeline.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1));
        timeline.addView(durationLabel);
        body.addView(timeline);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar slider) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar slider) {
                dragging = false;
                seekToProgress(slider.getProgress());
            }
            @Override public void onProgressChanged(SeekBar slider, int progress, boolean user) {
                if (!user || controller == null || controller.getDuration() <= 0) return;
                long duration = controller.getDuration();
                long position = duration * progress / slider.getMax();
                playPosition.setText(clock(position));
                durationLabel.setText("−" + clock(duration - position));
                if (!dragging) seekToProgress(progress);
            }
        });

        LinearLayout controls = horizontal();
        controls.setPadding(0, dp(4), 0, dp(6));
        shuffle = playerButton("⤨", "Losuj kolejkę", 25, () -> send(PlaybackService.SHUFFLE));
        addWeighted(controls, shuffle);
        addWeighted(controls, playerButton("◀◀", "Poprzedni utwór", 17, () -> send(PlaybackService.PREVIOUS)));
        pause = playerButton("▶", "Odtwórz", 30, this::toggle);
        GradientDrawable circle = background(0x43443a4d, 50);
        circle.setStroke(dp(2), PRIMARY);
        pause.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff), circle, null));
        controls.addView(pause, new LinearLayout.LayoutParams(dp(76), dp(76)));
        addWeighted(controls, playerButton("▶▶", "Następny utwór", 17, () -> send(PlaybackService.NEXT)));
        repeat = playerButton("↻", "Powtarzanie", 26, () -> send(PlaybackService.REPEAT));
        addWeighted(controls, repeat);
        body.addView(controls);

        LinearLayout actions = horizontal();
        playbackStatus = text("", 12, SECONDARY);
        playbackStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addWeighted(actions, playbackStatus);
        actions.addView(action("＋ Playlista", () -> {
            var group = current();
            if (!group.isEmpty()) addToPlaylist(group);
        }));
        actions.addView(action("Ponów", () -> send(PlaybackService.RETRY)));
        body.addView(actions);
        nextTracks = vertical();
        body.addView(nextTracks);
    }

    private void seekToProgress(int progress) {
        if (controller != null && controller.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                && controller.getDuration() > 0) {
            controller.seekTo(controller.getDuration() * progress / seek.getMax());
        }
    }

    private TextView playerButton(String glyph, String description, int size, Runnable click) {
        TextView button = action(glyph, click);
        button.setMinHeight(dp(48));
        button.setTextColor(PRIMARY);
        button.setTextSize(size);
        button.setContentDescription(description);
        var mask = new ColorDrawable(0xffffffff);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2effffff), null, mask));
        return button;
    }

    private ImageView sideCover(FrameLayout stack, String label, int edge, int width, int height, String command) {
        ImageView side = coverImage();
        side.setAlpha(.62f);
        side.setContentDescription(label);
        side.setFocusable(true);
        side.setOnClickListener(view -> send(command));
        stack.addView(side, new FrameLayout.LayoutParams(width, (int) (height * .81f),
            Gravity.CENTER_VERTICAL | edge));
        return side;
    }

    private final class SegmentedSeekBar extends SeekBar {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        SegmentedSeekBar() {
            super(MainActivity.this);
            setProgressDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
            setThumb(null);
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float width = getWidth() - getPaddingLeft() - getPaddingRight();
            int count = Math.max(1, (int) (width / dp(4)));
            float center = getHeight() / 2f;
            paint.setStrokeWidth(dp(2));
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < count; i++) {
                float fraction = (i + .5f) / count;
                float x = getPaddingLeft() + fraction * width;
                float height = dp(i % 5 == 0 ? 9 : 6);
                paint.setColor(fraction * getMax() <= getProgress() ? ACCENT
                    : fraction * getMax() <= getSecondaryProgress() ? 0xff9b8a9e : 0xff665970);
                canvas.drawLine(x, center - height, x, center + height, paint);
            }
        }
    }

    private List<Item> current() {
        var state = PlaybackService.snapshot;
        return state.queue().isEmpty() ? List.of() : state.queue().get(state.index());
    }

    private void updateNow() {
        var state = PlaybackService.snapshot;
        var group = current();
        Item item = group.isEmpty() ? null : group.get(0);
        loadImage(backdrop, item == null ? "" : item.artwork());
        boolean playing = controller != null && controller.getPlayWhenReady()
            && controller.getPlaybackState() != Player.STATE_IDLE
            && controller.getPlaybackState() != Player.STATE_ENDED;
        if (miniPlayer != null) {
            miniPlayer.setVisibility(item == null ? View.GONE : View.VISIBLE);
            if (item != null) {
                if (!TextUtils.equals(mini.getText(), item.title())) mini.setText(item.title());
                loadImage(miniArt, item.artwork());
                miniToggle.setText(playing ? "Ⅱ" : "▶");
                miniToggle.setContentDescription(playing ? "Wstrzymaj" : "Odtwórz");
            }
        }
        if (playTitle == null) return;
        playTitle.setText(item == null ? "Wybierz utwór" : item.title());
        playArtist.setText(item == null ? "" : item.artist());
        String status = state.status().isBlank() ? state.source() : state.status();
        if (!TextUtils.equals(playbackStatus.getText(), status)) playbackStatus.setText(status);
        queueCount.setText(state.queue().isEmpty() ? "Pusta kolejka"
            : "Utwór " + (state.index() + 1) + " z " + state.queue().size());
        loadImage(cover, item == null ? "" : item.artwork());
        adjacentArtwork(previousArt, state, state.index() - 1);
        adjacentArtwork(nextArt, state, state.index() + 1);
        pause.setText(playing ? "Ⅱ" : "▶");
        pause.setContentDescription(playing ? "Wstrzymaj" : "Odtwórz");
        boolean liked = !group.isEmpty() && graph.library.contains(Library.FAVORITES, group);
        favorite.setText(liked ? "♥" : "♡");
        favorite.setTextColor(liked ? ACCENT : PRIMARY);
        favorite.setContentDescription(liked ? "Usuń z ulubionych" : "Dodaj do ulubionych");
        shuffle.setTextColor(state.shuffle() ? ACCENT : SECONDARY);
        repeat.setTextColor(state.repeat() == Player.REPEAT_MODE_OFF ? SECONDARY : ACCENT);
        repeat.setText(state.repeat() == Player.REPEAT_MODE_ONE ? "↻¹" : "↻");
        repeat.setContentDescription(switch (state.repeat()) {
            case Player.REPEAT_MODE_ONE -> "Powtarzanie utworu";
            case Player.REPEAT_MODE_ALL -> "Powtarzanie kolejki";
            default -> "Powtarzanie wyłączone";
        });
        shuffle.setContentDescription(state.shuffle() ? "Losowanie włączone" : "Losowanie wyłączone");
        long position = controller == null ? 0 : controller.getCurrentPosition();
        long duration = controller == null ? C.TIME_UNSET : controller.getDuration();
        if (!dragging) {
            seek.setEnabled(duration > 0 && controller.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
            seek.setProgress(duration > 0 ? (int) (position * 1_000 / duration) : 0);
            seek.setSecondaryProgress(duration > 0 ? controller.getBufferedPercentage() * 10 : 0);
            playPosition.setText(clock(position));
            durationLabel.setText("−" + clock(duration > 0 ? duration - position : item == null ? 0 : item.seconds() * 1_000));
        }
        if (shownQueue != state.queue() || shownIndex != state.index()) {
            shownQueue = state.queue();
            shownIndex = state.index();
            nextTracks.removeAllViews();
            for (int i = 0; i < shownQueue.size(); i++) {
                int index = i;
                var entry = shownQueue.get(i);
                Item queued = entry.get(0);
                boolean selected = i == shownIndex;
                View divider = new View(this);
                divider.setBackgroundColor(0x35d4bed9);
                nextTracks.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
                LinearLayout row = horizontal();
                pad(row, 3, 10);
                row.setMinimumHeight(dp(56));
                row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2effffff), null,
                    new ColorDrawable(0xffffffff)));
                TextView number = text(selected ? "♫" : (i + 1) + ".", 15, selected ? ACCENT : SECONDARY);
                row.addView(number, new LinearLayout.LayoutParams(dp(40), -2));
                LinearLayout labels = vertical();
                TextView title = text(queued.title(), 15, selected ? ACCENT : PRIMARY);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                labels.addView(title);
                if (!queued.artist().isBlank()) {
                    TextView artist = text(queued.artist(), 13, SECONDARY);
                    artist.setSingleLine();
                    artist.setEllipsize(TextUtils.TruncateAt.END);
                    labels.addView(artist);
                }
                addWeighted(row, labels);
                TextView length = text(queued.seconds() > 0 ? clock(queued.seconds() * 1_000) : "", 13,
                    selected ? ACCENT : SECONDARY);
                length.setPadding(dp(10), 0, dp(4), 0);
                row.addView(length);
                row.setSelected(selected);
                row.setFocusable(true);
                row.setOnClickListener(view -> launch(state.queue(), index));
                nextTracks.addView(row);
            }
        }
    }

    private void toggle() {
        if (controller == null) return;
        if (controller.getPlaybackState() == Player.STATE_IDLE || controller.getPlaybackState() == Player.STATE_ENDED) {
            send(PlaybackService.RETRY);
        } else if (controller.getPlayWhenReady()) controller.pause();
        else controller.play();
    }

    private void launch(List<List<Item>> queue, int index) {
        var launch = new PlaybackService.Launch(queue, index);
        if (controller == null) queuedStart = launch;
        else {
            PlaybackService.pendingLaunch = launch;
            send(PlaybackService.OPEN);
        }
        show("Odtwarzacz");
    }

    private void send(String command) {
        if (controller != null) controller.sendCustomCommand(new SessionCommand(command, Bundle.EMPTY), Bundle.EMPTY);
    }

    private ImageView coverImage() {
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(background(PANEL, 12));
        image.setClipToOutline(true);
        return image;
    }

    private void adjacentArtwork(ImageView image, PlaybackService.Snapshot state, int index) {
        if (index < 0 || index >= state.queue().size()) {
            image.setVisibility(View.INVISIBLE);
            return;
        }
        image.setVisibility(View.VISIBLE);
        loadImage(image, state.queue().get(index).get(0).artwork());
    }

    private void loadImage(ImageView view, String url) {
        if (url.equals(view.getTag())) return;
        view.setTag(url);
        if (view == backdrop) view.setImageDrawable(null);
        else view.setImageResource(R.drawable.ic_music);
        if (!url.startsWith("https://")) return;
        Bitmap saved = artworkCache.get(url);
        if (saved != null) { showArtwork(view, saved); return; }
        images.submit(() -> {
            try (var response = graph.http.newCall(new okhttp3.Request.Builder().url(url).build()).execute()) {
                if (!response.isSuccessful() || response.body() == null) return;
                var source = response.body().source();
                if (response.body().contentLength() > 3_000_000 || source.request(3_000_001L)) return;
                byte[] data = source.readByteArray();
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                opts.inSampleSize = 1;
                while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 900) opts.inSampleSize *= 2;
                opts.inJustDecodeBounds = false;
                Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                if (bitmap == null) return;
                artworkCache.put(url, bitmap);
                handler.post(() -> { if (url.equals(view.getTag()) && !isDestroyed()) showArtwork(view, bitmap); });
            } catch (Exception ignored) {}
        });
    }

    private void showArtwork(ImageView view, Bitmap bitmap) {
        if (view == backdrop && Build.VERSION.SDK_INT < 31) {
            view.setImageBitmap(Bitmap.createScaledBitmap(bitmap, 16, 16, true));
            view.getDrawable().setFilterBitmap(true);
        } else {
            view.setImageBitmap(bitmap);
        }
    }

    private static String clock(long ms) {
        long seconds = Math.max(0, ms / 1_000);
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (runningSearch != null) runningSearch.cancel(true);
        tasks.shutdownNow();
        images.shutdownNow();
        if (connection != null) MediaController.releaseFuture(connection);
        super.onDestroy();
    }
}
