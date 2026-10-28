package com.baixingai.voicedrop.core;

/** Keeps an old page's asynchronous draw callback from revealing a newer loading page. */
public final class BookReaderLoadState {
    private long generation;
    private String url;
    private boolean loading;

    public void start(String url) {
        generation++;
        this.url = url;
        loading = true;
    }

    public long finished(String url) {
        return loading && this.url != null && this.url.equals(url) ? generation : -1;
    }

    public boolean reveal(long generation) {
        if (!loading || generation != this.generation) return false;
        loading = false;
        return true;
    }

    public void cancel() {
        generation++;
        loading = false;
    }
}
