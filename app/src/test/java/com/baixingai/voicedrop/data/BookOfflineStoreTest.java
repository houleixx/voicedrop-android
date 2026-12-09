package com.baixingai.voicedrop.data;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BookOfflineStoreTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void offlineDownloadSkipsUnfinishedAudioAndRejectsATruncated200() throws Exception {
        AtomicInteger unfinishedGets = new AtomicInteger();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(10_000);
            Future<?> responses = worker.submit(() -> {
                for (int i = 0; i < 7; i++) {
                    try (Socket socket = server.accept()) {
                        writeAudioResponse(socket, unfinishedGets);
                    }
                }
                return null;
            });
            String base = "http://127.0.0.1:" + server.getLocalPort();
            File audio = new File(temporary.getRoot(), "chapter.mp3");
            assertFalse(BookOfflineStore.mirrorCompletedAudio(base + "/unfinished", audio));
            assertEquals(0, unfinishedGets.get());
            assertFalse(BookOfflineStore.mirrorCompletedAudio(base + "/truncated", audio));
            assertFalse(audio.exists());
            assertTrue(BookOfflineStore.mirrorCompletedAudio(base + "/full", audio));
            assertEquals(32_000, audio.length());
            responses.get();
        } finally {
            worker.shutdownNow();
        }
    }

    private static void writeAudioResponse(Socket socket, AtomicInteger unfinishedGets) throws Exception {
        BufferedReader request = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        String[] line = request.readLine().split(" ");
        while (!request.readLine().isEmpty()) {}
        boolean head = line[0].equals("HEAD");
        boolean unfinished = line[1].equals("/unfinished");
        if (unfinished && !head) unfinishedGets.incrementAndGet();
        int size = unfinished ? 0 : !head && line[1].equals("/truncated") ? 24_000 : 32_000;
        String status = unfinished ? "404 Not Found" : "200 OK";
        OutputStream response = socket.getOutputStream();
        response.write(("HTTP/1.1 " + status + "\r\nContent-Length: " + size
                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        if (!head && size > 0) response.write(new byte[size]);
        response.flush();
    }

    @Test public void bookPathsKeepNestedAssetsAndRejectTraversal() {
        assertTrue(BookOfflineStore.safePath("video/fonts/正文.woff2"));
        assertTrue(BookOfflineStore.safePath("_src/book.json"));
        for (String path : new String[]{"", "/index.html", "video/../index.html", "video//a.js",
                "video/%2e%2e", "video\\a.js", "video/a.js?version", "video/a.js\n"}) {
            assertFalse(path, BookOfflineStore.safePath(path));
        }
    }

    @Test public void onlyACompletedAudioHeadWithPositiveLengthCanBeMirrored() {
        assertEquals(128, BookOfflineStore.audioLength(200, "128"));
        assertEquals(-1, BookOfflineStore.audioLength(404, "128"));
        assertEquals(-1, BookOfflineStore.audioLength(206, "128"));
        for (String length : new String[]{null, "0", "abc", "2.5", "-1", "99999999999999999999"}) {
            assertEquals(-1, BookOfflineStore.audioLength(200, length));
        }
    }

    @Test public void audioRangesSupportOpenEndedAndSuffixRequests() {
        assertArrayEquals(new long[]{10, 29}, BookOfflineStore.byteRange("bytes=10-29", 100));
        assertArrayEquals(new long[]{90, 99}, BookOfflineStore.byteRange("bytes=90-", 100));
        assertArrayEquals(new long[]{90, 99}, BookOfflineStore.byteRange("bytes=-10", 100));
        assertNull(BookOfflineStore.byteRange("bytes=100-", 100));
        assertNull(BookOfflineStore.byteRange("bytes=0-5,10-15", 100));
    }
}
