package org.shiftify.rules.rule.application;

public class RuleExists extends RuntimeException {
    public RuleExists() {
        super("A rule of this type already exists at this scope.");
    }
}
