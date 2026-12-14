package org.shiftify.rules.validation.application;

/** Availability couldn't be read, so a result would claim more than was checked; answered as gRPC UNAVAILABLE. */
public class AvailabilityUnavailable extends RuntimeException {
    public AvailabilityUnavailable(String detail, Throwable cause) {
        super(detail, cause);
    }
}
