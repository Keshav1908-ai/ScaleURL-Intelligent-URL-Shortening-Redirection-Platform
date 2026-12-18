-- =====================================================================
-- ScaleURL schema v1
-- All timestamps are TIMESTAMPTZ and written in UTC by the application.
-- =====================================================================

-- ---------------------------------------------------------------------
-- Users
-- ---------------------------------------------------------------------
CREATE TABLE users (
    id            UUID         PRIMARY KEY,
    name          VARCHAR(100) NOT NULL,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN')),
    -- the application lower-cases emails; the constraint guarantees it
    CONSTRAINT ck_users_email_lower CHECK (email = lower(email))
);

CREATE INDEX idx_users_created_at ON users (created_at);

CREATE TABLE user_preferences (
    user_id             UUID        PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    theme               VARCHAR(10) NOT NULL DEFAULT 'system',
    default_expiry_days INTEGER     NULL,
    short_code_length   SMALLINT    NOT NULL DEFAULT 7,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_prefs_theme CHECK (theme IN ('light', 'dark', 'system')),
    CONSTRAINT ck_prefs_expiry CHECK (default_expiry_days IS NULL OR default_expiry_days BETWEEN 1 AND 3650),
    CONSTRAINT ck_prefs_code_length CHECK (short_code_length BETWEEN 5 AND 12)
);

-- ---------------------------------------------------------------------
-- Short links
--
-- short_code is the single canonical identifier used for routing. Both
-- generated Base62 codes and custom aliases live in this column, so the
-- uk_urls_short_code constraint makes it impossible for a generated code
-- and an alias to collide. custom_alias is kept (per the spec) to mark
-- which links were user-chosen, and must equal short_code when present.
-- ---------------------------------------------------------------------
CREATE TABLE urls (
    id              UUID         PRIMARY KEY,
    user_id         UUID         NULL REFERENCES users (id) ON DELETE CASCADE,
    original_url    TEXT         NOT NULL,
    short_code      VARCHAR(64)  NOT NULL,
    custom_alias    VARCHAR(64)  NULL,
    title           VARCHAR(200) NULL,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    expires_at      TIMESTAMPTZ  NULL,
    click_count     BIGINT       NOT NULL DEFAULT 0,
    last_clicked_at TIMESTAMPTZ  NULL,
    version         BIGINT       NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_urls_short_code UNIQUE (short_code),
    CONSTRAINT uk_urls_custom_alias UNIQUE (custom_alias),
    CONSTRAINT ck_urls_alias_is_canonical CHECK (custom_alias IS NULL OR custom_alias = short_code),
    CONSTRAINT ck_urls_short_code_format CHECK (short_code ~ '^[A-Za-z0-9_-]{3,64}$'),
    CONSTRAINT ck_urls_original_url_length CHECK (char_length(original_url) BETWEEN 1 AND 2048),
    CONSTRAINT ck_urls_click_count CHECK (click_count >= 0)
);

-- Dashboard listing: WHERE user_id = ? ORDER BY created_at DESC
CREATE INDEX idx_urls_user_created ON urls (user_id, created_at DESC);
-- Dashboard listing sorted by popularity / top links
CREATE INDEX idx_urls_user_clicks ON urls (user_id, click_count DESC);
-- Admin / platform reporting by creation time
CREATE INDEX idx_urls_created_at ON urls (created_at);
-- Expiration scanning (scheduler, status filters)
CREATE INDEX idx_urls_expires_at ON urls (expires_at) WHERE expires_at IS NOT NULL;

-- ---------------------------------------------------------------------
-- Click events (one row per counted visit)
-- No IP address is stored: visitor_hash is an HMAC of IP + user agent.
-- referrer holds only the referring host, never full URLs.
-- ---------------------------------------------------------------------
CREATE TABLE click_events (
    id               UUID        PRIMARY KEY,
    url_id           UUID        NOT NULL REFERENCES urls (id) ON DELETE CASCADE,
    clicked_at       TIMESTAMPTZ NOT NULL,
    country          VARCHAR(2)  NULL,
    device_type      VARCHAR(16) NOT NULL,
    browser          VARCHAR(32) NOT NULL,
    operating_system VARCHAR(32) NOT NULL,
    referrer         TEXT        NULL,
    visitor_hash     VARCHAR(64) NOT NULL
);

-- Per-link analytics: WHERE url_id = ? AND clicked_at BETWEEN ? AND ?
CREATE INDEX idx_click_events_url_time ON click_events (url_id, clicked_at DESC);
-- Platform-wide time series (admin, "today" counters)
CREATE INDEX idx_click_events_clicked_at ON click_events (clicked_at);

-- ---------------------------------------------------------------------
-- Refresh tokens (opaque, stored as SHA-256 hashes, rotated on use).
-- One "family" = one login session; rotation keeps the family id.
-- ---------------------------------------------------------------------
CREATE TABLE refresh_tokens (
    id                 UUID         PRIMARY KEY,
    user_id            UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id          UUID         NOT NULL,
    token_hash         VARCHAR(64)  NOT NULL,
    device_label       VARCHAR(120) NULL,
    remember_me        BOOLEAN      NOT NULL DEFAULT FALSE,
    session_started_at TIMESTAMPTZ  NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL,
    expires_at         TIMESTAMPTZ  NOT NULL,
    revoked_at         TIMESTAMPTZ  NULL,
    revoke_reason      VARCHAR(20)  NULL,
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX idx_refresh_tokens_user_active ON refresh_tokens (user_id) WHERE revoked_at IS NULL;
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);

-- ---------------------------------------------------------------------
-- Password reset tokens (hashed, single use)
-- ---------------------------------------------------------------------
CREATE TABLE password_reset_tokens (
    id         UUID        PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ NULL,
    CONSTRAINT uk_password_reset_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX idx_password_reset_tokens_expires_at ON password_reset_tokens (expires_at);

-- ---------------------------------------------------------------------
-- Audit log for security-relevant and administrative actions
-- ---------------------------------------------------------------------
CREATE TABLE audit_logs (
    id          UUID         PRIMARY KEY,
    actor_id    UUID         NULL REFERENCES users (id) ON DELETE SET NULL,
    action      VARCHAR(50)  NOT NULL,
    target_type VARCHAR(30)  NULL,
    target_id   VARCHAR(64)  NULL,
    details     VARCHAR(500) NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at DESC);

-- ---------------------------------------------------------------------
-- Instance-independent settings. The visitor-hash salt is generated once
-- per database (gen_random_uuid uses a CSPRNG) so unique-visitor estimates
-- stay stable across restarts and across application instances without a
-- secret being committed to source control. ANALYTICS_HASH_SECRET overrides it.
-- ---------------------------------------------------------------------
CREATE TABLE system_settings (
    setting_key   VARCHAR(64) PRIMARY KEY,
    setting_value TEXT        NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO system_settings (setting_key, setting_value)
VALUES ('analytics.visitor-salt', replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''));
