package com.pengrad.telegrambot

import com.pengrad.telegrambot.model.Update
import com.pengrad.telegrambot.response.SendResponse
import com.pengrad.telegrambot.utility.BotUtils
import org.junit.Assert
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.StringReader

/**
 * Stas Parshin
 * 26 January 2020
 */
class BotUtilsTest {
    val updateStr: String = """
         {
           "update_id": 874199391,
           "message": {
             "message_id": 33111,
             "from": {
               "id": 1231231231,
               "is_bot": false,
               "first_name": "RRRR",
               "username": "RRRR54321"
             },
             "chat": {
               "id": -23123123123123,
               "title": "hhh iiiiii ccccc",
               "type": "supergroup"
             },
             "user_shared": {
               "user_id": 6111111111,
               "request_id": 1
             },
             "users_shared": {
               "user_ids": [
                 6111111111
               ],
               "users": [
                 {
                   "user_id": 6111111111,
                   "first_name": "FirstNameTest",
                   "last_name": "LastNameTest"
                 }
               ],
               "request_id": 1
             },
             "date": 1579958705,
             "text": "block the news",
             "giveaway_created": {}
           }
         }
         """.trimIndent()

    private fun check(update: Update) {
        Assert.assertEquals(update.updateId(), 874199391)
        Assert.assertEquals(update.message().messageId(), 33111)
        Assert.assertEquals(update.message().usersShared().users()[0].userId(), 6111111111L)
        Assert.assertEquals(update.message().giveawayCreated().prizeStarCount, 0)
    }

    @Test
    fun parseUpdateString() {
        val update = BotUtils.parseUpdate(updateStr)
        check(update)
    }

    @Test
    fun parseUpdateReader() {
        val update = BotUtils.parseUpdate(StringReader(updateStr))
        check(update)
    }

    @Test
    @Throws(IOException::class)
    fun bytesFromInputStream() {
        val src = byteArrayOf(1, 2, 3, 4)
        val bytes = BotUtils.getBytesFromInputStream(ByteArrayInputStream(src))
        Assert.assertArrayEquals(bytes, src)
    }

    @Test
    fun bytesFromInputStreamExactAndChunkedContentLength() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val chunkedStream = object : java.io.FilterInputStream(ByteArrayInputStream(src)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, minOf(len, 2))
        }

        val actual = BotUtils.getBytesFromInputStream(chunkedStream, src.size.toLong())
        Assert.assertArrayEquals(src, actual)
    }

    @Test
    fun bytesFromInputStreamZeroAndUnknownLength() {
        val src = byteArrayOf(1, 2, 3, 4, 5)

        Assert.assertArrayEquals(
            byteArrayOf(),
            BotUtils.getBytesFromInputStream(ByteArrayInputStream(byteArrayOf()), 0L)
        )
        Assert.assertArrayEquals(
            src,
            BotUtils.getBytesFromInputStream(ByteArrayInputStream(src), -1L)
        )
    }

    @Test
    fun bytesFromInputStreamZeroHintStillReadsStream() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val actual = BotUtils.getBytesFromInputStream(ByteArrayInputStream(src), 0L)
        Assert.assertArrayEquals(src, actual)
    }

    @Test
    fun bytesFromInputStreamEarlyEof() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val actual = BotUtils.getBytesFromInputStream(ByteArrayInputStream(src), 10L)
        Assert.assertArrayEquals(src, actual)
    }

    @Test
    fun bytesFromInputStreamLongerThanContentLength() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val actual = BotUtils.getBytesFromInputStream(ByteArrayInputStream(src), 2L)
        Assert.assertArrayEquals(src, actual)
    }

    private fun recordingStream(src: ByteArray): Pair<ByteArrayInputStream, () -> Int> {
        var maxRequested = 0
        val stream = object : ByteArrayInputStream(src) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len > maxRequested) maxRequested = len
                return super.read(b, off, len)
            }
        }
        return stream to { maxRequested }
    }

    @Test
    fun bytesFromInputStreamLargeHintDoesNotAllocateUpfront() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val (stream, maxRequested) = recordingStream(src)

        val actual = BotUtils.getBytesFromInputStream(stream, 64L * 1024 * 1024)

        Assert.assertArrayEquals(src, actual)
        Assert.assertTrue("requested ${maxRequested()} bytes at once", maxRequested() <= 64 * 1024)
    }

    @Test
    fun bytesFromInputStreamProbesBeforeExactAllocation() {
        val src = byteArrayOf(1, 2, 3, 4, 5)
        val (stream, maxRequested) = recordingStream(src)

        val actual = BotUtils.getBytesFromInputStream(stream, 2L * 1024 * 1024)

        Assert.assertArrayEquals(src, actual)
        Assert.assertTrue("requested ${maxRequested()} bytes at once", maxRequested() <= 64 * 1024)
    }

    @Test
    fun bytesFromInputStreamKnownLengthUsesFullBuffer() {
        val size = 2 * 1024 * 1024
        val src = ByteArray(size) { (it % 251).toByte() }
        val (stream, maxRequested) = recordingStream(src)

        val actual = BotUtils.getBytesFromInputStream(stream, size.toLong())

        Assert.assertArrayEquals(src, actual)
        Assert.assertTrue("requested ${maxRequested()} bytes at once", maxRequested() > 1024 * 1024)
    }

    @Test(expected = IOException::class)
    fun bytesFromInputStreamTooLarge() {
        val empty = ByteArrayInputStream(byteArrayOf())
        BotUtils.getBytesFromInputStream(empty, Int.MAX_VALUE.toLong() + 1L)
    }

    @Test
    fun parseNull() {
        Assert.assertNull(BotUtils.fromJson(null, SendResponse::class.java))
        Assert.assertNull(BotUtils.fromJson("", SendResponse::class.java))
    }
}