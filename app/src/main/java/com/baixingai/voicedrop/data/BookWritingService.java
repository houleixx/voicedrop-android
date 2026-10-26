package com.baixingai.voicedrop.data;

import com.baixingai.voicedrop.core.BookWritingAuthor;
import com.baixingai.voicedrop.core.BookWritingResult;
import com.baixingai.voicedrop.net.HttpClient;
import org.json.JSONObject;

/** Saves the selected byline before a chargeable book request can be sent. */
public final class BookWritingService {
    public interface Gateway {
        default void checkIdentity() throws Exception {}
        String loadAuthor() throws Exception;
        void saveAuthor(String name) throws Exception;
        HttpClient.Response create(JSONObject body) throws Exception;
    }
    public static final class AuthorException extends Exception {
        public AuthorException(String message, Exception cause) { super(message, cause); }
    }
    public static final class SessionException extends Exception {
        public SessionException() { super("账号已切换，请重新打开写书页面"); }
    }
    private final Gateway gateway;
    public BookWritingService(Gateway gateway) { this.gateway = gateway; }

    public BookWritingResult submit(String seed, BookWritingAuthor author, boolean hidden) throws Exception {
        if (seed == null || seed.trim().isEmpty()) throw new IllegalArgumentException("empty seed");
        gateway.checkIdentity();
        // Unknown + blank is ambiguous: retry the profile rather than erase it or silently use its name.
        if (author.loadedName() == null && BookWritingAuthor.clean(author.draft()).isEmpty()) {
            try { author.load(gateway.loadAuthor()); }
            catch (Exception e) { throw new AuthorException("无法读取作者名字，请稍后重试或填写作者", e); }
            gateway.checkIdentity();
        }
        String name = BookWritingAuthor.clean(author.draft());
        String toSave = BookWritingAuthor.nameToSave(name, author.loadedName());
        if (toSave != null) {
            try { gateway.saveAuthor(toSave); }
            catch (Exception e) { throw new AuthorException("作者名字未保存，尚未提交写书，请重试", e); }
            gateway.checkIdentity();
        }
        JSONObject body = new JSONObject().put("seed", seed).put("hidden", hidden);
        // The existing API falls back to profile.name for an omitted/blank author.
        // An intentional blank has already been successfully saved above.
        if (!name.isEmpty()) body.put("author", name);
        gateway.checkIdentity();
        HttpClient.Response response = gateway.create(body);
        return BookWritingResult.from(response.code, response.text());
    }
}
