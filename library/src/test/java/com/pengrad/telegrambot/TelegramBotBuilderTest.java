package com.pengrad.telegrambot;

import com.google.gson.*;
import com.pengrad.telegrambot.model.*;
import com.pengrad.telegrambot.request.*;
import com.pengrad.telegrambot.utility.BotUtils;

import org.junit.*;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.*;

import okhttp3.*;
import okio.Buffer;
import okio.BufferedSource;
import org.jetbrains.annotations.NotNull;

import static org.junit.Assert.*;

/**
 * Stas Parshin
 * 26 January 2020
 */
public class TelegramBotBuilderTest {

    Consumer<Interceptor.Chain> interceptorBlock = null;

    final String token = "Token";
    final TelegramBot.Builder builder = new TelegramBot.Builder(token)
            .okHttpClient(new OkHttpClient.Builder()
                    .addInterceptor(chain -> {
                        if (interceptorBlock != null) interceptorBlock.accept(chain);
                        return chain.proceed(chain.request());
                    })
                    .build()
            );

    @Test
    public void apiUrl() throws InterruptedException {
        String apiUrl = "http://google.com/bot";
        TelegramBot bot = builder.apiUrl(apiUrl).build();

        CountDownLatch latch = new CountDownLatch(1);
        interceptorBlock = (chain) -> {
            assertEquals(chain.request().url().toString(), apiUrl + token + "/getMe");
            latch.countDown();
        };
        try {
            bot.execute(new GetMe());
        } catch (Exception ignored) {}

        assertTrue(latch.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void fileApiUrl() {
        String fileApiUrl = "fileApiUrl";
        File file = new Gson().fromJson("{file_path:\"path\"}", File.class);

        TelegramBot bot = builder.fileApiUrl(fileApiUrl).build();
        String path = bot.getFullFilePath(file);

        assertEquals(path, fileApiUrl + token + "/path");
    }

    @Test
    public void getFileContentAndStreamUseConfiguredOkHttpClient() throws IOException {
        byte[] payload = "hello-telegram-file".getBytes(StandardCharsets.UTF_8);
        File file = new Gson().fromJson("{file_path:\"docs/test.bin\"}", File.class);
        String expectedUrl = "https://api.telegram.org/file/bot" + token + "/docs/test.bin";
        MediaType octetStream = MediaType.parse("application/octet-stream");

        OkHttpClient client = new OkHttpClient.Builder()
                .addInterceptor(chain -> {
                    assertEquals(expectedUrl, chain.request().url().toString());
                    return new Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(ResponseBody.create(payload, octetStream))
                            .build();
                })
                .build();

        TelegramBot bot = new TelegramBot.Builder(token)
                .okHttpClient(client)
                .build();

        assertArrayEquals(payload, bot.getFileContent(file));

        try (InputStream is = bot.getFileStream(file)) {
            assertArrayEquals(payload, BotUtils.getBytesFromInputStream(is));
        }
    }

    @Test(expected = IOException.class)
    public void getFileContentThrowsOnHttpError() throws IOException {
        TelegramBot bot = botReturning(new byte[0], 0, 500, "Internal Server Error");
        bot.getFileContent(file());
    }

    @Test
    public void getFileContentClosesResponseOnHttpError() {
        TrackingResponseBody body = new TrackingResponseBody(new byte[0], 0);
        TelegramBot bot = botReturning(body, 500, "Internal Server Error");

        try {
            bot.getFileContent(file());
            fail("Expected IOException");
        } catch (IOException expected) {
            // expected
        }

        assertTrue(body.closed);
    }

    @Test
    public void getFileStreamClosesResponseOnHttpError() throws IOException {
        TrackingResponseBody body = new TrackingResponseBody(new byte[0], 0);
        TelegramBot bot = botReturning(body, 404, "Not Found");

        try {
            bot.getFileStream(file());
            fail("Expected FileNotFoundException");
        } catch (FileNotFoundException expected) {
            // expected
        }

        assertTrue(body.closed);
    }

    @Test(expected = FileNotFoundException.class)
    public void getFileContentThrowsFileNotFoundOn404() throws IOException {
        TelegramBot bot = botReturning(new byte[0], 0, 404, "Not Found");
        bot.getFileContent(file());
    }

    @Test
    public void getFileContentReadsResponseWithoutContentLength() throws IOException {
        byte[] payload = "chunked-payload".getBytes(StandardCharsets.UTF_8);
        TrackingResponseBody body = new TrackingResponseBody(payload, -1);
        TelegramBot bot = botReturning(body, 200, "OK");

        assertArrayEquals(payload, bot.getFileContent(file()));
        assertTrue(body.closed);
    }

    @Test
    public void getFileContentReadsBodyWhenContentLengthIsZero() throws IOException {
        byte[] payload = "zero-length-header".getBytes(StandardCharsets.UTF_8);
        TrackingResponseBody body = new TrackingResponseBody(payload, 0);
        TelegramBot bot = botReturning(body, 200, "OK");

        assertArrayEquals(payload, bot.getFileContent(file()));
        assertTrue(body.closed);
    }

    @Test
    public void getFileStreamCloseClosesResponse() throws IOException {
        byte[] payload = "stream-close".getBytes(StandardCharsets.UTF_8);
        TrackingResponseBody body = new TrackingResponseBody(payload, payload.length);
        TelegramBot bot = botReturning(body, 200, "OK");

        try (InputStream is = bot.getFileStream(file())) {
            assertEquals(payload[0], (byte) is.read());
        }

        assertTrue(body.closed);
    }

    @Test
    public void getFileContentWritesToOutputStreamAndPath() throws IOException {
        byte[] payload = "stream-to-output".getBytes(StandardCharsets.UTF_8);
        TelegramBot bot = botReturning(payload, payload.length, 200, "OK");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertEquals(payload.length, bot.getFileContent(file(), out));
        assertArrayEquals(payload, out.toByteArray());

        Path path = Files.createTempFile("pengrad-file", ".bin");
        try {
            Files.write(path, "stale-content".getBytes(StandardCharsets.UTF_8));
            assertEquals(payload.length, bot.getFileContent(file(), path));
            assertArrayEquals(payload, Files.readAllBytes(path));
        } finally {
            Files.deleteIfExists(path);
        }
    }

    private File file() {
        return new Gson().fromJson("{file_path:\"docs/test.bin\"}", File.class);
    }

    private TelegramBot botReturning(byte[] payload, long contentLength, int code, String message) {
        return new TelegramBot.Builder(token)
                .okHttpClient(new OkHttpClient.Builder()
                        .addInterceptor(chain -> new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(code)
                                .message(message)
                                .body(new TrackingResponseBody(payload, contentLength))
                                .build())
                        .build())
                .build();
    }

    private TelegramBot botReturning(ResponseBody body, int code, String message) {
        return new TelegramBot.Builder(token)
                .okHttpClient(new OkHttpClient.Builder()
                        .addInterceptor(chain -> new Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(code)
                                .message(message)
                                .body(body)
                                .build())
                        .build())
                .build();
    }

    private static final class TrackingResponseBody extends ResponseBody {
        private final Buffer buffer;
        private final long contentLength;
        private boolean closed;

        private TrackingResponseBody(byte[] payload, long contentLength) {
            this.buffer = new Buffer().write(payload);
            this.contentLength = contentLength;
        }

        @Override
        public MediaType contentType() {
            return null;
        }

        @Override
        public long contentLength() {
            return contentLength;
        }

        @NotNull
        @Override
        public BufferedSource source() {
            return buffer;
        }

        @Override
        public void close() {
            closed = true;
            super.close();
        }
    }

    @Test
    public void updateListenerSleep() throws InterruptedException {
        int sleepTime = 500;
        TelegramBot bot = builder.updateListenerSleep(sleepTime).build();
        CountDownLatch latch = new CountDownLatch(1);
        bot.setUpdatesListener(updates -> 0, new ExceptionHandler() {
            Long firstErrorTime;

            @Override
            public void onException(TelegramException e) {
                if (firstErrorTime == null) {
                    firstErrorTime = System.currentTimeMillis();
                } else {
                    long diff = System.currentTimeMillis() - firstErrorTime;
                    assertTrue(diff >= sleepTime);
                    latch.countDown();
                }
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
    }

}