package com.oryavena.identity;

import com.oryavena.common.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Creates the first platform administrator from environment variables. Never changes an existing account. */
@Component
public class BootstrapAdmin implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);
    private final AppProperties props;
    private final JdbcClient db;
    private final PasswordEncoder passwords;

    public BootstrapAdmin(AppProperties props, JdbcClient db, PasswordEncoder passwords) {
        this.props = props;
        this.db = db;
        this.passwords = passwords;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = props.bootstrapAdminEmail();
        String password = props.bootstrapAdminPassword();
        if (email == null || email.isBlank() || password == null || password.length() < 12) {
            return;
        }
        int created = db.sql("""
                        insert into app_user(id, email, display_name, password_hash, status, platform_admin)
                        values (?,?,'Platform administrator',?,'ACTIVE',true) on conflict do nothing""")
                .params(UUID.randomUUID(), Contacts.normalize(email), passwords.encode(password)).update();
        if (created == 1) {
            log.warn("Bootstrap administrator created. Turn on two-step sign-in, then unset the bootstrap variables.");
        }
    }
}
