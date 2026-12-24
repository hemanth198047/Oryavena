package com.oryavena.identity;

/** Adapter for verification-code delivery. A production SMS/email provider is not yet integrated. */
public interface OtpSender {
    void send(String destination, String code, String purpose);
}
