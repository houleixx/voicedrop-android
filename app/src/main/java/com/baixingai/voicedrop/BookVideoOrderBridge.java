package com.baixingai.voicedrop;

import android.net.Uri;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import com.baixingai.voicedrop.data.AuthStore;
import com.baixingai.voicedrop.net.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.Executor;
import org.json.JSONObject;

/** Adapts the existing waiting page to Android's origin-scoped WebView bridge. */
final class BookVideoOrderBridge {
    private static final String ENDPOINT = "https://lab.jianshuo.dev/api/video-book?slug=";
    private static final String CHANNEL = "voiceDropVideoOrder";

    interface PageLocation { String current(); }

    private BookVideoOrderBridge() {}

    static boolean install(WebView web, String base, String slug, AuthStore auth, Executor io, PageLocation page) {
        if (!validSlug(slug)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false;
        Uri baseUri = Uri.parse(base);
        String origin = baseUri.getScheme() + "://" + baseUri.getAuthority();
        Set<String> origins = Collections.singleton(origin);
        String path = videoPath(baseUri, slug);
        WebViewCompat.addWebMessageListener(web, CHANNEL, origins, (view, message, source, mainFrame, reply) -> {
            if (!mainFrame || !origin.equals(source.getScheme() + "://" + source.getAuthority())
                    || !isTrustedVideoPath(page.current(), origin, path) || !slug.equals(message.getData())) {
                reply.postMessage("{}");
                return;
            }
            io.execute(() -> {
                JSONObject status = order(slug, auth);
                String json = status.toString();
                view.post(() -> reply.postMessage(json));
            });
        });
        WebViewCompat.addDocumentStartJavaScript(web, script(path), origins);
        return true;
    }

    private static String videoPath(Uri base, String slug) {
        String prefix = base.getPath();
        return (prefix == null ? "" : prefix) + "/books/" + slug + "/video";
    }

    static boolean isVideoPage(String url, String base, String slug) {
        if (!validSlug(slug)) return false;
        Uri uri = Uri.parse(base);
        return isTrustedVideoPath(url, uri.getScheme() + "://" + uri.getAuthority(), videoPath(uri, slug));
    }

    private static boolean validSlug(String slug) {
        return slug != null && slug.matches("[a-z0-9][a-z0-9-]{0,80}");
    }

    static JSONObject order(String slug, AuthStore auth) {
        if (!validSlug(slug)) return new JSONObject();
        try {
            HttpClient.Response response = new HttpClient().postJson(ENDPOINT + slug, auth.bearer(),
                    "{}".getBytes(StandardCharsets.UTF_8),
                    new HttpClient.RequestOptions().readTimeoutMs(20_000));
            JSONObject body = new JSONObject(response.text());
            if (body.optString("slug").equals(slug) && body.has("state")) return body;
        } catch (Exception ignored) { }
        return new JSONObject();
    }

    static String script(String path) {
        return "(function(){"
                + "if(window.top!==window.self)return;"
                + "var path=" + JSONObject.quote(path) + ";"
                + "if(![path,path+'/',path+'/index.html'].includes(location.pathname))return;"
                + "var result;"
                + "window.webkit=window.webkit||{};"
                + "window.webkit.messageHandlers=window.webkit.messageHandlers||{};"
                + "window.webkit.messageHandlers.vdVideoOrder={postMessage:function(order){"
                + "if(!result)result=new Promise(function(resolve,reject){"
                + CHANNEL + ".onmessage=function(e){try{resolve(JSON.parse(e.data));}catch(err){reject(err);}};"
                + CHANNEL + ".postMessage(order.slug);"
                + "});return result;}};"
                + "})();";
    }

    private static boolean isTrustedVideoPath(String page, String origin, String path) {
        if (page == null) return false;
        Uri uri = Uri.parse(page);
        return origin.equals(uri.getScheme() + "://" + uri.getAuthority()) && matchesPath(uri.getPath(), path);
    }

    static boolean matchesPath(String candidate, String path) {
        return path.equals(candidate) || (path + "/").equals(candidate) || (path + "/index.html").equals(candidate);
    }
}
