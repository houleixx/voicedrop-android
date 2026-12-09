package com.baixingai.voicedrop.data;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.Html;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Renders downloaded chapters with an installed offline voice. The WebView consumes the WAV. */
public final class BookSpeech implements AutoCloseable {
    private static final Pattern ARTICLE = Pattern.compile("(?is)<article\\b[^>]*>(.*?)</article>");
    private static final Pattern TITLE = Pattern.compile("(?is)<h1\\b[^>]*>(.*?)</h1>");
    private static final Pattern BLOCK = Pattern.compile("(?is)<(h2|h3|p|li|blockquote)\\b[^>]*>(.*?)</\\1>");
    private final File cache;
    private final TextToSpeech engine;
    private final CountDownLatch initialized = new CountDownLatch(1);
    private volatile boolean ready;
    private volatile boolean closed;
    private volatile Utterance pending;

    public BookSpeech(Context context) {
        cache = new File(context.getCacheDir(), "book-speech");
        engine = new TextToSpeech(context.getApplicationContext(), status -> {
            ready = status == TextToSpeech.SUCCESS;
            initialized.countDown();
        });
    }

    public synchronized File render(File chapter) {
        if (closed || !chapter.isFile()) return null;
        File piece = null;
        File output = null;
        try {
            String text = speechText(readHtml(chapter));
            if (text.isEmpty() || !initialized.await(10, TimeUnit.SECONDS) || !ready || closed) return null;
            Voice voice = offlineVoice(text);
            if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS) return null;
            if (!cache.isDirectory() && !cache.mkdirs() && !cache.isDirectory()) return null;
            File target = new File(cache, key(voice.getName() + "\n" + text) + ".wav");
            if (target.isFile()) return target;
            piece = File.createTempFile("chapter-", ".wav", cache);
            output = File.createTempFile("speech-", ".wav", cache);
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { completed(id, true); }
                @Override public void onError(String id) { completed(id, false); }
                @Override public void onStop(String id, boolean interrupted) { completed(id, false); }
            });
            try (WaveWriter writer = new WaveWriter(output)) {
                for (String chunk : chunks(text, TextToSpeech.getMaxSpeechInputLength())) {
                    if (closed || !synthesize(chunk, piece)) return null;
                    writer.append(piece);
                }
                writer.finish();
            }
            return !closed && (output.renameTo(target) || target.isFile()) ? target : null;
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            pending = null;
            if (piece != null) piece.delete();
            if (output != null) output.delete();
        }
    }

    private boolean synthesize(String text, File file) throws InterruptedException {
        Utterance work = new Utterance();
        pending = work;
        if (engine.synthesizeToFile(text, new Bundle(), file, work.id) != TextToSpeech.SUCCESS) return false;
        if (!work.finished.await(45, TimeUnit.SECONDS)) {
            engine.stop();
            return false;
        }
        return work.ok;
    }

    private void completed(String id, boolean ok) {
        Utterance work = pending;
        if (work != null && work.id.equals(id)) {
            work.ok = ok;
            work.finished.countDown();
        }
    }

    private Voice offlineVoice(String text) {
        Locale locale = language(text);
        Voice preferred = engine.getDefaultVoice();
        if (matches(preferred, locale)) return preferred;
        Set<Voice> voices = engine.getVoices();
        if (voices == null) return null;
        Voice candidate = null;
        for (Voice voice : voices) {
            if (!matches(voice, locale)) continue;
            if (locale.equals(voice.getLocale())) return voice;
            if (candidate == null || voice.getQuality() > candidate.getQuality()) candidate = voice;
        }
        return candidate;
    }

    private static boolean matches(Voice voice, Locale locale) {
        if (voice == null || voice.isNetworkConnectionRequired()
                || !locale.getLanguage().equals(voice.getLocale().getLanguage())) return false;
        Set<String> features = voice.getFeatures();
        return features == null || !features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
    }

    static Locale language(String text) {
        int han = 0;
        int latin = 0;
        for (int i = 0; i < Math.min(text.length(), 2000);) {
            int codePoint = text.codePointAt(i);
            Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
            if (block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA) return Locale.JAPAN;
            if (block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) han++;
            if (Character.isLetter(codePoint) && codePoint <= 127) latin++;
            i += Character.charCount(codePoint);
        }
        return han > 0 && han * 3 >= latin ? Locale.SIMPLIFIED_CHINESE : Locale.US;
    }

    @SuppressWarnings("deprecation")
    private static String speechText(String html) {
        String clean = html.replaceAll("(?is)<script\\b[^>]*>.*?</script>|<style\\b[^>]*>.*?</style>|<!--.*?-->", "");
        StringBuilder text = new StringBuilder();
        Matcher title = TITLE.matcher(clean);
        if (title.find()) text.append(Html.fromHtml(title.group(1)).toString().trim()).append(".\n");
        Matcher article = ARTICLE.matcher(clean);
        String body = article.find() ? article.group(1) : clean;
        body = body.replaceAll("(?is)<div\\s+class=[\"']plain[\"']\\s*>(.*?)</div>", "<p>$1</p>");
        Matcher blocks = BLOCK.matcher(body);
        while (blocks.find()) {
            String paragraph = Html.fromHtml(blocks.group(2)).toString().trim();
            if (!paragraph.isEmpty()) text.append(paragraph).append('\n');
        }
        return text.toString().trim();
    }

    static List<String> chunks(String text, int limit) {
        List<String> result = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + limit, text.length());
            if (end < text.length()) {
                int paragraph = text.lastIndexOf('\n', end - 1);
                if (paragraph >= start + limit / 2) end = paragraph + 1;
                if (end - start > 1 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            }
            result.add(text.substring(start, end));
            start = end;
        }
        return result;
    }

    private static String readHtml(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return output.toString("UTF-8");
        }
    }

    private static String key(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : digest) {
                hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
                hex.append(Character.forDigit(value & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Override public void close() {
        closed = true;
        initialized.countDown();
        Utterance work = pending;
        if (work != null) work.finished.countDown();
        engine.stop();
        engine.shutdown();
    }

    private static final class Utterance {
        final String id = UUID.randomUUID().toString();
        final CountDownLatch finished = new CountDownLatch(1);
        volatile boolean ok;
    }

    static final class WaveWriter implements AutoCloseable {
        private final RandomAccessFile output;
        private byte[] format;
        private long riffSizeOffset;
        private long dataSizeOffset;
        private long bytes;

        WaveWriter(File file) throws IOException { output = new RandomAccessFile(file, "rw"); }

        void append(File file) throws IOException {
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                if (input.readInt() != 0x52494646) throw new IOException("Expected RIFF");
                input.skipBytes(4);
                if (input.readInt() != 0x57415645) throw new IOException("Expected WAVE");
                byte[] sourceFormat = null;
                while (input.length() - input.getFilePointer() >= 8) {
                    int type = input.readInt();
                    long length = Integer.reverseBytes(input.readInt()) & 0xffffffffL;
                    long start = input.getFilePointer();
                    if (length > input.length() - start) throw new IOException("Truncated WAV");
                    if (type == 0x666d7420 && length >= 16 && length <= 256) {
                        sourceFormat = new byte[(int) length];
                        input.readFully(sourceFormat);
                    } else if (type == 0x64617461 && sourceFormat != null && length > 0) {
                        writeFormat(sourceFormat);
                        byte[] buffer = new byte[8192];
                        for (long remaining = length; remaining > 0;) {
                            int count = (int) Math.min(buffer.length, remaining);
                            input.readFully(buffer, 0, count);
                            output.write(buffer, 0, count);
                            remaining -= count;
                        }
                        bytes += length;
                        return;
                    }
                    input.seek(start + length + (length & 1));
                }
                throw new IOException("Missing WAV audio");
            }
        }

        private void writeFormat(byte[] sourceFormat) throws IOException {
            if (format != null) {
                if (!Arrays.equals(format, sourceFormat)) throw new IOException("WAV format changed");
                return;
            }
            format = sourceFormat;
            output.writeBytes("RIFF");
            riffSizeOffset = output.getFilePointer();
            output.writeInt(0);
            output.writeBytes("WAVEfmt ");
            output.writeInt(Integer.reverseBytes(format.length));
            output.write(format);
            if ((format.length & 1) != 0) output.write(0);
            output.writeBytes("data");
            dataSizeOffset = output.getFilePointer();
            output.writeInt(0);
        }

        void finish() throws IOException {
            if (bytes == 0 || bytes > Integer.MAX_VALUE) throw new IOException("Invalid speech size");
            if ((bytes & 1) != 0) output.write(0);
            long size = output.getFilePointer();
            output.seek(dataSizeOffset);
            output.writeInt(Integer.reverseBytes((int) bytes));
            output.seek(riffSizeOffset);
            output.writeInt(Integer.reverseBytes((int) (size - 8)));
        }

        @Override public void close() throws IOException { output.close(); }
    }
}
