package com.eternivity.taskreminder.google;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/** The few Google calls the sync needs: OAuth tokens, and creating calendars and events. */
@Component
public class GoogleClient {

    /** Google refused the token: the user withdrew consent, or it expired. They need to connect again. */
    public static class RefusedException extends RuntimeException {
        public RefusedException(String message) {
            super(message);
        }
    }

    /** The calendar or event is gone (deleted by the user in Google Calendar). */
    public static class GoneException extends RuntimeException {
        public GoneException() {
            super("Not found at Google");
        }
    }

    public record Tokens(String accessToken, String refreshToken, String email) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GoogleSettings settings;
    private final RestClient http;

    public GoogleClient(GoogleSettings settings) {
        this.settings = settings;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(20));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    /** Trades the code from the consent screen for tokens. */
    public Tokens exchangeCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", settings.redirectUri());
        JsonNode reply = token(form);
        String refresh = reply.path("refresh_token").asString(null);
        if (refresh == null) throw new RefusedException("Google sent no refresh token");
        return new Tokens(reply.path("access_token").asString(), refresh, emailFrom(reply.path("id_token").asString(null)));
    }

    public String accessToken(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return token(form).path("access_token").asString();
    }

    /** Withdraws the consent at Google. Best effort: a token Google already dropped is fine. */
    public void revoke(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("token", refreshToken);
        try {
            http.post().uri(settings.revokeUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().toBodilessEntity();
        } catch (RestClientResponseException ignored) {
            // Already revoked or expired
        }
    }

    public String createCalendar(String accessToken, String zone) {
        String body = JSON.createObjectNode().put("summary", "Task Reminder")
                .put("description", "Tasks from Eternivity Task Reminder").put("timeZone", zone).toString();
        return call(() -> http.post().uri(settings.apiUrl() + "/calendars").headers(h -> h.setBearerAuth(accessToken))
                .contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class)).path("id").asString();
    }

    public void deleteCalendar(String accessToken, String calendarId) {
        call(() -> http.delete().uri(settings.apiUrl() + "/calendars/{id}", calendarId)
                .headers(h -> h.setBearerAuth(accessToken)).retrieve().toBodilessEntity());
    }

    public String insertEvent(String accessToken, String calendarId, String event) {
        return call(() -> http.post().uri(settings.apiUrl() + "/calendars/{id}/events", calendarId)
                .headers(h -> h.setBearerAuth(accessToken)).contentType(MediaType.APPLICATION_JSON).body(event)
                .retrieve().body(String.class)).path("id").asString();
    }

    public void updateEvent(String accessToken, String calendarId, String eventId, String event) {
        call(() -> http.put().uri(settings.apiUrl() + "/calendars/{id}/events/{event}", calendarId, eventId)
                .headers(h -> h.setBearerAuth(accessToken)).contentType(MediaType.APPLICATION_JSON).body(event)
                .retrieve().body(String.class));
    }

    public void deleteEvent(String accessToken, String calendarId, String eventId) {
        call(() -> http.delete().uri(settings.apiUrl() + "/calendars/{id}/events/{event}", calendarId, eventId)
                .headers(h -> h.setBearerAuth(accessToken)).retrieve().toBodilessEntity());
    }

    private JsonNode token(MultiValueMap<String, String> form) {
        form.add("client_id", settings.clientId());
        form.add("client_secret", settings.clientSecret());
        try {
            String body = http.post().uri(settings.tokenUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(String.class);
            return JSON.readTree(body);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) throw new RefusedException("Google refused the token (" + ex.getStatusCode().value() + ")");
            throw ex;
        }
    }

    private interface Call {
        Object run();
    }

    private static JsonNode call(Call call) {
        try {
            Object result = call.run();
            return result instanceof String s && !s.isBlank() ? JSON.readTree(s) : JSON.createObjectNode();
        } catch (RestClientResponseException ex) {
            HttpStatusCode status = ex.getStatusCode();
            if (status.value() == 404 || status.value() == 410) throw new GoneException();
            if (status.value() == 401) throw new RefusedException("Google refused the access token");
            throw ex;
        }
    }

    /** The email in the ID token Google sent with the tokens (straight from Google over TLS, so not re-verified). */
    static String emailFrom(String idToken) {
        if (idToken == null) return null;
        String[] parts = idToken.split("\\.");
        if (parts.length < 2) return null;
        try {
            JsonNode claims = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            return claims.path("email").asString(null);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
