package com.pengrad.telegrambot;

import com.pengrad.telegrambot.request.AnswerCallbackQuery;
import com.pengrad.telegrambot.request.SendMessage;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BaseRequestTest {

    @Test
    public void nullParameterIsNotStored() {
        AnswerCallbackQuery request = new AnswerCallbackQuery("query-id").text(null);

        assertFalse(request.getParameters().containsKey("text"));
        assertEquals("query-id", request.getParameters().get("callback_query_id"));
    }

    @Test
    public void settingParameterToNullClearsPreviousValue() {
        AnswerCallbackQuery request = new AnswerCallbackQuery("query-id")
                .text("done")
                .text(null);

        assertFalse(request.getParameters().containsKey("text"));
    }

    @Test
    public void clearingOptionalKotlinParameterRemovesIt() {
        SendMessage request = new SendMessage(123L, "hello");
        request.setDisableNotification(true);
        assertTrue(request.getParameters().containsKey("disable_notification"));

        request.setDisableNotification(null);

        assertFalse(request.getParameters().containsKey("disable_notification"));
        assertEquals("hello", request.getParameters().get("text"));
    }
}
