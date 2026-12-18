package com.pengrad.telegrambot.utility;

import com.pengrad.telegrambot.model.chatsharetheme.ChatShareTheme;
import com.pengrad.telegrambot.model.chatsharetheme.EmojiType;
import com.pengrad.telegrambot.model.widget.WidgetQueryType;
import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pengrad.telegrambot.model.Update;
import com.pengrad.telegrambot.model.chatbackground.BackgroundFill;
import com.pengrad.telegrambot.model.chatbackground.BackgroundType;
import com.pengrad.telegrambot.model.chatboost.source.ChatBoostSource;
import com.pengrad.telegrambot.model.gift.owned.OwnedGift;
import com.pengrad.telegrambot.model.message.MaybeInaccessibleMessage;
import com.pengrad.telegrambot.model.message.origin.MessageOrigin;
import com.pengrad.telegrambot.model.paidmedia.PaidMedia;
import com.pengrad.telegrambot.model.reaction.ReactionType;
import com.pengrad.telegrambot.model.richmessages.richblock.RichBlock;
import com.pengrad.telegrambot.model.richmessages.richtext.RichText;
import com.pengrad.telegrambot.model.stars.partner.TransactionPartner;
import com.pengrad.telegrambot.model.stars.withdrawal.RevenueWithdrawalState;
import com.pengrad.telegrambot.utility.gson.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.Arrays;

/**
 * stas
 * 11/1/15.
 */
public class BotUtils {

    private static final int DEFAULT_BUFFER_SIZE = 8192;
    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    /**
     * Largest Content-Length hint trusted for an exact-sized allocation. Telegram Bot API serves
     * files up to 20 MB, so 32 MiB covers normal downloads with a single buffer, while a broken
     * or malicious header above this limit cannot trigger a huge allocation.
     */
    private static final int MAX_PREALLOCATION = 32 * 1024 * 1024;
    /** Initial size used when the Content-Length hint is too large to trust. */
    private static final int UNTRUSTED_BUFFER_SIZE = 1 << 20;
    /**
     * Bytes read before trusting a Content-Length hint. This keeps a lying header from causing a
     * large allocation when the server never sends the promised body.
     */
    private static final int PROBE_BUFFER_SIZE = 64 * 1024;

    private BotUtils() {}

    public static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(ReactionType.class, new ReactionTypeAdapter())
            .registerTypeAdapter(MessageOrigin.class, new MessageOriginTypeAdapter())
            .registerTypeAdapter(ChatBoostSource.class, new ChatBoostSourceTypeAdapter())
            .registerTypeAdapter(MaybeInaccessibleMessage.class, new MaybeInaccessibleMessageTypeAdapter())
            .registerTypeAdapter(BackgroundType.class, new BackgroundTypeAdapter())
            .registerTypeAdapter(BackgroundFill.class, new BackgroundFillAdapter())
            .registerTypeAdapter(RevenueWithdrawalState.class, new RevenueWithdrawalStateTypeAdapter())
            .registerTypeAdapter(TransactionPartner.class, TransactionPartnerTypeAdapter.INSTANCE)
            .registerTypeAdapter(PaidMedia.class, new PaidMediaTypeAdapter())
            .registerTypeAdapter(OwnedGift.class, new OwnedGiftTypeAdapter())
            .registerTypeAdapter(RichText.class, RichTextTypeAdapter.INSTANCE)
            .registerTypeAdapter(RichBlock.class, RichBlockTypeAdapter.INSTANCE)
            .registerTypeAdapter(WidgetQueryType.class, WidgetQueryTypeAdapter.INSTANCE)
            .registerTypeAdapter(ChatShareTheme.class, ChatShareThemeTypeAdapter.INSTANCE)
            .registerTypeAdapter(EmojiType.class, EmojiTypeAdapter.INSTANCE)
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .create();

    public static Update parseUpdate(String update) {
        return GSON.fromJson(update, Update.class);
    }

    public static Update parseUpdate(Reader reader) {
        return GSON.fromJson(reader, Update.class);
    }

    public static byte[] getBytesFromInputStream(InputStream is) throws IOException {
        return getBytesFromInputStream(is, -1L);
    }

    /**
     * Reads the whole stream into a byte array.
     * <p>{@code contentLength} is only a hint used to preallocate the buffer; the stream is always
     * read until EOF. The hint is trusted for an exact-sized allocation only up to
     * {@value #MAX_PREALLOCATION} bytes and only after the stream has produced the probe window
     * ({@code min(contentLength, PROBE_BUFFER_SIZE)} bytes). Larger hints grow the buffer
     * incrementally, so a wrong or malicious {@code Content-Length} cannot cause a huge upfront
     * allocation.
     *
     * @param is the stream to read
     * @param contentLength the {@code Content-Length} hint, or a negative value if unknown
     * @return the bytes read from the stream
     * @throws IOException if the stream cannot be read or the hint is larger than
     *                     {@link Integer#MAX_VALUE}
     */
    public static byte[] getBytesFromInputStream(InputStream is, long contentLength) throws IOException {
        if (contentLength > Integer.MAX_VALUE) {
            throw new IOException("Content too large for byte array: " + contentLength + " bytes");
        }

        if (contentLength < 0L) {
            ByteArrayOutputStream os = new ByteArrayOutputStream(DEFAULT_BUFFER_SIZE);
            copyToStream(is, os);
            return os.toByteArray();
        }

        if (contentLength > MAX_PREALLOCATION) {
            ByteArrayOutputStream os = new ByteArrayOutputStream(UNTRUSTED_BUFFER_SIZE);
            copyToStream(is, os);
            return os.toByteArray();
        }

        return readWithKnownLength(is, (int) contentLength);
    }

    public static <R> R fromJson(String jsonString, Class<R> resClass) {
        return GSON.fromJson(jsonString,resClass);
    }

    public static String toJson(Object obj) {
        return GSON.toJson(obj);
    }

    private static byte[] readWithKnownLength(InputStream is, int expected) throws IOException {
        int probeSize = Math.min(expected, PROBE_BUFFER_SIZE);
        byte[] buffer = new byte[probeSize];
        int offset = 0;

        while (offset < probeSize) {
            int read = is.read(buffer, offset, probeSize - offset);
            if (read == -1) {
                return Arrays.copyOf(buffer, offset);
            }
            if (read == 0) {
                continue;
            }
            offset += read;
        }

        // The server sent at least probeSize bytes, so the hint is plausible enough to allocate.
        if (expected > probeSize) {
            byte[] result = new byte[expected];
            System.arraycopy(buffer, 0, result, 0, probeSize);
            buffer = result;
        }

        while (offset < expected) {
            int read = is.read(buffer, offset, expected - offset);
            if (read == -1) {
                return Arrays.copyOf(buffer, offset);
            }
            if (read == 0) {
                continue;
            }
            offset += read;
        }

        int extra = is.read();
        if (extra == -1) {
            return buffer;
        }

        int fallbackCapacity = (int) Math.min((long) expected + DEFAULT_BUFFER_SIZE, Integer.MAX_VALUE);
        ByteArrayOutputStream os = new ByteArrayOutputStream(fallbackCapacity);
        os.write(buffer, 0, offset);
        os.write(extra);
        copyToStream(is, os);

        return os.toByteArray();
    }

    private static void copyToStream(InputStream is, ByteArrayOutputStream os) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_SIZE];
        for (int len = is.read(buffer); len != -1; len = is.read(buffer)) {
            os.write(buffer, 0, len);
        }
    }
}
