package com.pengrad.telegrambot;

import com.google.gson.Gson;
import com.pengrad.telegrambot.impl.FileApi;
import com.pengrad.telegrambot.impl.TelegramBotClient;
import com.pengrad.telegrambot.impl.SleepUpdatesHandler;
import com.pengrad.telegrambot.impl.UpdatesHandler;
import com.pengrad.telegrambot.model.File;
import com.pengrad.telegrambot.request.BaseRequest;
import com.pengrad.telegrambot.request.GetUpdates;
import com.pengrad.telegrambot.response.BaseResponse;
import com.pengrad.telegrambot.utility.BotUtils;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.logging.HttpLoggingInterceptor;
import org.jetbrains.annotations.NotNull;

import java.io.FileNotFoundException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

import static com.pengrad.telegrambot.RequestPreprocessorKt.getEmptyRequestPreprocessor;

/**
 * Stas Parshin
 * 16 October 2015
 */
public class TelegramBot implements TelegramAware {

    private final String token;
    private final TelegramBotClient api;
    private final OkHttpClient httpClient;
    private final FileApi fileApi;
    private final UpdatesHandler updatesHandler;
    private final RequestPreprocessor requestPreprocessor;

    public TelegramBot(String botToken) {
        this(new Builder(botToken));
    }

    TelegramBot(Builder builder) {
        this.token = builder.botToken;
        this.api = builder.api;
        this.httpClient = builder.httpClient;
        this.fileApi = builder.fileApi;
        this.updatesHandler = builder.updatesHandler;
        this.requestPreprocessor = builder.requestPreprocessor;
    }

    @NotNull
    public <T extends BaseRequest<T, R>, R extends BaseResponse> R execute(@NotNull BaseRequest<T, R> request) {
        requestPreprocessor.process(request);
        return api.send(request);
    }

    public <T extends BaseRequest<T, R>, R extends BaseResponse> Cancellable execute(T request, Callback<T, R> callback) {
        requestPreprocessor.process(request);
        return api.send(request, callback);
    }

    public String getToken() {
        return token;
    }

    public String getFullFilePath(File file) {
        return fileApi.getFullFilePath(file.filePath());
    }

    /**
     * Downloads the file and returns its content as a byte array.
     * <p>This method keeps the whole file in memory. Prefer {@link #getFileStream(File)} or
     * {@link #getFileContent(File, OutputStream)} for large files.
     * <p>The download uses the {@link OkHttpClient} configured on this bot, so proxy, TLS,
     * timeouts and interceptors apply.
     *
     * @param file the Telegram file to download
     * @return the file content
     * @throws FileNotFoundException if the file is not found on the file server (HTTP 404)
     * @throws IOException if the download fails, the HTTP response is unsuccessful, the content
     *                     is too large for a byte array, or the body cannot be read
     */
    public byte[] getFileContent(File file) throws IOException {
        try (Response response = executeFileDownload(file)) {
            ResponseBody body = response.body();

            try (InputStream is = body.byteStream()) {
                return BotUtils.getBytesFromInputStream(is, body.contentLength());
            }
        }
    }

    /**
     * Downloads the file and writes its content to the given stream.
     * <p>The supplied {@link OutputStream} is not closed by this method. If the download fails,
     * the stream may already contain a partially written file.
     * <p>The download uses the {@link OkHttpClient} configured on this bot, so proxy, TLS,
     * timeouts and interceptors apply.
     *
     * @param file the Telegram file to download
     * @param out the stream to write to; not closed by this method
     * @return the number of bytes copied
     * @throws FileNotFoundException if the file is not found on the file server (HTTP 404)
     * @throws IOException if the download fails, the HTTP response is unsuccessful, the body
     *                     cannot be read, or writing to {@code out} fails
     */
    public long getFileContent(File file, OutputStream out) throws IOException {
        try (Response response = executeFileDownload(file)) {
            ResponseBody body = response.body();

            try (InputStream is = body.byteStream()) {
                return copy(is, out);
            }
        }
    }

