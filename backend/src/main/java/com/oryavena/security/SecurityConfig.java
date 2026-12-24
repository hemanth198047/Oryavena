package com.oryavena.security;

import com.oryavena.common.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Configuration
public class SecurityConfig {

    @Bean
    SecretKey jwtKey(AppProperties props) {
        byte[] key = Base64.getDecoder().decode(props.jwtSecret());
        if (key.length < 32) {
            throw new IllegalStateException("ORYAVENA_JWT_SECRET must be at least 32 bytes, base64 encoded");
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey jwtKey) {
        return NimbusJwtDecoder.withSecretKey(jwtKey).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JdbcClient db) throws Exception {
        http
                // Bearer tokens only; the single cookie (refresh) is SameSite=Strict and needs a custom header.
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.referrerPolicy(r -> r.policy(ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/v1/auth/**", "/api/v1/public/**", "/actuator/health").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwt -> authenticate(db, jwt))));
        return http.build();
    }

    private static JwtAuthenticationToken authenticate(JdbcClient db, Jwt jwt) {
        CurrentUser user = db.sql("""
                        select u.id, s.id sid, u.platform_admin, s.mfa_passed
                        from user_session s join app_user u on u.id = s.user_id
                        where s.id = ? and u.id = ? and s.revoked_at is null and s.expires_at > now()
                          and u.status = 'ACTIVE'
                        """)
                .params(UUID.fromString(jwt.getClaimAsString("sid")), UUID.fromString(jwt.getSubject()))
                .query((rs, i) -> new CurrentUser(rs.getObject("id", UUID.class), rs.getObject("sid", UUID.class),
                        rs.getBoolean("platform_admin"), rs.getBoolean("mfa_passed")))
                .optional()
                .orElseThrow(() -> new BadCredentialsException("Session ended"));
        JwtAuthenticationToken token = new JwtAuthenticationToken(jwt, List.of());
        token.setDetails(user);
        return token;
    }
}
