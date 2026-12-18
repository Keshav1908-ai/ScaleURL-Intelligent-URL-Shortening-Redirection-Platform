package com.scaleurl.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;

import com.scaleurl.entity.User;
import com.scaleurl.service.PasswordResetNotifier;
import com.scaleurl.support.IntegrationTestBase;

import jakarta.servlet.http.Cookie;

class AuthIntegrationIT extends IntegrationTestBase {

    @MockitoSpyBean
    PasswordResetNotifier resetNotifier;

    @Test
    void registerIssuesAccessTokenAndHttpOnlyRefreshCookie() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Ada", "email", "Ada@Example.com", "password", PASSWORD))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.user.email").value("ada@example.com"))
                .andExpect(jsonPath("$.data.user.role").value("USER"))
                .andReturn();

        String cookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).contains("scaleurl_rt=").contains("HttpOnly").contains("SameSite=Strict")
                .contains("Path=/api/v1/auth");
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = 'ada@example.com'", String.class);
        assertThat(hash).startsWith("$2a$").doesNotContain(PASSWORD);
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        register("dup@example.com");
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Dup", "email", "DUP@example.com", "password", PASSWORD))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("EMAIL_ALREADY_REGISTERED"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void weakPasswordAndInvalidEmailAreRejectedWithFieldErrors() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "X", "email", "not-an-email", "password", "weak"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
    }

    @Test
    void loginWithWrongPasswordOrUnknownEmailGivesSameError() throws Exception {
        register("login@example.com");
        for (var body : new Map[]{
                Map.of("email", "login@example.com", "password", "WrongPassw0rd"),
                Map.of("email", "nobody@example.com", "password", PASSWORD)}) {
            mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(body)))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_CREDENTIALS"))
                    .andExpect(jsonPath("$.message").value("Incorrect email or password"));
        }
    }

    @Test
    void protectedEndpointsRequireAValidToken() throws Exception {
        mvc.perform(get("/api/v1/urls")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, "Bearer garbage"))
                .andExpect(status().isUnauthorized());
        // A bad token must not silently turn a logged-in user into a guest on optional-auth endpoints.
        mvc.perform(post("/api/v1/urls").header(HttpHeaders.AUTHORIZATION, "Bearer garbage")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("originalUrl", "https://example.com"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsCurrentUserWithPreferences() throws Exception {
        Session session = register("me@example.com");
        mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("me@example.com"))
                .andExpect(jsonPath("$.data.preferences.shortCodeLength").value(7))
                .andExpect(jsonPath("$.data.preferences.theme").value("system"));
    }

    @Test
    void refreshRotatesTokenAndDetectsReuse() throws Exception {
        Session session = register();
        Cookie original = new Cookie("scaleurl_rt", session.refreshCookie());

        MvcResult first = mvc.perform(post("/api/v1/auth/refresh").cookie(original))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").exists())
                .andReturn();
        Session rotated = session(first);
        assertThat(rotated.refreshCookie()).isNotEqualTo(session.refreshCookie());

        // Simulate the stolen old token being replayed after the grace period.
        jdbc.update("UPDATE refresh_tokens SET revoked_at = revoked_at - interval '1 minute' WHERE revoke_reason = 'ROTATED'");
        mvc.perform(post("/api/v1/auth/refresh").cookie(original))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("SESSION_EXPIRED"));

        // Reuse detection revoked the whole session, including the legitimately rotated token.
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("scaleurl_rt", rotated.refreshCookie())))
                .andExpect(status().isUnauthorized());
        Integer audit = jdbc.queryForObject("SELECT count(*) FROM audit_logs WHERE action = 'REFRESH_TOKEN_REUSE'",
                Integer.class);
        assertThat(audit).isEqualTo(1);
    }

    @Test
    void concurrentRefreshWithinGraceWindowIsNotTreatedAsTheft() throws Exception {
        Session session = register();
        Cookie original = new Cookie("scaleurl_rt", session.refreshCookie());
        MvcResult first = mvc.perform(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isOk()).andReturn();

        mvc.perform(post("/api/v1/auth/refresh").cookie(original))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("TOKEN_ROTATED"));
        // The winner's token still works.
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("scaleurl_rt", session(first).refreshCookie())))
                .andExpect(status().isOk());
    }

    @Test
    void logoutRevokesSessionAndClearsCookie() throws Exception {
        Session session = register();
        Cookie cookie = new Cookie("scaleurl_rt", session.refreshCookie());
        mvc.perform(post("/api/v1/auth/logout").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordResetFlowIsSingleUseAndRevokesSessions() throws Exception {
        Session session = register("reset@example.com");
        doNothing().when(resetNotifier).send(any(), anyString());

        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "reset@example.com"))))
                .andExpect(status().isOk());
        // Unknown emails get the identical response (no account enumeration).
        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "ghost@example.com"))))
                .andExpect(status().isOk());

        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(resetNotifier).send(any(User.class), link.capture());
        String token = link.getValue().substring(link.getValue().indexOf("token=") + 6);

        String newPassword = "N3wPassword!";
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", token, "password", newPassword))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", token, "password", "An0therPassword"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TOKEN"));

        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("scaleurl_rt", session.refreshCookie())))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "reset@example.com", "password", newPassword))))
                .andExpect(status().isOk());
    }

    @Test
    void changePasswordRequiresCurrentPasswordAndKeepsCurrentSession() throws Exception {
        Session session = register();
        mvc.perform(post("/api/v1/account/password").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", "Wrong1234", "newPassword", "Br4ndNewPass"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/account/password").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", PASSWORD, "newPassword", "Br4ndNewPass"))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("scaleurl_rt", session.refreshCookie())))
                .andExpect(status().isOk());
    }

    @Test
    void sessionsCanBeListedAndRevoked() throws Exception {
        Session session = register("sessions@example.com");
        MvcResult second = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) Version/17.5 Mobile/15E148 Safari/604.1")
                        .content(json(Map.of("email", "sessions@example.com", "password", PASSWORD, "rememberMe", true))))
                .andExpect(status().isOk()).andReturn();
        Session phone = session(second);

        MvcResult list = mvc.perform(get("/api/v1/account/sessions").header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andReturn();
        String phoneSessionId = null;
        for (var node : body(list).get("data")) {
            if (!node.get("current").asBoolean()) {
                phoneSessionId = node.get("id").asText();
                assertThat(node.get("device").asText()).isEqualTo("Safari on iOS");
                assertThat(node.get("rememberMe").asBoolean()).isTrue();
            }
        }
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/account/sessions/" + phoneSessionId)
                        .header(HttpHeaders.AUTHORIZATION, session.bearer()))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("scaleurl_rt", phone.refreshCookie())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileAndPreferencesCanBeUpdated() throws Exception {
        Session session = register();
        mvc.perform(put("/api/v1/account/profile").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Renamed", "email", session.email()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Renamed"));
        mvc.perform(put("/api/v1/account/profile").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Renamed", "email", "changed@example.com"))))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/account/preferences").header(HttpHeaders.AUTHORIZATION, session.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("theme", "dark", "defaultExpiryDays", 30, "shortCodeLength", 9))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shortCodeLength").value(9));

        var link = createLink(session, "https://example.com/pref");
        assertThat(link.get("shortCode").asText()).hasSize(9);
    }
}
