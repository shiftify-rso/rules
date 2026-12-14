package org.shiftify.rules.rule.api;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

public final class Organization {
    private Organization() {}

    public static UUID from(Jwt jwt) {
        Object claim = jwt.getClaims().get("org_id");
        if (claim instanceof String value) {
            try { return UUID.fromString(value); } catch (IllegalArgumentException ignored) { }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "The access token must carry the caller's organization as a UUID org_id claim.");
    }
}
