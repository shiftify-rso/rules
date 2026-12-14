package org.shiftify.rules.validation.domain;

public class InvalidProposal extends RuntimeException {
    public InvalidProposal(String detail) {
        super(detail);
    }
}
