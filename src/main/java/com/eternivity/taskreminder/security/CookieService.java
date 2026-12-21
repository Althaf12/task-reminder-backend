package com.eternivity.taskreminder.security;

/**
 * Constants for cookie names used in JWT authentication.
 * Must match the cookie names set by the central Auth service.
 */
public final class CookieService {

    private CookieService() {
        // Utility class - prevent instantiation
    }

    /**
     * Name of the HttpOnly cookie that contains the JWT access token.
     */
    public static final String ACCESS_TOKEN_COOKIE = "access_token";

    /**
     * Name of the HttpOnly cookie that contains the JWT refresh token.
     */
    public static final String REFRESH_TOKEN_COOKIE = "refresh_token";
}