package com.reference.rest.application.port.out;

/**
 * Output port for sending emails.
 * Implementations: SmtpEmailAdapter (prod), LogEmailAdapter (dev/test).
 */
public interface EmailPort {
    void sendVerificationEmail(String to, String username, String verificationLink);
    void sendPasswordResetEmail(String to, String username, String resetLink);
    void sendPasswordChangedNotification(String to, String username);
}
