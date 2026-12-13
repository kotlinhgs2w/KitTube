/*
 * KitsuTube (GPL-3.0). Asks NewPipeExtractor what a video can be downloaded as.
 */
package cat.kitsune.extract;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class Extract {

    /** Called by reflection from the download screen; answers JSON. */
    public static String streams(String url) throws Exception {
        NewPipe.init(new Http());
        StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, url);
        JSONArray video = new JSONArray();
        List<VideoStream> all = new ArrayList<>(info.getVideoOnlyStreams());
        all.addAll(info.getVideoStreams());
        for (VideoStream s : all) {
            MediaFormat format = s.getFormat();
            if (!s.isUrl() || s.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
            if (format != MediaFormat.MPEG_4 && format != MediaFormat.WEBM) continue;
            int height = s.getHeight() > 0 ? s.getHeight()
                    : Integer.parseInt(s.getResolution().split("p")[0]);
            video.put(new JSONObject()
                    .put("url", s.getContent())
                    .put("height", height)
                    .put("fps", s.getFps() > 0 ? s.getFps() : 30)
                    .put("container", format == MediaFormat.WEBM ? "webm" : "mp4")
                    .put("codec", s.getCodec() == null ? "" : s.getCodec())
                    .put("muxed", !s.isVideoOnly())
                    .put("size", s.getItagItem() == null ? 0 : Math.max(0, s.getItagItem().getContentLength())));
        }
        JSONArray audio = new JSONArray();
        for (AudioStream s : info.getAudioStreams()) {
            MediaFormat format = s.getFormat();
            if (!s.isUrl() || s.getDeliveryMethod() != DeliveryMethod.PROGRESSIVE_HTTP) continue;
            if (format != MediaFormat.M4A && format != MediaFormat.WEBMA_OPUS && format != MediaFormat.WEBMA) continue;
            AudioTrackType track = s.getAudioTrackType();
            audio.put(new JSONObject()
                    .put("url", s.getContent())
                    .put("container", format == MediaFormat.M4A ? "mp4" : "webm")
                    .put("bitrate", s.getAverageBitrate())
                    // a dubbed track is not what was asked for
                    .put("original", track == null || track == AudioTrackType.ORIGINAL ? 1 : 0)
                    .put("size", s.getItagItem() == null ? 0 : Math.max(0, s.getItagItem().getContentLength())));
        }
        return new JSONObject().put("title", info.getName()).put("video", video).put("audio", audio).toString();
    }

    private static final class Http extends Downloader {
        @Override
        public Response execute(Request request) throws java.io.IOException {
            HttpURLConnection link = (HttpURLConnection) new URL(request.url()).openConnection();
            link.setConnectTimeout(20000);
            link.setReadTimeout(30000);
            link.setRequestMethod(request.httpMethod());
            link.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0");
            for (Map.Entry<String, List<String>> header : request.headers().entrySet()) {
                boolean first = true;
                for (String value : header.getValue()) {
                    if (first) link.setRequestProperty(header.getKey(), value);
                    else link.addRequestProperty(header.getKey(), value);
                    first = false;
                }
            }
            byte[] body = request.dataToSend();
            if (body != null) {
                link.setDoOutput(true);
                try (OutputStream out = link.getOutputStream()) {
                    out.write(body);
                }
            }
            int code = link.getResponseCode();
            ByteArrayOutputStream read = new ByteArrayOutputStream();
            try (InputStream in = code >= 400 ? link.getErrorStream() : link.getInputStream()) {
                if (in != null) {
                    byte[] buffer = new byte[1 << 16];
                    for (int n; (n = in.read(buffer)) > 0; ) read.write(buffer, 0, n);
                }
            }
            return new Response(code, link.getResponseMessage(), link.getHeaderFields(),
                    read.toString("UTF-8"), link.getURL().toString());
        }
    }
}
