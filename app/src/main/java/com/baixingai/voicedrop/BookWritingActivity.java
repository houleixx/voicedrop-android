package com.baixingai.voicedrop;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.baixingai.voicedrop.core.BookWritingResult;
import com.baixingai.voicedrop.core.BookWritingAuthor;
import com.baixingai.voicedrop.data.BookWritingService;
import com.baixingai.voicedrop.data.SettingsStore;
import com.baixingai.voicedrop.ui.IosSwitch;
import com.baixingai.voicedrop.core.BookWritingSeed;
import com.baixingai.voicedrop.data.AuthStore;
import com.baixingai.voicedrop.data.ReferralManager;
import com.baixingai.voicedrop.data.Prices;
import com.baixingai.voicedrop.data.UsageStore;
import com.baixingai.voicedrop.net.HttpClient;
import com.baixingai.voicedrop.net.Api;
import com.baixingai.voicedrop.ui.PageTitleBar;
import com.baixingai.voicedrop.ui.SystemBarDefaults;
import com.baixingai.voicedrop.ui.Theme;
import com.baixingai.voicedrop.ui.WechatShareLoadingDialog;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native Android counterpart of iOS BookWritingSheet. */
public final class BookWritingActivity extends VoiceDropActivity {
    static final String API = "https://lab.jianshuo.dev/api/book";
    static final int SHELF_ICON_RES_ID = R.drawable.ic_about_books_vertical;
    static final int POWER_ICON_RES_ID = R.drawable.ic_settings_bolt;
    private static final int META = 0xffa89e8e;
    private static final int SECTION = 0xffa79f93;
    private static final int AMBER = 0xffc98a2e;
    private static final int AMBER_SOFT = 0xfffbead2;
    private static final int DIVIDER = 0xfff0e8da;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private LinearLayout bottomBar;
    private EditText seed;
    private EditText authorField;
    private TextView authorHint;
    private IosSwitch hiddenToggle;
    private final BookWritingAuthor author = new BookWritingAuthor();
    private boolean bindingAuthor;
    private boolean hidden;
    private boolean authorLoadFailed;
    private String authorBearer;
    private String seedArticleTitle;
    private String seedArticleBody;
    private TextView submit;
    private TextView status;
    private WechatShareLoadingDialog submitLoading;
    private boolean sending;
    private boolean submitted;
    private Double balance;
    private ReferralManager.InviteLink invite;
    /** Display/local-gating price; the server's 402 need_suanli stays authoritative. */
    private int price = Prices.FALLBACK.book;

    /** Opens with the same horizontal page transition used by detail screens. */
    public static void open(Activity source) {
        source.startActivity(new Intent(source, BookWritingActivity.class));
        source.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    /** Opens the book writer with an article kept separately from the editable supplemental request. */
    public static void openFromArticle(Activity source, String title, String markerFreeBody) {
        Intent intent = new Intent(source, BookWritingActivity.class);
        intent.putExtra("book_seed_article_title", title);
        intent.putExtra("book_seed_article_body", markerFreeBody);
        source.startActivity(intent);
        source.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        authorBearer = new AuthStore(this).bearer();
        price = Prices.current(this).book;
        seedArticleTitle = getIntent().getStringExtra("book_seed_article_title");
        seedArticleBody = getIntent().getStringExtra("book_seed_article_body");
        SystemBarDefaults.applyLightActivity(getWindow(), Theme.BG, true);
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(false);
        root.setBackgroundColor(Theme.BG);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Theme.BG);
        applyImeAvoidance(page);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        page.addView(buildHeader(), new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        dismissKeyboardWhenDragging(scroll);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(4), dp(20), dp(30));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        bottomBar = buildBottomBar();
        page.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        if (state != null) {
            if (state.getBoolean("authorKnown")) author.load(state.getString("loadedAuthor", ""));
            if (state.getBoolean("authorEdited")) author.edit(state.getString("authorDraft", ""));
            hidden = state.getBoolean("hidden");
        }
        renderForm(state == null ? "" : state.getString("bookSeed", ""));
        loadAuthor();
        loadWritingContext();
    }

