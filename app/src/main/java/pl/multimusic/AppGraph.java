package pl.multimusic;

import android.content.Context;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;

final class AppGraph {
    private static AppGraph instance;
    final OkHttpClient http = new OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS)
        .connectTimeout(4, TimeUnit.SECONDS).retryOnConnectionFailure(false).build();
    final Library library;
    final SourceManager sources;

    private AppGraph(Context context) {
        NewPipeProvider.initialize(http);
        List<MusicProvider> providers = List.of(new NewPipeProvider(false),
            new InnerTubeProvider(http), new NewPipeProvider(true), new AudiusProvider(http), new DeezerCatalog(http));
        library = new Library(context, providers);
        sources = new SourceManager(providers);
    }

    static synchronized AppGraph get(Context context) {
        if (instance == null) instance = new AppGraph(context.getApplicationContext());
        return instance;
    }
}
