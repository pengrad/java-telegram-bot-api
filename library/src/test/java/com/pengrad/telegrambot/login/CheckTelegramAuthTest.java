package com.pengrad.telegrambot.login;

import org.junit.Test;

import java.util.Date;

import static com.pengrad.telegrambot.UpdatesListenerTest.token;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Stas Parshin
 * 18 June 2019
 */
public class CheckTelegramAuthTest {

    @Test
    public void login() throws Exception {
        String data = "google.com/?id=51314083&first_name=Stas&last_name=Parshin&username=pengrad&photo_url=https://t.me/i/userpic/320/pengrad.jpg&auth_date=1560837746&hash=b00e1b82fdea0718efc02ee645286fbb0c986526dba9b4bb4d51753960feda04";
        CheckTelegramAuth checkTelegramAuth = CheckTelegramAuth.fromUrl(token(), data);
        assertTrue(checkTelegramAuth.isFromTelegram());
        assertEquals(new Date(1560837746000L), checkTelegramAuth.authDate());
    }

    @Test
    public void loginWithHashStartingWithZero() throws Exception {
        String botToken = "123456:ABC-DEF1234ghIkl-zyx57W2v1u123ew11-5";
        String data = "google.com/?auth_date=1700000000&first_name=Test&id=123456789&hash=00ec118b7bd032ebb375b6a23f5065a96196dd56b10eca5a4e42440e29a1b86b";
        CheckTelegramAuth checkTelegramAuth = CheckTelegramAuth.fromUrl(botToken, data);
        assertTrue(checkTelegramAuth.isFromTelegram());
    }

}
