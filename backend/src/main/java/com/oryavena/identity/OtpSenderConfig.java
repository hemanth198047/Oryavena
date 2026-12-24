package com.oryavena.identity;

import com.oryavena.common.ApiException;
import com.oryavena.common.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;

@Configuration
public class OtpSenderConfig {
    private static final Logger log = LoggerFactory.getLogger(OtpSenderConfig.class);

    @Bean
    OtpSender otpSender(AppProperties props, Environment env) {
        if ("log".equals(props.otpSender())) {
            if (env.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("The log OTP sender must not be used in production");
            }
            log.warn("DEVELOPMENT ONLY: verification codes are written to this log");
            return (to, code, purpose) -> log.info("[DEV OTP] {} for {}: {}", purpose, to, code);
        }
        return (to, code, purpose) -> {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "OTP_UNAVAILABLE",
                    "Verification messages cannot be sent right now.", "Try again later or contact support.");
        };
    }
}
