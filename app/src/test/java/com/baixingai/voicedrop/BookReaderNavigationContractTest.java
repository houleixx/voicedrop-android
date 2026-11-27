package com.baixingai.voicedrop;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import static org.junit.Assert.assertTrue;

/** Keeps every book entry on the app's standard page transition pair. */
public final class BookReaderNavigationContractTest {
    @Test public void bookReaderUsesStandardOpenAndBackTransitions() throws Exception {
        String reader = read("BookReaderActivity.java");
        String shelf = read("ui/BooksShelfPanel.java");
        String titleBar = read("ui/PageTitleBar.java");
        assertTrue(reader.contains("source.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left)"));
        assertTrue(reader.contains("overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)"));
        assertTrue(reader.contains("this::finishWithPageTransition"));
        assertTrue(shelf.contains("BookReaderActivity.open((Activity) getContext(), book)"));
        assertTrue(reader.contains("AliIconFont.MORE, Theme.SECONDARY, I18n.text(this, \"更多\")"));
        assertTrue(reader.contains("moreParams.rightMargin = -dp(5)"));
        assertTrue(reader.contains("moreAction.setOnClickListener(this::showBookMenu)"));
        assertTrue(reader.contains("if (isMine)"));
        assertTrue(reader.contains("bookMenuRow(\"修改这本书\", RemixIconGlyph.EDIT"));
        assertTrue(reader.contains("isHidden ? \"取消隐藏\" : \"隐藏本书\""));
        assertTrue(reader.contains("/books/\" + slug + \"/hidden"));
        assertTrue(reader.contains("(\"{\\\"hidden\\\":\" + hidden + \"}\")"));
        assertTrue(reader.contains("new BookShelfCache(this, auth.libraryCacheIdentity()).clear()"));
        assertTrue(reader.contains("bookMenuRow(\"分享\", RemixIconGlyph.SHARE_FORWARD"));
        assertTrue(!reader.contains("bookMenuRow(\"下载 PDF\", RemixIconGlyph.DOWNLOAD"));
        assertTrue(reader.contains("web.setDownloadListener"));
        assertTrue(reader.contains("shouldOverrideUrlLoading(WebView view, WebResourceRequest request)"));
        assertTrue(reader.contains("destination.startsWith(\"https://jianshuo.dev/agent/books/pdf/\")"));
        assertTrue(reader.contains("https://jianshuo.dev/agent/books/pdf/"));
        assertTrue(reader.contains("connection.setReadTimeout(180_000)"));
        assertTrue(reader.contains("MediaStore.Downloads.EXTERNAL_CONTENT_URI"));
        assertTrue(reader.contains("Environment.DIRECTORY_DOWNLOADS + \"/VoiceDrop\""));
        assertTrue(reader.contains("Manifest.permission.WRITE_EXTERNAL_STORAGE"));
        assertTrue(reader.contains("PDF 已保存到下载/VoiceDrop"));
        assertTrue(!reader.contains("new Intent(Intent.ACTION_VIEW)"));
        String bookMenu = reader.substring(reader.indexOf("private void showBookMenu(View anchor)"),
                reader.indexOf("private void showBookShareSheet()"));
        assertTrue(bookMenu.contains("menu.addView(hideRow);\n            addMenuDivider(menu);"));
        assertTrue(bookMenu.contains("menu.addView(reviseRow);\n            addMenuDivider(menu);"));
        assertTrue(!bookMenu.contains("微信好友"));
        assertTrue(!bookMenu.contains("朋友圈"));
        assertTrue(reader.contains("BookReviseBottomSheet.show"));
        assertTrue(reader.contains("web.reload()"));
        assertTrue(reader.contains("ShareBottomSheet.drawable(I18n.text(this, \"微信好友\")"));
        assertTrue(reader.contains("ShareBottomSheet.remix(I18n.text(this, \"朋友圈\")"));
        assertTrue(reader.contains("ShareBottomSheet.drawable(I18n.text(this, \"复制链接\")"));
        assertTrue(reader.contains("ShareBottomSheet.drawable(I18n.text(this, \"其它分享\")"));
        assertTrue(reader.contains("this::copyBookLink"));
        assertTrue(reader.contains("ClipData.newPlainText(I18n.text(this, \"VoiceDrop 书籍链接\"), target.url)"));
        assertTrue(reader.contains("shareBookWithSystem()"));
        assertTrue(reader.contains("new Intent(Intent.ACTION_SEND)"));
        assertTrue(reader.contains("Intent.createChooser(send, I18n.text(this, \"分享这本书\"))"));
        assertTrue(reader.contains("intent.putExtra(\"displayTitle\", book.main)"));
        assertTrue(reader.contains("intent.putExtra(\"shareTitle\", book.title)"));
        assertTrue(reader.contains("new PageTitleBar(this, getIntent().getStringExtra(\"displayTitle\")"));
        assertTrue(reader.contains("BookShareTarget.resolve(root, currentPageUrl, currentPageTitle"));
        assertTrue(!reader.contains("intent.putExtra(\"title\", book.main)"));
        assertTrue(reader.contains("new PopupWindow(menu, popupWidth, -2, true)"));
        assertTrue(reader.contains("popup.showAsDropDown(anchor"));
        assertTrue(reader.contains("dividerParams.setMargins(dp(16), 0, dp(16), 0)"));
        assertTrue(reader.contains("WechatMiniProgramShare.send("));
        assertTrue(reader.contains("WechatMiniProgramShare.bookReaderPath("));
        assertTrue(reader.contains("target.chapter ? target.url : null"));
        assertTrue(reader.contains("intent.putExtra(\"coverAt\", book.coverAt)"));
        assertTrue(reader.contains("WechatMiniProgramShare.sendTimeline("));
        assertTrue(!reader.contains("WechatMiniProgramShare.sendFriend(this, target.title"));
        assertTrue(reader.contains("loadBookCover(getIntent().getStringExtra(\"coverUrl\"))"));
        assertTrue(reader.contains("doUpdateVisitedHistory(WebView view"));
        assertTrue(reader.contains("shareIo.shutdownNow()"));
        assertTrue(titleBar.contains("public FrameLayout addIconAction("));
        assertTrue(titleBar.contains("new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)"));
        assertTrue(titleBar.contains("touch.addView(button, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER))"));
        assertTrue(reader.contains("new LoadingStateView(this, I18n.text(this, \"正在加载书籍…\"))"));
        assertTrue(reader.contains("page.setBackgroundColor(Theme.BG)"));
        assertTrue(reader.contains("web.setBackgroundColor(Theme.BG)"));
        assertTrue(reader.contains("loadingState.setBackgroundColor(Theme.BG)"));
        assertTrue(!reader.contains("0xfffffaf0"));
        assertTrue(reader.contains("onPageStarted(WebView view"));
        assertTrue(reader.contains("onPageFinished(WebView view"));
        assertTrue(reader.contains("html,body{background:#FAF6EF!important}"));
        assertTrue(reader.contains("view.evaluateJavascript(MATCH_NATIVE_BACKGROUND_SCRIPT, ignored ->"));
        assertTrue(reader.contains("view.postVisualStateCallback(generation"));
        assertTrue(reader.contains("readerLoad.reveal(requestId)"));
        assertTrue(reader.contains("web.setVisibility(View.INVISIBLE)"));
        assertTrue(reader.contains("request.isForMainFrame()"));
        assertTrue(reader.contains("new FrameLayout.LayoutParams(-1, dp(180), Gravity.TOP)"));
        assertTrue(reader.contains("loadingParams.topMargin = dp(20)"));
        assertTrue(titleBar.contains("heading.setEllipsize(TextUtils.TruncateAt.END)"));
        assertTrue(titleBar.contains("headingParams.leftMargin = dp(64)"));
        assertTrue(titleBar.contains("headingParams.rightMargin = dp(64)"));
    }

