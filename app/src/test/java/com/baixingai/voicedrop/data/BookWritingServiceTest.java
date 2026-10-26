package com.baixingai.voicedrop.data;

import com.baixingai.voicedrop.core.BookWritingAuthor;
import com.baixingai.voicedrop.net.HttpClient;
import org.json.JSONObject;
import org.junit.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class BookWritingServiceTest {
    private static final class Fake implements BookWritingService.Gateway {
        final List<String> calls = new ArrayList<>();
        String profile = "原名";
        boolean failLoad, failSave, sessionChanged, changeAfterLoad, changeAfterSave;
        @Override public void checkIdentity() throws BookWritingService.SessionException {
            if (sessionChanged) throw new BookWritingService.SessionException();
        }
        int responseCode = 202;
        String response = "{\"ok\":true,\"queued\":true}";
        JSONObject body;
        @Override public String loadAuthor() throws Exception {
            calls.add("load");
            if (failLoad) throw new IOException("profile unavailable");
            if (changeAfterLoad) sessionChanged = true;
            return profile;
        }
        @Override public void saveAuthor(String name) throws Exception {
            calls.add("save:" + name);
            if (failSave) throw new IllegalStateException("save name HTTP 500");
            profile = name;
            if (changeAfterSave) sessionChanged = true;
        }
        @Override public HttpClient.Response create(JSONObject body) {
            calls.add("create"); this.body = body;
            return new HttpClient.Response(responseCode, response.getBytes(StandardCharsets.UTF_8));
        }
    }
    private static BookWritingAuthor author(String loaded, String draft) {
        BookWritingAuthor author = new BookWritingAuthor();
        if (loaded != null) author.load(loaded);
        if (draft != null) author.edit(draft);
        return author;
    }
    @Test public void emptySeedCannotLoadSaveOrCreate() throws Exception {
        Fake g = new Fake();
        try { new BookWritingService(g).submit("  ", author(null, "新名"), false); fail(); }
        catch (IllegalArgumentException expected) { assertTrue(g.calls.isEmpty()); }
    }
    @Test public void accountChangedAfterReadCannotSaveOrCreate() throws Exception {
        Fake g = new Fake(); g.changeAfterLoad = true;
        try { new BookWritingService(g).submit("seed", author(null, ""), false); fail(); }
        catch (BookWritingService.SessionException expected) { assertEquals(Arrays.asList("load"), g.calls); }
    }
    @Test public void accountChangedAfterSaveCannotCreate() throws Exception {
        Fake g = new Fake(); g.changeAfterSave = true;
        try { new BookWritingService(g).submit("seed", author("原名", "新名"), false); fail(); }
        catch (BookWritingService.SessionException expected) { assertEquals(Arrays.asList("save:新名"), g.calls); }
    }
    @Test public void accountAlreadyChangedCannotDoAnyWork() throws Exception {
        Fake g = new Fake(); g.sessionChanged = true;
        try { new BookWritingService(g).submit("seed", author("原名", "新名"), false); fail(); }
        catch (BookWritingService.SessionException expected) { assertTrue(g.calls.isEmpty()); }
    }
    @Test public void unchangedAuthorDoesNotSaveAndRequestIncludesHidden() throws Exception {
        Fake g = new Fake();
        assertTrue(new BookWritingService(g).submit("seed", author("原名", "  原名  "), true).accepted);
        assertEquals(Arrays.asList("create"), g.calls);
        assertEquals("原名", g.body.getString("author"));
        assertEquals("seed", g.body.getString("seed"));
        assertTrue(g.body.getBoolean("hidden"));
    }
    @Test public void changedNameIsTrimmedAndSavedBeforeChargeableRequest() throws Exception {
        Fake g = new Fake();
        new BookWritingService(g).submit("seed", author("原名", " 新名 "), false);
        assertEquals(Arrays.asList("save:新名", "create"), g.calls);
        assertEquals("新名", g.body.getString("author"));
        assertFalse(g.body.getBoolean("hidden"));
    }
    @Test public void clearingKnownAuthorSavesEmptyBeforeOmittingAuthor() throws Exception {
        Fake g = new Fake();
        new BookWritingService(g).submit("seed", author("原名", "  "), false);
        assertEquals(Arrays.asList("save:", "create"), g.calls);
        assertEquals("", g.profile);
        assertFalse(g.body.has("author"));
    }
    @Test public void failedNameSaveNeverCreatesBook() throws Exception {
        Fake g = new Fake(); g.failSave = true;
        try {
            new BookWritingService(g).submit("seed", author("原名", "新名"), false);
            fail("must block book creation");
        } catch (BookWritingService.AuthorException expected) {
            assertEquals(Arrays.asList("save:新名"), g.calls);
            assertNull(g.body);
        }
    }
    @Test public void failedClearNeverCreatesBook() throws Exception {
        Fake g = new Fake(); g.failSave = true;
        try {
            new BookWritingService(g).submit("seed", author("原名", ""), false);
            fail("must block book creation");
        } catch (BookWritingService.AuthorException expected) { assertNull(g.body); }
    }
    @Test public void unknownUntouchedAuthorRetriesProfileAndKeepsItsName() throws Exception {
        Fake g = new Fake();
        new BookWritingService(g).submit("seed", author(null, null), false);
        assertEquals(Arrays.asList("load", "create"), g.calls);
        assertEquals("原名", g.body.getString("author"));
    }
    @Test public void unknownExplicitlyClearedAuthorLoadsThenClears() throws Exception {
        Fake g = new Fake();
        new BookWritingService(g).submit("seed", author(null, ""), true);
        assertEquals(Arrays.asList("load", "save:", "create"), g.calls);
        assertFalse(g.body.has("author"));
    }
    @Test public void unknownBlankAndReadFailureNeverCreatesBook() throws Exception {
        Fake g = new Fake(); g.failLoad = true;
        try {
            new BookWritingService(g).submit("seed", author(null, null), false);
            fail("must block book creation");
        } catch (BookWritingService.AuthorException expected) {
            assertEquals(Arrays.asList("load"), g.calls);
            assertNull(g.body);
        }
    }
    @Test public void unknownProfileWithExplicitNameSavesWithoutRequiringRead() throws Exception {
        Fake g = new Fake(); g.failLoad = true;
        new BookWritingService(g).submit("seed", author(null, "新名"), false);
        assertEquals(Arrays.asList("save:新名", "create"), g.calls);
    }
    @Test public void absentProfileNameIsKnownBlank() throws Exception {
        Fake g = new Fake(); g.profile = "";
        new BookWritingService(g).submit("seed", author(null, null), false);
        assertEquals(Arrays.asList("load", "create"), g.calls);
        assertFalse(g.body.has("author"));
    }
    @Test public void serverBalanceFailureRetainsExistingResultContract() throws Exception {
        Fake g = new Fake(); g.responseCode = 402; g.response = "{\"need_suanli\":320,\"suanli\":12}";
        var result = new BookWritingService(g).submit("seed", author("原名", null), false);
        assertFalse(result.accepted);
        assertEquals(Double.valueOf(12), result.balance);
    }
    @Test public void lateProfileResponseCannotReplaceEditedOrClearedDraft() {
        BookWritingAuthor a = author(null, "填写中"); a.load("原名");
        assertEquals("填写中", a.draft()); assertEquals("原名", a.loadedName());
        a.edit(""); a.load("新加载名"); assertEquals("", a.draft());
        assertEquals("", BookWritingAuthor.nameToSave(a.draft(), a.loadedName()));
    }
    @Test public void submitSnapshotIsIndependentOfLaterEditing() {
        BookWritingAuthor a = author("原名", "待提交"); BookWritingAuthor copy = a.copy();
        a.edit("后来"); a.load("另一个名字");
        assertEquals("待提交", copy.draft()); assertEquals("原名", copy.loadedName());
    }
}
