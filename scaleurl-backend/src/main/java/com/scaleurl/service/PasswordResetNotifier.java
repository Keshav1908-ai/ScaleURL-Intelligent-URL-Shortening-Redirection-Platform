package com.scaleurl.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;
import com.scaleurl.entity.User;

/**
 * Delivers password-reset links. v1 ships without SMTP: with
 * {@code app.mail.log-reset-links=true} (dev profile only) the link is written
 * to the log so the flow works locally. Replace this bean with a mail-sending
 * implementation for production.
 */
@Component
public class PasswordResetNotifier {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetNotifier.class);

    private final boolean logLinks;

    public PasswordResetNotifier(AppProperties properties) {
        this.logLinks = properties.mail().logResetLinks();
    }

    public void send(User user, String resetLink) {
        if (logLinks) {
            log.warn("[DEV ONLY] Password reset link for user {}: {}", user.getId(), resetLink);
        } else {
            log.info("Password reset requested for user {} (no mail sender configured)", user.getId());
        }
    }
}
