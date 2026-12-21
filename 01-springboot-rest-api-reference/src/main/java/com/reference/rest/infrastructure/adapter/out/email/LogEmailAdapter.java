package com.reference.rest.infrastructure.adapter.out.email;

import com.reference.rest.application.port.out.EmailPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Development email adapter — logs emails instead of sending them.
 * Active when app.mail.enabled=false (default for dev).
 * In prod: replace with SmtpEmailAdapter using spring-boot-starter-mail.
 */
@Component
@ConditionalOnProperty(name = "app.mail.enabled", havingValue = "false", matchIfMissing = true)
public class LogEmailAdapter implements EmailPort {

    private static final Logger log = LoggerFactory.getLogger(LogEmailAdapter.class);

    @Override
    public void sendVerificationEmail(String to, String username, String verificationLink) {
        log.info("╔══════════════════════════════════════════════════════");
        log.info("║ EMAIL: Verification");
        log.info("║ To:    {}", to);
        log.info("║ User:  {}", username);
        log.info("║ Link:  {}", verificationLink);
        log.info("╚══════════════════════════════════════════════════════");
    }

    @Override
    public void sendPasswordResetEmail(String to, String username, String resetLink) {
        log.info("╔══════════════════════════════════════════════════════");
        log.info("║ EMAIL: Password Reset");
        log.info("║ To:    {}", to);
        log.info("║ User:  {}", username);
        log.info("║ Link:  {}", resetLink);
        log.info("╚══════════════════════════════════════════════════════");
    }

    @Override
    public void sendPasswordChangedNotification(String to, String username) {
        log.info("╔══════════════════════════════════════════════════════");
        log.info("║ EMAIL: Password Changed Notification");
        log.info("║ To:    {}", to);
        log.info("║ User:  {}", username);
        log.info("╚══════════════════════════════════════════════════════");
    }
}
