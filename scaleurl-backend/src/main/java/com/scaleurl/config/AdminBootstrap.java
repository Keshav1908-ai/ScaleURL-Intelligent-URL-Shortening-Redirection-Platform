package com.scaleurl.config;

import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.scaleurl.entity.Role;
import com.scaleurl.entity.User;
import com.scaleurl.entity.UserPreferences;
import com.scaleurl.repository.UserPreferencesRepository;
import com.scaleurl.repository.UserRepository;

/**
 * Creates (or promotes) the administrator account named by ADMIN_EMAIL /
 * ADMIN_PASSWORD on startup. Nothing happens when they are unset, and an
 * existing account's password is never overwritten.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppProperties properties;
    private final UserRepository users;
    private final UserPreferencesRepository preferences;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrap(AppProperties properties, UserRepository users, UserPreferencesRepository preferences,
                          PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.users = users;
        this.preferences = preferences;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        AppProperties.Admin admin = properties.admin();
        if (admin.bootstrapEmail() == null || admin.bootstrapEmail().isBlank()) {
            return;
        }
        String email = admin.bootstrapEmail().trim().toLowerCase(Locale.ROOT);
        users.findByEmail(email).ifPresentOrElse(existing -> {
            if (existing.getRole() != Role.ADMIN) {
                existing.setRole(Role.ADMIN);
                log.info("Promoted bootstrap account to ADMIN");
            }
        }, () -> {
            String password = admin.bootstrapPassword();
            if (password == null || password.length() < 12) {
                log.warn("ADMIN_EMAIL is set but ADMIN_PASSWORD is missing or shorter than 12 characters; "
                        + "administrator account not created");
                return;
            }
            User user = users.save(new User(admin.bootstrapName(), email, passwordEncoder.encode(password), Role.ADMIN));
            preferences.save(new UserPreferences(user.getId(), (short) properties.shortCode().defaultLength()));
            log.info("Created bootstrap administrator account");
        });
    }
}
