package pl.multimusic;

import java.io.IOException;
import java.util.List;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.channel.ChannelInfo;
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.*;
import static pl.multimusic.MusicProvider.Kind.*;

final class NewPipeProvider implements MusicProvider {
    private final boolean soundCloud;
    private final StreamingService service;

    NewPipeProvider(boolean soundCloud) {
        this.soundCloud = soundCloud;
        this.service = soundCloud ? ServiceList.SoundCloud : ServiceList.YouTube;
    }

    static void initialize(OkHttpClient http) {
        NewPipe.init(new Downloader() {
            @Override public Response execute(Request request) throws IOException {
                okhttp3.Request.Builder outgoing = new okhttp3.Request.Builder().url(request.url());
                request.headers().forEach((key, values) -> values.forEach(value -> outgoing.addHeader(key, value)));
                byte[] data = request.dataToSend();
                RequestBody body = data == null && !request.httpMethod().equals("POST") ? null
                    : RequestBody.create(data == null ? new byte[0] : data, null);
                try (okhttp3.Response reply = http.newCall(outgoing.method(request.httpMethod(), body).build()).execute()) {
                    return new Response(reply.code(), reply.message(), reply.headers().toMultimap(),
                        reply.body() == null ? "" : reply.body().string(), reply.request().url().toString());
                }
            }
        });
    }

    @Override public String id() { return soundCloud ? "SoundCloud" : "YouTube · NewPipe"; }
    @Override public String version() { return BuildConfig.NEWPIPE_VERSION; }

    @Override public List<Item> search(String query, Kind kind) throws Exception {
        String filter = soundCloud ? switch (kind) {
            case TRACK -> "tracks";
            case ARTIST -> "users";
            case PLAYLIST -> "playlists";
            case ALBUM -> "";
        } : switch (kind) {
            case TRACK -> "music_songs";
            case ALBUM -> "music_albums";
            case ARTIST -> "channels";
            case PLAYLIST -> "music_playlists";
        };
        if (filter.isEmpty()) return List.of();
        if (soundCloud || kind != TRACK) return searchWithFilter(query, kind, filter);
        try {
            List<Item> found = searchWithFilter(query, kind, filter);
            if (!found.isEmpty()) return found;
        } catch (IOException | org.schabi.newpipe.extractor.exceptions.ExtractionException failure) {
            try {
                return searchWithFilter(query, kind, "videos");
            } catch (Exception fallback) {
                fallback.addSuppressed(failure);
                throw fallback;
            }
        }
        return searchWithFilter(query, kind, "videos");
    }

    private List<Item> searchWithFilter(String query, Kind kind, String filter) throws Exception {
        var handler = service.getSearchQHFactory().fromQuery(query, List.of(filter), "");
        return SearchInfo.getInfo(service, handler).getRelatedItems().stream()
            .filter(item -> item.getInfoType().name().equals(switch (kind) {
                case TRACK -> "STREAM";
                case ARTIST -> "CHANNEL";
                case ALBUM, PLAYLIST -> "PLAYLIST";
            })).limit(30).map(item -> convert(item, kind)).collect(java.util.stream.Collectors.toList());
    }

    @Override public List<Item> contents(Item item) throws Exception {
        if (item.kind() == TRACK) return List.of(item);
        List<? extends InfoItem> children;
        if (item.kind() == ARTIST) {
            var tabs = ChannelInfo.getInfo(service, item.id()).getTabs();
            if (tabs.isEmpty()) return List.of();
            var tab = tabs.stream().filter(entry -> entry.getContentFilters().contains("videos"))
                .findFirst().orElse(tabs.get(0));
            children = ChannelTabInfo.getInfo(service, tab).getRelatedItems();
        } else {
            children = PlaylistInfo.getInfo(service, item.id()).getRelatedItems();
        }
        return children.stream().filter(StreamInfoItem.class::isInstance)
            .limit(40).map(child -> convert(child, TRACK)).collect(java.util.stream.Collectors.toList());
    }

    private Item convert(InfoItem item, Kind kind) {
        String artist = item instanceof StreamInfoItem track ? track.getUploaderName()
            : item instanceof PlaylistInfoItem playlist ? playlist.getUploaderName() : "";
        long seconds = item instanceof StreamInfoItem track ? track.getDuration() : 0;
        var images = item.getThumbnails();
        String artwork = images.isEmpty() ? "" : images.get(images.size() - 1).getUrl();
        return new Item(id(), item.getUrl(), kind, item.getName(), artist == null ? "" : artist,
            seconds, "", artwork, item.getUrl());
    }

    @Override public List<Stream> streams(Item track) throws Exception {
        var info = StreamInfo.getInfo(service, track.id());
        return info.getAudioStreams().stream().filter(org.schabi.newpipe.extractor.stream.Stream::isUrl)
            .filter(s -> s.getDeliveryMethod() == DeliveryMethod.PROGRESSIVE_HTTP || s.getDeliveryMethod() == DeliveryMethod.HLS)
            .map(s -> new Stream(s.getContent(), s.getDeliveryMethod() == DeliveryMethod.HLS
                ? "application/x-mpegURL" : null, s.getAverageBitrate(), expiry(s.getContent()))).collect(java.util.stream.Collectors.toList());
    }

    private static long expiry(String url) {
        var match = java.util.regex.Pattern.compile("[?&]expire=(\\d{9,12})(?:&|$)").matcher(url);
        return match.find() ? Long.parseLong(match.group(1)) * 1000 : 0;
    }
}