    private View buildHeader() {
        return new PageTitleBar(this, com.baixingai.voicedrop.ui.I18n.text(this, "写书"), this::finishWithPageTransition);
    }

    private LinearLayout buildBottomBar() {
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackground(topStrokeBackground(Theme.BG, Theme.BORDER_CHROME));
        SystemBarDefaults.applyBottomInsets(bottom, dp(18), dp(12), dp(18), dp(10));
        submit = text(com.baixingai.voicedrop.ui.I18n.format(this, "开始写书 · %s 算力", price), 16, 0xffffffff, Typeface.BOLD);
        submit.setGravity(Gravity.CENTER);
        submit.setOnClickListener(v -> startBook());
        bottom.addView(submit, new LinearLayout.LayoutParams(-1, dp(50)));
        TextView hint = text("提交后就可以关 App · 10–30 分钟写完，出现在「写书」书架", 13, META, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
        hintParams.topMargin = dp(9);
        bottom.addView(hint, hintParams);
        return bottom;
    }

    private void renderForm(String preservedSeed) {
        content.removeAllViews();
        content.setGravity(Gravity.NO_GRAVITY);
        content.addView(priceHero(), matchWrap());
        if (balance != null && balance < price) content.addView(earnSection(), topMargin(dp(18)));
        content.addView(seedSection(preservedSeed), topMargin(dp(18)));
        content.addView(optionsSection(), topMargin(dp(18)));
        status = text("", 13, Theme.RED, Typeface.NORMAL);
        status.setVisibility(View.GONE);
        content.addView(status, topMargin(dp(12)));
        updateSubmitState();
    }

    private View priceHero() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(roundWithStroke(AMBER_SOFT, 8, 0xffebd9b8, 1));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout priceLine = new LinearLayout(this);
        priceLine.setGravity(Gravity.BOTTOM);
        ImageView powerIcon = new ImageView(this);
        powerIcon.setImageResource(POWER_ICON_RES_ID);
        powerIcon.setColorFilter(Theme.AMBER);
        powerIcon.setScaleType(ImageView.ScaleType.CENTER);
        LinearLayout.LayoutParams powerIconParams = new LinearLayout.LayoutParams(dp(24), dp(40));
        powerIconParams.bottomMargin = dp(1);
        priceLine.addView(powerIcon, powerIconParams);
        TextView price = text(String.valueOf(this.price), 34, Theme.INK, Typeface.BOLD);
        LinearLayout.LayoutParams priceParams = new LinearLayout.LayoutParams(-2, -2);
        priceParams.leftMargin = dp(4);
        priceLine.addView(price, priceParams);
        TextView unit = text("算力", 15, Theme.SECONDARY, Typeface.BOLD);
        LinearLayout.LayoutParams unitParams = new LinearLayout.LayoutParams(-2, -2);
        unitParams.leftMargin = dp(4);
        unitParams.bottomMargin = dp(4);
        priceLine.addView(unit, unitParams);
        left.addView(priceLine);
        left.addView(text("写一本书的价钱，提交时一次扣清", 13, META, Typeface.NORMAL));
        card.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.RIGHT);
        if (balance == null) {
            TextView loading = text("加载中…", 13, Theme.FAINT, Typeface.NORMAL);
            loading.setGravity(Gravity.RIGHT);
            right.addView(loading);
        } else {
            TextView value = text(format(balance), 24, balance >= this.price ? Theme.GREEN : Theme.RED, Typeface.BOLD);
            value.setGravity(Gravity.RIGHT);
            right.addView(value);
            TextView label = text("你现在的算力", 13, META, Typeface.NORMAL);
            label.setGravity(Gravity.RIGHT);
            right.addView(label);
        }
        card.addView(right, new LinearLayout.LayoutParams(-2, -2));
        return card;
    }

    private View seedSection(String preservedSeed) {
        LinearLayout section = vertical();
        boolean hasArticle = hasSeedArticle();
        section.addView(sectionLabel(hasArticle ? "补充要求（可选）" : "中心思想"));
        if (hasArticle) {
            LinearLayout card = vertical();
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            card.setBackground(round(AMBER_SOFT, 8));
            card.addView(text(com.baixingai.voicedrop.ui.I18n.format(this, "《%s》已作为种子", articleTitle()), 14, Theme.INK, Typeface.BOLD));
            String preview = seedArticleBody == null ? "" : seedArticleBody.replace('\n', ' ').trim();
            if (preview.length() > 60) preview = preview.substring(0, 60) + "…";
            TextView previewView = text(preview, 12, Theme.SECONDARY, Typeface.NORMAL);
            previewView.setMaxLines(2);
            card.addView(previewView, topMargin(dp(5)));
            section.addView(card, topMargin(dp(8)));
        }
        TextView intro = text(hasArticle
                ? "可以补充这本书往哪儿写：比如“写成给孩子的绘本”“扩成一本科普书”“沿着文中第三点展开”。不填就由写书代理自己定。"
                : "一句话说清这本书要讲明白的那一个问题或主张。想法越聚焦，书越好看；也可以贴一整篇文章当种子。", 13, Theme.SECONDARY, Typeface.NORMAL);
        intro.setLineSpacing(dp(2), 1f);
        section.addView(intro, topMargin(dp(8)));
        seed = new EditText(this);
        seed.setGravity(Gravity.TOP | Gravity.LEFT);
        seed.setTextSize(16);
        seed.setTextColor(Theme.INK);
        seed.setHintTextColor(Theme.FAINT);
        String placeholder = hasArticle ? "比如：写成给孩子的绘本。（可留空）"
                : "比如：为什么一切都在变乱？\n或：钱不脏，是我一直躲着它。";
        SpannableString hint = new SpannableString(placeholder);
        hint.setSpan(new AbsoluteSizeSpan(14, true), 0, hint.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        seed.setHint(com.baixingai.voicedrop.ui.I18n.text(this, hint.toString()));
        seed.setPadding(dp(20), dp(18), dp(20), dp(18));
        seed.setBackground(roundWithStroke(Theme.CARD, 8, Theme.ACCENT, 2));
        seed.setText(preservedSeed);
        seed.setSelection(seed.length());
        seed.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { updateSubmitState(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        LinearLayout.LayoutParams editorParams = new LinearLayout.LayoutParams(-1, dp(150));
        editorParams.topMargin = dp(8);
        section.addView(seed, editorParams);
        return section;
    }

    private View optionsSection() {
        LinearLayout card = vertical();
        card.setBackground(roundWithStroke(Theme.CARD, 8, Theme.BORDER_CHROME, 1));
        LinearLayout authorRow = new LinearLayout(this);
        authorRow.setGravity(Gravity.CENTER_VERTICAL);
        authorRow.setPadding(dp(14), dp(8), dp(14), dp(8));
        authorRow.addView(text("作者", 15, Theme.INK, Typeface.BOLD));
        authorField = new EditText(this);
        authorField.setTextSize(15);
        authorField.setTextColor(Theme.INK);
        authorField.setHintTextColor(Theme.FAINT);
        authorField.setSingleLine(true);
        authorField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        authorField.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        authorField.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        authorField.setText(author.draft());
        authorField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (!bindingAuthor) author.edit(value.toString());
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        authorRow.addView(authorField, new LinearLayout.LayoutParams(0, dp(44), 1));
        card.addView(authorRow);
        authorHint = text("", 12, Theme.SECONDARY, Typeface.NORMAL);
        authorHint.setPadding(dp(14), 0, dp(14), dp(12));
        card.addView(authorHint);
        updateAuthorHint();
        card.addView(divider());
        LinearLayout hiddenRow = new LinearLayout(this);
        hiddenRow.setGravity(Gravity.CENTER_VERTICAL);
        hiddenRow.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout labels = vertical();
        labels.addView(text("隐藏", 15, Theme.INK, Typeface.BOLD));
        labels.addView(text("不上公开列表；已有链接仍可阅读，以后可在书页菜单中修改", 12, Theme.SECONDARY, Typeface.NORMAL), topMargin(dp(4)));
        LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(0, -2, 1);
        labelsParams.rightMargin = dp(12);
        hiddenRow.addView(labels, labelsParams);
        hiddenToggle = new IosSwitch(this);
        hiddenToggle.setContentDescription(com.baixingai.voicedrop.ui.I18n.text(this, "隐藏"));
        hiddenToggle.setChecked(hidden);
        hiddenToggle.setOnCheckedChangeListener((button, checked) -> hidden = checked);
        hiddenRow.addView(hiddenToggle, new LinearLayout.LayoutParams(dp(50), dp(30)));
        hiddenRow.setOnClickListener(v -> { if (!sending) hiddenToggle.setChecked(!hiddenToggle.isChecked()); });
        card.addView(hiddenRow);
        return card;
    }

    private void updateAuthorHint() {
        if (authorField == null) return;
        String placeholder = author.loadedName() != null ? "留空则不署名"
                : authorLoadFailed ? "填写作者或重试" : "正在读取名字…";
        authorField.setHint(com.baixingai.voicedrop.ui.I18n.text(this, placeholder));
        authorHint.setText(com.baixingai.voicedrop.ui.I18n.text(this, authorLoadFailed
                ? "名字读取失败，提交时会重试；改名会同步到设置"
                : "修改作者会同步到设置里的名字"));
    }

    private void loadAuthor() {
        io.execute(() -> {
            String name = null;
            try {
                HttpClient.Response response = new HttpClient().get(Api.filesBase() + "/style", authorBearer);
                if (response.ok()) name = new JSONObject(response.text()).optString("name", "");
            } catch (Exception ignored) {}
            String loaded = name;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || submitted) return;
                if (!authorBearer.equals(new AuthStore(this).bearer())) {
                    authorLoadFailed = true;
                    updateAuthorHint();
                    showStatus("账号已切换，请重新打开写书页面");
                    return;
                }
                authorLoadFailed = loaded == null;
                if (loaded != null) {
                    author.load(loaded);
                    bindingAuthor = true;
                    authorField.setText(author.draft());
                    bindingAuthor = false;
                }
                updateAuthorHint();
            });
        });
    }

    private View divider() {
        View view = new View(this);
        view.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dpF(1));
        params.setMargins(dp(14), 0, dp(14), 0);
        view.setLayoutParams(params);
        return view;
    }

    private View earnSection() {
        LinearLayout section = vertical();
        section.addView(sectionLabel("算力不够？"));
        LinearLayout card = vertical();
        card.setPadding(dp(16), dp(15), dp(16), dp(16));
        card.setBackground(roundWithStroke(Theme.CARD, 8, Theme.BORDER_CHROME, 1));
        double gap = Math.max(0, price - balance);
        card.addView(text(com.baixingai.voicedrop.ui.I18n.format(this, "还差 %s 算力，两条来路：", format(gap)), 14, Theme.INK, Typeface.BOLD));
        int feed = invite == null ? 0 : invite.suanliFeedAuthor;
        int invited = invite == null ? 0 : invite.suanliInviter;
        card.addView(earnRow(R.drawable.ic_settings_bolt, Theme.AMBER, Theme.AMBER_BG,
                feed > 0 ? com.baixingai.voicedrop.ui.I18n.format(this, "请朋友给你的文章「加油」——一次约得 %s 算力", feed) : "请朋友给你的文章「加油」——作者每次都得算力",
                "把文章分享到 VD社区或发给朋友，读的人点「加油」你就进账"), topMargin(dp(14)));
        card.addView(earnRow(R.drawable.ic_settings_community, Theme.ACCENT, Theme.ACCENT_SOFT,
                invited > 0 ? com.baixingai.voicedrop.ui.I18n.format(this, "邀请朋友装 VoiceDrop——装一个约得 %s 算力", invited) : "邀请朋友装 VoiceDrop——每装一个你都得算力",
                "朋友通过你的链接安装，双方都到账"), topMargin(dp(14)));
        if (invite != null && invite.url != null && !invite.url.isEmpty()) {
            TextView share = text("把邀请链接发给朋友", 15, 0xffffffff, Typeface.BOLD);
            share.setGravity(Gravity.CENTER);
            share.setBackground(round(Theme.ACCENT, 8));
            share.setOnClickListener(v -> shareInvite());
            LinearLayout.LayoutParams shareParams = new LinearLayout.LayoutParams(-1, dp(44));
            shareParams.topMargin = dp(16);
            card.addView(share, shareParams);
        }
        section.addView(card, topMargin(dp(8)));
        return section;
    }

    private View earnRow(int iconResId, int iconColor, int tileColor, String titleValue, String copy) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.TOP);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconResId);
        icon.setColorFilter(iconColor);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setPadding(dp(10), dp(10), dp(10), dp(10));
        icon.setBackground(round(tileColor, 8));
        row.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout labels = vertical();
        TextView title = text(titleValue, 14, Theme.INK, Typeface.BOLD);
        title.setLineSpacing(dp(1), 1f);
        labels.addView(title);
        TextView subtitle = text(copy, 12, Theme.SECONDARY, Typeface.NORMAL);
        subtitle.setLineSpacing(dp(2), 1f);
        labels.addView(subtitle, topMargin(dp(3)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.leftMargin = dp(12);
        row.addView(labels, params);
        return row;
    }

    private TextView sectionLabel(String value) {
        TextView label = text(value, 12, SECTION, Typeface.BOLD);
        label.setLetterSpacing(0.16f);
        return label;
    }

    private void loadWritingContext() {
        io.execute(() -> {
            int loadedPrice = Prices.refreshIfNeeded(this, new HttpClient()).book;
            Double loadedBalance = null;
            ReferralManager.InviteLink link = null;
            try { loadedBalance = new UsageStore(new AuthStore(this), new HttpClient()).balance().suanli; } catch (Exception ignored) {}
            if (loadedBalance != null && loadedBalance < loadedPrice) {
                try { link = new ReferralManager(this).inviteLink(); } catch (Exception ignored) {}
            }
            Double finalBalance = loadedBalance;
            ReferralManager.InviteLink finalLink = link;
            runOnUiThread(() -> {
                price = loadedPrice;
                balance = finalBalance;
                invite = finalLink;
                String old = seed == null ? "" : seed.getText().toString();
                renderForm(old);
            });
        });
    }

    private void shareInvite() {
        if (invite == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, invite.url);
        startActivity(Intent.createChooser(intent, com.baixingai.voicedrop.ui.I18n.text(this, "分享邀请链接")));
    }

    private void startBook() {
        String requirement = seed.getText().toString();
        if (!BookWritingSeed.canSubmit(requirement, hasSeedArticle()) || sending || submitted) return;
        String value = hasSeedArticle()
                ? BookWritingSeed.fromArticle(requirement, articleTitle(), seedArticleBody)
                : BookWritingSeed.fromIdea(requirement);
        sending = true;
        showStatus(null);
        updateSubmitState();
        hideKeyboard();
        showSubmitLoading();
        BookWritingAuthor authorSnapshot = author.copy();
        String submissionBearer = authorBearer;
        boolean requestedHidden = hidden;
        io.execute(() -> {
            BookWritingResult result = BookWritingResult.from(0, "");
            String authorError = null;
            try {
                HttpClient http = new HttpClient();
                BookWritingService service = new BookWritingService(new BookWritingService.Gateway() {
                    @Override public void checkIdentity() throws BookWritingService.SessionException {
                        if (!submissionBearer.equals(new AuthStore(BookWritingActivity.this).bearer()))
                            throw new BookWritingService.SessionException();
                    }
                    @Override public String loadAuthor() throws Exception {
                        HttpClient.Response response = http.get(Api.filesBase() + "/style", submissionBearer);
                        if (!response.ok()) throw new IllegalStateException("style HTTP " + response.code);
                        return new JSONObject(response.text()).optString("name", "");
                    }
                    @Override public void saveAuthor(String name) throws Exception {
                        HttpClient.Response response = http.putBytes(Api.filesBase() + "/style", submissionBearer,
                                "application/json", SettingsStore.nameBody(name).toString().getBytes(StandardCharsets.UTF_8));
                        if (!response.ok()) throw new IllegalStateException("save name HTTP " + response.code);
                    }
                    @Override public HttpClient.Response create(JSONObject payload) throws Exception {
                        byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                        return http.postJson(API, submissionBearer, body,
                                new HttpClient.RequestOptions().readTimeoutMs(30_000));
                    }
                });
                result = service.submit(value, authorSnapshot, requestedHidden);
            } catch (BookWritingService.AuthorException | BookWritingService.SessionException e) { authorError = e.getMessage(); }
            catch (Exception ignored) {}
            BookWritingResult finalResult = result;
            String finalAuthorError = authorError;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalAuthorError != null) {
                    hideSubmitLoading();
                    sending = false;
                    showStatus(finalAuthorError);
                    updateSubmitState();
                } else showResult(finalResult);
            });
        });
    }

    private void showResult(BookWritingResult result) {
        hideSubmitLoading();
        sending = false;
        if (result.accepted) {
            submitted = true;
            renderSubmitted();
        } else {
            if (result.balance != null) {
                balance = result.balance;
                String old = seed == null ? "" : seed.getText().toString();
                renderForm(old);
            }
            showStatus(result.message);
        }
        updateSubmitState();
    }

    private void renderSubmitted() {
        content.removeAllViews();
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        bottomBar.setVisibility(View.GONE);
        ImageView check = new ImageView(this);
        check.setImageResource(R.drawable.ic_check_flat);
        check.setColorFilter(0xffffffff);
        check.setPadding(dp(10), dp(10), dp(10), dp(10));
        check.setBackground(round(Theme.GREEN, 24));
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        checkParams.topMargin = dp(24);
        content.addView(check, checkParams);
        TextView submittedTitle = text("开始写了！", 17, Theme.INK, Typeface.BOLD);
        submittedTitle.setGravity(Gravity.CENTER);
        content.addView(submittedTitle, centeredTopMargin(dp(12)));
        TextView message = text("现在可以关掉 App。书通常 10–30 分钟写完，过稿一章、上架一章——写好就出现在「写书」书架上，下拉刷新就能看到。", 14, Theme.SECONDARY, Typeface.NORMAL);
        message.setGravity(Gravity.CENTER);
        message.setLineSpacing(dp(2), 1f);
        content.addView(message, centeredTopMargin(dp(10)));
        TextView done = text("好", 16, 0xffffffff, Typeface.BOLD);
        done.setGravity(Gravity.CENTER);
        done.setBackground(round(Theme.ACCENT, 8));
        done.setOnClickListener(v -> finishWithPageTransition());
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(dp(96), dp(48));
        doneParams.topMargin = dp(14);
        content.addView(done, doneParams);
    }

    private void updateSubmitState() {
        if (submit == null) return;
        boolean enabled = seed != null && BookWritingSeed.canSubmit(seed.getText().toString(), hasSeedArticle())
                && !sending && !submitted && (balance == null || balance >= price);
        submit.setEnabled(enabled);
        if (authorField != null) authorField.setEnabled(!sending && !submitted);
        if (hiddenToggle != null) hiddenToggle.setEnabled(!sending && !submitted);
        if (seed != null) seed.setEnabled(!sending && !submitted);
        double gap = balance == null ? 0 : Math.max(0, price - balance);
        submit.setText(sending ? com.baixingai.voicedrop.ui.I18n.text(this, "提交中…")
                : gap > 0 ? com.baixingai.voicedrop.ui.I18n.format(this, "算力不够 · 还差 %s", format(gap))
                : com.baixingai.voicedrop.ui.I18n.format(this, "开始写书 · %s 算力", price));
        submit.setTextColor(0xffffffff);
        submit.setBackground(round(enabled ? Theme.ACCENT : Theme.FAINT, 8));
        submit.setElevation(enabled ? dp(5) : 0);
    }

    private void showStatus(String message) {
        if (status == null) return;
        status.setText(message == null ? "" : com.baixingai.voicedrop.ui.I18n.text(this, message));
        status.setVisibility(message == null || message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showSubmitLoading() {
        hideSubmitLoading();
        submitLoading = WechatShareLoadingDialog.show(this, com.baixingai.voicedrop.ui.I18n.text(this, "提交中..."));
    }

    private void hideSubmitLoading() {
        if (submitLoading == null) return;
        if (submitLoading.isShowing()) submitLoading.dismiss();
        submitLoading = null;
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused == null) return;
        InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        focused.clearFocus();
    }

    /** Edge-to-edge windows do not honor adjustResize, so consume the IME inset explicitly. */
    private void applyImeAvoidance(LinearLayout page) {
        ViewCompat.setOnApplyWindowInsetsListener(page, (target, windowInsets) -> {
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            target.setPadding(0, 0, 0, ime.bottom);
            return windowInsets;
        });
        page.post(() -> ViewCompat.requestApplyInsets(page));
    }

    /** A real scroll gesture dismisses the IME without consuming the ScrollView's touch stream. */
    private void dismissKeyboardWhenDragging(ScrollView scroll) {
        int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        float[] downY = new float[1];
        boolean[] dismissed = new boolean[1];
        scroll.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downY[0] = event.getY();
                dismissed[0] = false;
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                    && !dismissed[0]
                    && Math.abs(event.getY() - downY[0]) > touchSlop) {
                dismissed[0] = true;
                hideKeyboard();
            }
            return false;
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("bookSeed", seed == null ? "" : seed.getText().toString());
        state.putString("authorDraft", author.draft());
        state.putString("loadedAuthor", author.loadedName());
        state.putBoolean("authorKnown", author.loadedName() != null);
        state.putBoolean("authorEdited", author.edited());
        state.putBoolean("hidden", hidden);
    }

    @Override public void onBackPressed() { finishWithPageTransition(); }
    private void finishWithPageTransition() {
        finish();
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }
    @Override protected void onDestroy() { hideSubmitLoading(); io.shutdownNow(); super.onDestroy(); }

    private String format(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        return rounded == Math.rint(rounded) ? Long.toString(Math.round(rounded)) : Double.toString(rounded);
    }
    private boolean hasSeedArticle() { return seedArticleTitle != null || seedArticleBody != null; }
    private String articleTitle() {
        return seedArticleTitle == null || seedArticleTitle.trim().isEmpty()
                ? com.baixingai.voicedrop.ui.I18n.text(this, "无题") : seedArticleTitle.trim();
    }
    private LinearLayout vertical() { LinearLayout view = new LinearLayout(this); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private TextView text(String value, int size, int color, int style) {
        TextView view = new TextView(this);
        view.setText(com.baixingai.voicedrop.ui.I18n.text(this, value));
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create("sans-serif", style));
        return view;
    }
    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private GradientDrawable roundWithStroke(int color, int radius, int strokeColor, int strokeWidth) {
        GradientDrawable drawable = round(color, radius);
        drawable.setStroke(dp(strokeWidth), strokeColor);
        return drawable;
    }
    private android.graphics.drawable.Drawable topStrokeBackground(int color, int strokeColor) {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint paint = new android.graphics.Paint();
            @Override public void draw(android.graphics.Canvas canvas) {
                paint.setColor(color);
                canvas.drawRect(getBounds(), paint);
                paint.setColor(strokeColor);
                canvas.drawRect(getBounds().left, getBounds().top,
                        getBounds().right, getBounds().top + dpF(1), paint);
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
        };
    }
    private LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(-1, -2); }
    private LinearLayout.LayoutParams topMargin(int margin) { LinearLayout.LayoutParams params = matchWrap(); params.topMargin = margin; return params; }
    private LinearLayout.LayoutParams centeredTopMargin(int margin) { LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.topMargin = margin; return params; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int dpF(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
