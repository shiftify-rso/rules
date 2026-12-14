package org.shiftify.rules.rule.application;

public class RuleNotFound extends RuntimeException {
    public RuleNotFound() {
        super("There is no rule with this id in your organization.");
    }
}
