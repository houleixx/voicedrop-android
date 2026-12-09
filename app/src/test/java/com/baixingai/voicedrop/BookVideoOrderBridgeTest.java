package com.baixingai.voicedrop;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BookVideoOrderBridgeTest {
    @Test public void onlyTheSelectedBooksVideoRouteMayOrder() {
        String path = "/voicedrop/books/example/video";
        assertTrue(BookVideoOrderBridge.matchesPath(path, path));
        assertTrue(BookVideoOrderBridge.matchesPath(path + "/", path));
        assertTrue(BookVideoOrderBridge.matchesPath(path + "/index.html", path));
        assertFalse(BookVideoOrderBridge.matchesPath(path + "/other.html", path));
        assertFalse(BookVideoOrderBridge.matchesPath("/voicedrop/books/another/video/", path));
        assertFalse(BookVideoOrderBridge.matchesPath("/books/example/video/", path));
    }
}
