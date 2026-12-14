package org.shiftify.rules.rule.domain;

import org.jspecify.annotations.Nullable;

/** A rule that breaks the rules for rules; answered as 400 with {@code field} and {@code code}. */
public class InvalidRule extends RuntimeException {
    private final @Nullable String field;
    private final String code;

    public InvalidRule(@Nullable String field, String code, String detail) {
        super(detail);
        this.field = field;
        this.code = code;
    }

    public @Nullable String field() {
        return field;
    }

    public String code() {
        return code;
    }
}
