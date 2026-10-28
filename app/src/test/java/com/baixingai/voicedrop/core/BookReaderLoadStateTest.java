package com.baixingai.voicedrop.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class BookReaderLoadStateTest {
    @Test public void waitsForMatchingPageAndRevealsOnlyOnce() {
        BookReaderLoadState state = new BookReaderLoadState();
        state.start("chapter-a");
        assertEquals(-1, state.finished("other"));
        assertFalse(state.reveal(-1));
        long draw = state.finished("chapter-a");
        assertTrue(state.reveal(draw));
        assertFalse(state.reveal(draw));
    }

    @Test public void oldDrawCannotRevealNewNavigationEvenOnSameUrlReload() {
        BookReaderLoadState state = new BookReaderLoadState();
        state.start("chapter-a");
        long oldDraw = state.finished("chapter-a");
        state.start("chapter-a");
        assertFalse(state.reveal(oldDraw));
        assertTrue(state.reveal(state.finished("chapter-a")));
    }

    @Test public void failureOrDestructionCancelsPendingRevealAndAllowsRetry() {
        BookReaderLoadState state = new BookReaderLoadState();
        state.start("chapter-a");
        long draw = state.finished("chapter-a");
        state.cancel();
        assertFalse(state.reveal(draw));
        assertEquals(-1, state.finished("chapter-a"));
        state.start("chapter-a");
        assertTrue(state.reveal(state.finished("chapter-a")));
    }
}
