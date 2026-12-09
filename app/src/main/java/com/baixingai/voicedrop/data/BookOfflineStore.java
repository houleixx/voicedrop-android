package com.baixingai.voicedrop.data;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import com.baixingai.voicedrop.net.Api;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;


public final class BookOfflineStore {
    public interface Progress { void update(int percent); }

    private static final Pattern UNSAFE_SEGMENT = Pattern.compile("[\\\\/:?#%\\p{Cntrl}]");
    private static final Map<String, Integer> DOWNLOADING = new HashMap<>();
    private final File root;
    private final String slug;
    private final Uri base;
    private final String booksPath;
    private final Map<String, Long> legacyAudioLengths = new HashMap<>();
    private final Map<String, File> spoken = new ConcurrentHashMap<>();

    public BookOfflineStore(File filesDir, String webBase, String slug) {
        if (slug == null || !slug.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Invalid book slug");
        this.slug = slug;
        base = Uri.parse(webBase);
        booksPath = (base.getPath() == null ? "" : base.getPath()) + "/books/";
        root = new File(filesDir, "offline-books");
    }

    public String readerUrl() { return base + "/books/" + slug + "/"; }

    private File slot(String suffix) { return new File(root, slug + suffix); }

    private File published() {
        File current = slot("");
        return new File(current, "index.html").isFile() ? current : slot(".previous");
    }

    public boolean available() { return new File(published(), "index.html").isFile(); }

    public static int downloadProgress(String slug) {
        synchronized (DOWNLOADING) {
            Integer progress = DOWNLOADING.get(slug);
            return progress == null ? -1 : progress;
        }
    }

    public boolean downloading() { return downloadProgress(slug) >= 0; }

    private void reportProgress(Progress progress, int percent) {
        synchronized (DOWNLOADING) { DOWNLOADING.put(slug, percent); }
        progress.update(percent);
    }

    public void remove() throws IOException {
        synchronized (DOWNLOADING) {
            if (DOWNLOADING.containsKey(slug)) throw new IOException("Download in progress");
            delete(slot(".previous"));
            delete(slot(""));
        }
    }

    public int download(Progress progress) throws Exception {
        synchronized (DOWNLOADING) {
            if (DOWNLOADING.containsKey(slug)) throw new IOException("Download already in progress");
            DOWNLOADING.put(slug, 0);
        }
        File staging = slot(".downloading");
        try {
            delete(staging);
            if (!staging.mkdirs()) throw new IOException("Cannot create download directory");
            JSONObject list = new JSONObject(readText(readerUrl() + "?format=files"));
            JSONArray files = list.getJSONArray("files");
            JSONArray audio = list.getJSONArray("audio");
            if (!slug.equals(list.getString("slug"))) throw new IOException("Invalid book manifest");
            int total = Math.max(1, files.length() + audio.length());
            for (int i = 0; i < files.length(); i++) {
                JSONObject item = files.getJSONObject(i);
                String path = item.getString("path");
                if (!safePath(path) || path.equals("audio") || path.startsWith("audio/") || path.equals(".audio-verified")) {
                    throw new IOException("Invalid book path");
                }
                boolean html = path.endsWith(".html") || path.endsWith(".htm");
                boolean saved = mirror(readerUrl() + Api.path(path), new File(staging, path),
                        html ? -1 : item.getLong("size"), 1);
                if (!saved && html && !path.contains("/")) throw new IOException("Missing book page");
                reportProgress(progress, (i + 1) * 99 / total);
            }
            if (!new File(staging, "index.html").isFile()) throw new IOException("Missing book index");
            int missing = 0;
            for (int i = 0; i < audio.length(); i++) {
                String stem = audio.getString(i);
                if (!safeSegment(stem)) throw new IOException("Invalid audio path");
                String url = base + "/books/audiobook/" + slug + "/" + Api.path(stem);
                if (!mirrorCompletedAudio(url, new File(staging, "audio/" + stem + ".mp3"))) {
                    missing++;
                }
                reportProgress(progress, (files.length() + i + 1) * 99 / total);
            }
            if (!new File(staging, ".audio-verified").createNewFile()) throw new IOException("Cannot verify audio cache");
            File current = slot("");
            File previous = slot(".previous");
            synchronized (DOWNLOADING) {
                if (current.exists()) {
                    delete(previous);
                    if (!current.renameTo(previous)) throw new IOException("Cannot back up offline book");
                }
                if (!staging.renameTo(current)) throw new IOException("Cannot publish offline book");
                try { delete(previous); } catch (IOException ignored) {}
            }
            return missing;
        } finally {
            try { delete(staging); } finally {
                synchronized (DOWNLOADING) { DOWNLOADING.remove(slug); }
            }
        }
    }

    static boolean safeSegment(String value) {
        return value != null && !value.isEmpty() && !value.equals(".") && !value.equals("..")
                && !UNSAFE_SEGMENT.matcher(value).find();
    }

    static boolean safePath(String path) {
        for (String segment : path.split("/", -1)) if (!safeSegment(segment)) return false;
        return true;
    }

    String relativePath(Uri url) {
        if (!"https".equals(url.getScheme()) || !base.getAuthority().equals(url.getAuthority())) return null;
        String path = url.getPath();
        if (path == null) return null;
        String book = booksPath + slug;
        String audio = booksPath + "audiobook/" + slug + "/";
        if (path.startsWith(audio)) {
            String stem = path.substring(audio.length());
            return safeSegment(stem) ? "audio/" + stem + ".mp3" : null;
        }
        if (path.equals(book)) return "index.html";
        if (!path.startsWith(book + "/")) return null;
        String relative = path.substring(book.length() + 1);
        if (relative.isEmpty() || relative.endsWith("/")) relative += "index.html";
        else if (relative.equals("video")) relative = "video/index.html";
        return safePath(relative) ? relative : null;
    }

    public boolean isVideoPage(Uri url) {
        return "video/index.html".equals(relativePath(url));
    }

    public boolean contains(Uri url) {
        String path = relativePath(url);
        synchronized (DOWNLOADING) {
            return path != null && new File(published(), path).isFile();
        }
    }

    public WebResourceResponse serve(WebResourceRequest request, boolean online, BookSpeech speech) {
        String path = relativePath(request.getUrl());
        String method = request.getMethod();
        if (path == null || (!"GET".equals(method) && !"HEAD".equals(method))) return missing();
        boolean audio = path.startsWith("audio/");
        File directory = published();
        File file = new File(directory, path);
        if (audio && file.isFile() && online && !new File(directory, ".audio-verified").isFile()) {
            verifyLegacyAudio(request.getUrl().toString(), directory, file);
        }
        synchronized (DOWNLOADING) {
            file = new File(published(), path);
            if (file.isFile()) return serveFile(request, file, mime(path));
        }
        if (!audio) return missing();

        // Keep one source across HEAD and subsequent byte ranges, including network changes.
        File voice = spoken.get(path);
        if (voice != null && voice.isFile()) return serveFile(request, voice, "audio/wav");
        if (online) return null;
        if (speech == null) return missing();
        String stem = path.substring("audio/".length(), path.length() - ".mp3".length());
        voice = speech.render(new File(directory, stem + ".html"));
        if (voice == null) return missing();
        spoken.put(path, voice);
        return serveFile(request, voice, "audio/wav");
    }

    private void verifyLegacyAudio(String url, File directory, File file) {
        synchronized (legacyAudioLengths) {
            Long expected = legacyAudioLengths.get(url);
            if (expected == null) {
                expected = completedAudioLength(url);
                if (expected < 0) return; // Keep existing audio on temporary network errors.
                legacyAudioLengths.put(url, expected);
            }
            synchronized (DOWNLOADING) {
                if (directory.equals(published()) && !new File(directory, ".audio-verified").isFile()
                        && file.isFile() && file.length() != expected) {
                    file.delete();
                }
            }
        }
    }

    private static WebResourceResponse serveFile(WebResourceRequest request, File file, String mime) {
        try {
            long size = file.length();
            String range = null;
            for (Map.Entry<String, String> header : request.getRequestHeaders().entrySet()) {
                if ("Range".equalsIgnoreCase(header.getKey())) range = header.getValue();
            }
            long[] bounds = byteRange(range, size);
            long start = bounds == null ? 0 : bounds[0];
            long length = bounds == null ? size : bounds[1] - start + 1;
            Map<String, String> headers = new HashMap<>();
            headers.put("Accept-Ranges", "bytes");
            headers.put("Cache-Control", "no-store");
            headers.put("Content-Length", Long.toString(length));
            if (bounds != null) headers.put("Content-Range", "bytes " + start + "-" + bounds[1] + "/" + size);
            InputStream stream = null;
            if (!"HEAD".equals(request.getMethod())) {
                FileInputStream input = new FileInputStream(file);
                try { input.getChannel().position(start); }
                catch (IOException exception) { input.close(); throw exception; }
                stream = new FilterInputStream(input) {
                    private long remaining = length;
                    @Override public int read() throws IOException {
                        if (remaining == 0) return -1;
                        int value = in.read();
                        if (value != -1) remaining--;
                        return value;
                    }
                    @Override public int read(byte[] buffer, int offset, int count) throws IOException {
                        if (count == 0) return 0;
                        if (remaining == 0) return -1;
                        int read = in.read(buffer, offset, (int) Math.min(remaining, count));
                        if (read > 0) remaining -= read;
                        return read;
                    }
                };
            }
            return new WebResourceResponse(mime, mime.startsWith("text/") || mime.contains("javascript") ? "UTF-8" : null,
                    bounds == null ? 200 : 206, bounds == null ? "OK" : "Partial Content", headers, stream);
        } catch (IOException ignored) { return missing(); }
    }

    static long[] byteRange(String range, long size) {
        if (range == null || !range.matches("bytes=\\d*-\\d*") || size <= 0) return null;
        String[] parts = range.substring(6).split("-", -1);
        try {
            if (parts[0].isEmpty()) {
                long suffix = Long.parseLong(parts[1]);
                return suffix == 0 ? null : new long[]{size - Math.min(size, suffix), size - 1};
            }
            long first = Long.parseLong(parts[0]);
            long last = parts[1].isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(parts[1]));
            return first <= last ? new long[]{first, last} : null;
        } catch (NumberFormatException ignored) { return null; }
    }

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                java.util.Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String path) {
        String extension = path.substring(path.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        switch (extension) {
            case "js": case "mjs": return "text/javascript";
            case "woff2": return "font/woff2";
            case "woff": return "font/woff";
            case "md": return "text/plain";
            default:
                String value = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
                return value == null ? "application/octet-stream" : value;
        }
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("X-VD-Platform", "android");
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(120_000);
        return connection;
    }

    static boolean mirrorCompletedAudio(String url, File destination) throws InterruptedException {
        long expected = completedAudioLength(url);
        return expected > 0 && mirror(url, destination, expected, 1);
    }

    private static long completedAudioLength(String url) {
        HttpURLConnection connection = null;
        try {
            connection = connect(url);
            connection.setRequestMethod("HEAD");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setConnectTimeout(5_000);
            connection.setReadTimeout(10_000);
            int status = connection.getResponseCode();
            return status == 404 ? 0 : audioLength(status, connection.getHeaderField("Content-Length"));
        } catch (IOException ignored) {
            return -1;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static long audioLength(int status, String header) {
        if (status != 200 || header == null || !header.matches("[0-9]+")) return -1;
        try {
            long length = Long.parseLong(header);
            return length > 0 ? length : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String readText(String url) throws IOException {
        HttpURLConnection connection = connect(url);
        try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            copy(input, output);
            return output.toString("UTF-8");
        } finally { connection.disconnect(); }
    }

    private static boolean mirror(String url, File destination, long expected, int minimum) throws InterruptedException {
        File parent = destination.getParentFile();
        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) return false;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (attempt > 0) Thread.sleep(1000L * attempt);
            HttpURLConnection connection = null;
            try {
                connection = connect(url);
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                if (status == 404) return false;
                if (status != 200) continue;
                try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(destination)) {
                    copy(input, output);
                }
                if (destination.length() >= minimum && (expected < 0 || destination.length() == expected)) return true;
            } catch (IOException ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            destination.delete();
        }
        return false;
    }

    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            output.write(buffer, 0, count);
        }
    }

    private static void delete(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        if (file.exists() && !file.delete()) throw new IOException("Cannot remove offline book file");
    }
}
