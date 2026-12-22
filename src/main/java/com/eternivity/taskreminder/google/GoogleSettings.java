package com.eternivity.taskreminder.google;

import com.eternivity.taskreminder.security.TokenCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Google Calendar settings. In production the client id and secret are the ones auth's Google sign-in uses
 * (google_client_id and google_client_secret in Vault); that client needs the Calendar API enabled and the
 * callback below added as an authorised redirect URI. With any of client id, secret or app.token-key
 * missing, the feature is off and the profile page does not offer it.
 */
@Component
public class GoogleSettings {

    /** Only calendars the app made itself: it cannot see or change the user's other calendars. */
    public static final String CALENDAR_SCOPE = "https://www.googleapis.com/auth/calendar.app.created";

    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String authUrl;
    private final String tokenUrl;
    private final String revokeUrl;
    private final String apiUrl;
    private final TokenCipher cipher;

    public GoogleSettings(@Value("${app.google.client-id:}") String clientId,
                          @Value("${app.google.client-secret:}") String clientSecret,
                          @Value("${app.google.redirect-uri:${app.api-url:http://localhost:8084}/api/v1/google/callback}") String redirectUri,
                          @Value("${app.google.auth-url:https://accounts.google.com/o/oauth2/v2/auth}") String authUrl,
                          @Value("${app.google.token-url:https://oauth2.googleapis.com/token}") String tokenUrl,
                          @Value("${app.google.revoke-url:https://oauth2.googleapis.com/revoke}") String revokeUrl,
                          @Value("${app.google.api-url:https://www.googleapis.com/calendar/v3}") String apiUrl,
                          TokenCipher cipher) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.authUrl = authUrl;
        this.tokenUrl = tokenUrl;
        this.revokeUrl = revokeUrl;
        this.apiUrl = apiUrl;
        this.cipher = cipher;
    }

    public boolean available() {
        return !clientId.isBlank() && !clientSecret.isBlank() && cipher.available();
    }

    public String clientId() { return clientId; }
    public String clientSecret() { return clientSecret; }
    public String redirectUri() { return redirectUri; }
    public String authUrl() { return authUrl; }
    public String tokenUrl() { return tokenUrl; }
    public String revokeUrl() { return revokeUrl; }
    public String apiUrl() { return apiUrl; }
}
