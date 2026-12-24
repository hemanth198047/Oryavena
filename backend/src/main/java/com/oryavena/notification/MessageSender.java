package com.oryavena.notification;

/** Adapter for SMS and email. No production provider is integrated. */
public interface MessageSender {
    default boolean available() {
        return true;
    }

    void send(String channel, String destination, String message);
}
