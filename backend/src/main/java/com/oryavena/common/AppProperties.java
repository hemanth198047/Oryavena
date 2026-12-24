package com.oryavena.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("oryavena")
public record AppProperties(String jwtSecret, String dataKey, int accessTokenMinutes, int refreshTokenDays,
                            boolean cookieSecure, String otpSender, String storageDir,
                            String bootstrapAdminEmail, String bootstrapAdminPassword,
                            String messageSender, String paymentProvider, String paymentWebhookSecret, int refundCutoffHours) {
}
