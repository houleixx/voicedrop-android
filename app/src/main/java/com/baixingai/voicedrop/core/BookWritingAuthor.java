package com.baixingai.voicedrop.core;

/** Keeps a late profile response from replacing an author the user already edited or cleared. */
public final class BookWritingAuthor {
    private String draft = "";
    private String loadedName;
    private boolean edited;

    public String draft() { return draft; }
    public String loadedName() { return loadedName; }
    public boolean edited() { return edited; }

    public void edit(String value) {
        draft = value == null ? "" : value;
        edited = true;
    }

    public void load(String name) {
        loadedName = clean(name);
        if (!edited) draft = loadedName;
    }

    public BookWritingAuthor copy() {
        BookWritingAuthor copy = new BookWritingAuthor();
        copy.draft = draft;
        copy.loadedName = loadedName;
        copy.edited = edited;
        return copy;
    }

    /** null means no write; an empty string means an intentional name removal. */
    public static String nameToSave(String draft, String loaded) {
        String name = clean(draft);
        return loaded == null ? (name.isEmpty() ? null : name) : (name.equals(loaded) ? null : name);
    }

    public static String clean(String value) { return value == null ? "" : value.trim(); }
}
