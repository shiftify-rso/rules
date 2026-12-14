package org.shiftify.rules.validation.application;

import org.shiftify.rules.rule.application.RuleService;
import org.shiftify.rules.validation.domain.Proposal;
import org.shiftify.rules.validation.domain.Validator;
import org.shiftify.rules.validation.domain.Violation;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ValidationService {
    private final RuleService rules;
    private final AvailabilityReader availability;

    ValidationService(RuleService rules, AvailabilityReader availability) {
        this.rules = rules;
        this.availability = availability;
    }

    /**
     * Evaluates the organization's effective rules on the proposal. Availability is read only when an availability
     * rule applies to an assigned shift.
     *
     * @throws AvailabilityUnavailable when availability is needed but can't be read
     */
    public List<Violation> validate(UUID orgId, String accessToken, Proposal proposal) {
        var effective = rules.effective(orgId);
        var weeks = Validator.needsAvailability(proposal, effective::forShift)
                ? availability.weeks(proposal.employeeIds(), accessToken)
                : Map.<UUID, List<org.shiftify.rules.validation.domain.WeeklySlot>>of();
        return Validator.validate(proposal, effective::forShift, weeks);
    }
}
