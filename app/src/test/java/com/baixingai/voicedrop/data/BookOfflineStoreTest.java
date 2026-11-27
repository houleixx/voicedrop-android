package com.baixingai.voicedrop.data;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BookOfflineStoreTest {
    @Test public void bookPathsKeepNestedAssetsAndRejectTraversal() {
        assertTrue(BookOfflineStore.safePath("video/fonts/正文.woff2"));
        assertTrue(BookOfflineStore.safePath("_src/book.json"));
        for (String path : new String[]{"", "/index.html", "video/../index.html", "video//a.js",
                "video/%2e%2e", "video\\a.js", "video/a.js?version", "video/a.js\n"}) {
            assertFalse(path, BookOfflineStore.safePath(path));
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
