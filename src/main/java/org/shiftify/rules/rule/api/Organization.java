package org.shiftify.rules.rule.api;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;
import java.util.UUID;

/** The caller's organization: only ever the access token's {@code org_id} claim (general SPEC §1). */
public final class Organization {
    private Organization() {
    }

    public static Optional<UUID> of(Jwt token) {
        if (token.getClaims().get("org_id") instanceof String value) {
            try {
                return Optional.of(UUID.fromString(value));
            } catch (IllegalArgumentException notAUuid) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }
}