    @Test public void bookDownloadProgressReservesHeaderSpaceAndUsesThemeColors() throws Exception {
        String reader = read("BookReaderActivity.java");
        int titleBar = reader.indexOf("page.addView(titleBar,");
        int progressBar = reader.indexOf("page.addView(downloadProgress, downloadParams)");
        int content = reader.indexOf("page.addView(content,");
        assertTrue(titleBar >= 0 && titleBar < progressBar && progressBar < content);
        assertTrue(reader.contains("progress < 0 ? View.INVISIBLE : View.VISIBLE"));
        assertTrue(reader.contains("available ? RemixIconGlyph.REFRESH : RemixIconGlyph.DOWNLOAD"));
        assertTrue(reader.contains("readingOffline ? RemixIconGlyph.LINK : RemixIconGlyph.BOOK_OPEN"));
        assertTrue(reader.contains("downloadProgress.setProgressTintList(ColorStateList.valueOf(Theme.ACCENT))"));
        assertTrue(reader.contains("downloadProgress.setProgressBackgroundTintList(ColorStateList.valueOf(Theme.ACCENT_SOFT))"));
    }

    private static String read(String name) throws Exception {
        Path path = Paths.get("src/main/java/com/baixingai/voicedrop", name);
        if (!Files.exists(path)) path = Paths.get("app", path.toString());
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
