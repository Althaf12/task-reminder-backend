package com.eternivity.taskreminder.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.SignatureException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Provides JWT token validation and claims extraction.
 * Validates tokens issued by the central Eternivity Auth service.
 *
 * IMPORTANT: The key derivation logic MUST match the Auth service exactly.
 */
@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);

    private final SecretKey secretKey;

    public JwtTokenProvider(@Value("${jwt.secret}") String jwtSecret) {
        byte[] keyBytes = deriveKeyBytes(jwtSecret);
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);

    }

    /**
     * Derives key bytes using the SAME logic as the Auth service's JwtTokenProvider:
     * 1. Try Base64 decode first; if decoded bytes >= 32, use them directly
     * 2. Otherwise use raw UTF-8 bytes
     * 3. If raw bytes < 32, derive a 32-byte key via SHA-256
     */
    private byte[] deriveKeyBytes(String jwtSecret) {
        byte[] keyBytes;

        byte[] decoded = null;
        try {
            decoded = Base64.getDecoder().decode(jwtSecret);
        } catch (IllegalArgumentException ex) {
            decoded = null;
        }

        if (decoded != null && decoded.length >= 32) {
            log.debug("Using Base64-decoded JWT secret ({} bytes)", decoded.length);
            keyBytes = decoded;
        } else {
            keyBytes = jwtSecret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                try {
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    keyBytes = digest.digest(keyBytes);
                    log.debug("JWT secret was short, derived 256-bit key via SHA-256");
                } catch (NoSuchAlgorithmException e) {
                    byte[] padded = new byte[32];
                    System.arraycopy(keyBytes, 0, padded, 0, Math.min(keyBytes.length, 32));
                    keyBytes = padded;
                    log.warn("SHA-256 not available, using zero-padded key");
                }
            } else {
                log.debug("Using raw UTF-8 JWT secret ({} bytes)", keyBytes.length);
            }
        }
        return keyBytes;
    }

    /**
     * Validates the JWT token: verifies signature and checks token type is "access".
     */
    public boolean validateToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(secretKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            String tokenType = claims.get("type", String.class);
            // Every sign-in token from auth says type=access; refuse anything else, including none
            if (!"access".equals(tokenType)) {
                log.warn("JWT token is not an access token, type: {}", tokenType);
                return false;
            }
            return true;
        } catch (SignatureException ex) {
            log.error("Invalid JWT signature: {}", ex.getMessage());
        } catch (MalformedJwtException ex) {
            log.error("Invalid JWT token - malformed: {}", ex.getMessage());
        } catch (ExpiredJwtException ex) {
            log.debug("Expired JWT token - expired at: {}", ex.getClaims().getExpiration());
        } catch (UnsupportedJwtException ex) {
            log.error("Unsupported JWT token: {}", ex.getMessage());
        } catch (IllegalArgumentException ex) {
            log.error("JWT claims string is empty: {}", ex.getMessage());
        }
        return false;
    }

    /**
     * Extracts the user ID string from the token.
     * Prefers the user_id claim, falls back to the subject (UUID string).
     */
    public String getUserIdStringFromToken(String token) {
        Claims claims = getAllClaimsFromToken(token);
        String userId = claims.get("user_id", String.class);
        if (userId == null) {
            userId = claims.getSubject();
        }
        return userId;
    }

    /**
     * Extracts the username from the token, or null if not present.
     */
    public String getUsernameFromToken(String token) {
        return getAllClaimsFromToken(token).get("username", String.class);
    }

    /**
     * Extracts all claims from the token.
     */
    public Claims getAllClaimsFromToken(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * The user an account request from the auth service is about, or null when the header does not hold a
     * valid one. These tokens say type=account_service, so they never work as a sign-in, and name the one
     * action (pause, resume or erase) they allow.
     */
    public String accountRequestUser(String authorization, String action) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        try {
            Claims claims = getAllClaimsFromToken(authorization.substring(7));
            boolean ok = "account_service".equals(claims.get("type", String.class))
                    && action.equals(claims.get("action", String.class))
                    && claims.getExpiration() != null;
            return ok ? claims.getSubject() : null;
        } catch (io.jsonwebtoken.JwtException | IllegalArgumentException ex) {
            log.warn("Refused an account request: {}", ex.getMessage());
            return null;
        }
    }
}
