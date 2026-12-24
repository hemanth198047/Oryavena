package com.oryavena.notification;

import com.oryavena.common.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class MessageSenderConfig {
    private static final Logger log = LoggerFactory.getLogger(MessageSenderConfig.class);

    @Bean
    MessageSender messageSender(AppProperties props, Environment env) {
        if ("log".equals(props.messageSender())) {
            if (env.acceptsProfiles(Profiles.of("prod"))) {
                throw new IllegalStateException("The log message sender must not be used in production");
            }
            return (channel, to, message) -> log.info("[DEV {}] to {}: {}", channel, to, message);
        }
        return new MessageSender() {
            public boolean available() {
                return false;
            }

            public void send(String channel, String destination, String message) {
                throw new IllegalStateException("No message provider");
            }
        };
    }
}
