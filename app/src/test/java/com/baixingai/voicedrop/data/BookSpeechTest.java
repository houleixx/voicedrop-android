package com.baixingai.voicedrop.data;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BookSpeechTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    @Test public void chunksKeepAllTextAndNeverSplitAnEmoji() {
        String text = "开头\n甲乙📰后文。\n结尾";
        List<String> chunks = BookSpeech.chunks(text, 6);
        assertEquals(text, String.join("", chunks));
        for (String chunk : chunks) {
            assertTrue(chunk.length() <= 6);
            assertFalse(Character.isHighSurrogate(chunk.charAt(chunk.length() - 1)));
        }
    }

    @Test public void selectsAnOfflineVoiceLanguageForTypicalChapters() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, BookSpeech.language("测试 CJK 章节"));
        assertEquals(Locale.JAPAN, BookSpeech.language("日本語の文章"));
        assertEquals(Locale.US, BookSpeech.language("English chapter"));
    }

    @Test public void joinsSynthesizedWavFilesIntoOneSeekableStream() throws Exception {
        File first = files.newFile();
        File second = files.newFile();
        File combined = files.newFile();
        Files.write(first.toPath(), wave(new byte[]{1, 2}));
        Files.write(second.toPath(), wave(new byte[]{3, 4, 5, 6}));
        try (BookSpeech.WaveWriter writer = new BookSpeech.WaveWriter(combined)) {
            writer.append(first);
            writer.append(second);
            writer.finish();
        }
        byte[] result = Files.readAllBytes(combined.toPath());
        assertArrayEquals(wave(new byte[]{1, 2, 3, 4, 5, 6}), result);
        assertArrayEquals(new byte[]{3, 4}, Arrays.copyOfRange(result, 46, 48));
    }

    private static byte[] wave(byte[] pcm) {
        return ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{'R','I','F','F'}).putInt(36 + pcm.length)
                .put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(24_000).putInt(48_000)
                .putShort((short) 2).putShort((short) 16)
                .put(new byte[]{'d','a','t','a'}).putInt(pcm.length).put(pcm).array();
    }
}