    /**
     * Downloads the file to the given path, replacing an existing file.
     * <p>The target file is created (or truncated) before the download starts, so on failure it
     * may be left empty or partially written. Parent directories are not created.
     * <p>The download uses the {@link OkHttpClient} configured on this bot, so proxy, TLS,
     * timeouts and interceptors apply.
     *
     * @param file the Telegram file to download
     * @param path the target path; replaced if it already exists
     * @return the number of bytes written
     * @throws FileNotFoundException if the file is not found on the file server (HTTP 404)
     * @throws IOException if the target cannot be created or written, the download fails, the
     *                     HTTP response is unsuccessful, or the body cannot be read
     */
    public long getFileContent(File file, Path path) throws IOException {
        try (OutputStream out = Files.newOutputStream(path,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            return getFileContent(file, out);
        }
    }

    /**
     * Opens a streaming connection to download the file.
     * <p>The caller is responsible for closing the returned {@link InputStream}. Wrap it in a
     * {@link java.io.BufferedInputStream} if you read it in small chunks.
     * <p>The download uses the {@link OkHttpClient} configured on this bot, so proxy, TLS,
     * timeouts and interceptors apply.
     *
     * @param file the Telegram file to download
     * @return a stream over the response body; the caller must close it
     * @throws FileNotFoundException if the file is not found on the file server (HTTP 404)
     * @throws IOException if the request fails or the HTTP response is unsuccessful. Errors while
     *                     reading from the returned stream are thrown by the stream itself.
     */
    public InputStream getFileStream(File file) throws IOException {
        Response response = executeFileDownload(file);
        try {
            InputStream delegate = response.body().byteStream();

            return new FilterInputStream(delegate) {
                @Override
                public void close() throws IOException {
                    try {
                        super.close();
                    } finally {
                        response.close();
                    }
                }
            };
        } catch (RuntimeException | Error e) {
            response.close();
            throw e;
        }
    }

    private Response executeFileDownload(File file) throws IOException {
        String fileUrl = getFullFilePath(file);
        Request request = new Request.Builder()
                .url(fileUrl)
                .get()
                .build();

        Response response = httpClient.newCall(request).execute();
        if (!response.isSuccessful()) {
            int code = response.code();
            String message = response.message();
            response.close();
            if (code == 404) {
                throw new FileNotFoundException("File not found: " + file.filePath());
            }
            throw new IOException("Unexpected HTTP response: " + code + " " + message);
        }

        return response;
    }

    private static long copy(InputStream is, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        for (int len = is.read(buffer); len != -1; len = is.read(buffer)) {
            out.write(buffer, 0, len);
            total += len;
        }
        return total;
    }

    public void setUpdatesListener(UpdatesListener listener) {
        setUpdatesListener(listener, new GetUpdates());
    }

    public void setUpdatesListener(UpdatesListener listener, GetUpdates request) {
        setUpdatesListener(listener, null, request);
    }

    public void setUpdatesListener(UpdatesListener listener, ExceptionHandler exceptionHandler) {
        setUpdatesListener(listener, exceptionHandler, new GetUpdates());
    }

    public void setUpdatesListener(UpdatesListener listener, ExceptionHandler exceptionHandler, GetUpdates request) {
        updatesHandler.stop();
        updatesHandler.start(this, listener, exceptionHandler, request);
    }

    public void removeGetUpdatesListener() {
        updatesHandler.stop();
    }

    public void shutdown() {
        api.shutdown();
    }

    public static final class Builder {

        static final String API_URL = "https://api.telegram.org/bot";

        private final String botToken;
        private FileApi fileApi;
        private TelegramBotClient api;
        private UpdatesHandler updatesHandler;
        private RequestPreprocessor requestPreprocessor;

        private OkHttpClient okHttpClient;
        private OkHttpClient httpClient;
        private String apiUrl;
        private String fileApiUrl;
        private boolean useTestServer = false;

        public Builder(String botToken) {
            this.botToken = botToken;
            httpClient = client(null);
            api = new TelegramBotClient(httpClient, gson(), apiUrl(API_URL, botToken, useTestServer));
            fileApi = new FileApi(botToken);
            updatesHandler = new SleepUpdatesHandler(100);
            requestPreprocessor = getEmptyRequestPreprocessor();
        }

        public Builder debug() {
            okHttpClient = client(httpLoggingInterceptor());
            return this;
        }

        public Builder okHttpClient(OkHttpClient client) {
            okHttpClient = client;
            return this;
        }

        public Builder apiUrl(String apiUrl) {
            this.apiUrl = apiUrl;
            return this;
        }

        public Builder fileApiUrl(String fileApiUrl) {
            this.fileApiUrl = fileApiUrl;
            return this;
        }

        public Builder updateListenerSleep(long millis) {
            this.updatesHandler = new SleepUpdatesHandler(millis);
            return this;
        }

        public Builder updateListener(UpdatesHandler updatesHandler) {
            this.updatesHandler = updatesHandler;
            return this;
        }

        public Builder useTestServer(boolean useTestServer) {
            this.useTestServer = useTestServer;
            return this;
        }

        public Builder requestPreprocessor(RequestPreprocessor requestPreprocessor) {
            this.requestPreprocessor = requestPreprocessor;
            return this;
        }

        public TelegramBot build() {
            if (okHttpClient != null || apiUrl != null) {
                httpClient = okHttpClient != null ? okHttpClient : client(null);
                String baseUrl = apiUrl(apiUrl != null ? apiUrl : API_URL, botToken, useTestServer);
                api = new TelegramBotClient(httpClient, gson(), baseUrl);
            }
            if (fileApiUrl != null) {
                fileApi = new FileApi(fileApiUrl, botToken);
            }
            return new TelegramBot(this);
        }

        private static OkHttpClient client(Interceptor interceptor) {
            OkHttpClient.Builder builder = new OkHttpClient.Builder()
                    .connectTimeout(75, TimeUnit.SECONDS)
                    .writeTimeout(75, TimeUnit.SECONDS)
                    .readTimeout(75, TimeUnit.SECONDS);
            if (interceptor != null) builder.addInterceptor(interceptor);
            return builder.build();
        }

        private static Interceptor httpLoggingInterceptor() {
            HttpLoggingInterceptor bodyLogger = new HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BODY);
            HttpLoggingInterceptor headersLogger = new HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.HEADERS);

            return chain -> {
                if ("GET".equalsIgnoreCase(chain.request().method())) {
                    return headersLogger.intercept(chain);
                }
                return bodyLogger.intercept(chain);
            };
        }

        private static Gson gson() {
            return BotUtils.GSON;
        }

        private static String apiUrl(String apiUrl, String botToken, boolean useTestServer) {
            return apiUrl + botToken + (useTestServer ? "/test/" : "/");
        }
    }
}
