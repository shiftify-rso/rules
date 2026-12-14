package org.shiftify.rules.validation.grpc;

import com.google.protobuf.Timestamp;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.ValidateResponse;
import org.shiftify.rules.rule.api.Organization;
import org.shiftify.rules.validation.application.AvailabilityUnavailable;
import org.shiftify.rules.validation.application.ValidationService;
import org.shiftify.rules.validation.domain.InvalidProposal;
import org.shiftify.rules.validation.domain.Proposal;
import org.shiftify.rules.validation.domain.ProposedAssignment;
import org.shiftify.rules.validation.domain.ProposedShift;
import org.shiftify.rules.validation.domain.Violation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.service.GrpcService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** gRPC adapter: checks the caller, maps the contract (contracts/rules.proto) to the domain and errors to codes. */
@GrpcService
class RulesValidatorEndpoint extends RulesValidatorGrpc.RulesValidatorImplBase {
    private static final Logger LOG = LoggerFactory.getLogger(RulesValidatorEndpoint.class);

    private final ValidationService validation;

    RulesValidatorEndpoint(ValidationService validation) {
        this.validation = validation;
    }

    @Override
    public void validate(ValidateRequest request, StreamObserver<ValidateResponse> response) {
        try {
            var caller = caller();
            var orgId = Organization.of(caller.getToken()).orElseThrow(() -> Status.PERMISSION_DENIED
                    .withDescription("The access token must carry a uuid org_id claim.").asRuntimeException());
            var violations = validation.validate(orgId, caller.getToken().getTokenValue(), proposal(request));
            response.onNext(ValidateResponse.newBuilder()
                    .addAllViolations(violations.stream().map(RulesValidatorEndpoint::toProto).toList())
                    .build());
            response.onCompleted();
        } catch (StatusRuntimeException status) {
            response.onError(status);
        } catch (InvalidProposal invalid) {
            response.onError(Status.INVALID_ARGUMENT.withDescription(invalid.getMessage()).asRuntimeException());
        } catch (AvailabilityUnavailable unavailable) {
            LOG.warn("Validation of schedule {} incomplete: {}", request.getScheduleId(), unavailable.getMessage());
            response.onError(Status.UNAVAILABLE.withDescription(unavailable.getMessage()).asRuntimeException());
        } catch (RuntimeException failure) {
            LOG.error("Validation of schedule {} failed", request.getScheduleId(), failure);
            response.onError(Status.INTERNAL.withDescription("Validation failed.").asRuntimeException());
        }
    }

    private static JwtAuthenticationToken caller() {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt)) {
            throw Status.UNAUTHENTICATED.withDescription("A bearer access token is required.").asRuntimeException();
        }
        var roles = jwt.getToken().getClaims().get("realm_access") instanceof Map<?, ?> realm
                && realm.get("roles") instanceof Collection<?> list ? list : java.util.List.of();
        if (!roles.contains("admin") && !roles.contains("manager")) {
            throw Status.PERMISSION_DENIED.withDescription("Only admins and managers may validate schedules.")
                    .asRuntimeException();
        }
        return jwt;
    }

    private static Proposal proposal(ValidateRequest request) {
        ZoneId zone;
        try {
            zone = ZoneId.of(request.getTimeZone());
        } catch (DateTimeException unknown) {
            throw new InvalidProposal("time_zone must be an IANA zone such as Europe/Ljubljana.");
        }
        var shifts = request.getShiftsList().stream().map(shift -> new ProposedShift(uuid(shift.getShiftId(), "shift_id"),
                instant(shift.getStartsAt()), instant(shift.getEndsAt()),
                shift.getDepartmentId().isEmpty() ? null : uuid(shift.getDepartmentId(), "department_id"))).toList();
        var assignments = request.getAssignmentsList().stream().map(assignment -> new ProposedAssignment(
                uuid(assignment.getEmployeeId(), "employee_id"), uuid(assignment.getShiftId(), "shift_id"),
                uuid(assignment.getPositionId(), "position_id"))).toList();
        return new Proposal(zone, shifts, assignments);
    }

    private static org.shiftify.rules.contracts.v1.Violation toProto(Violation violation) {
        return org.shiftify.rules.contracts.v1.Violation.newBuilder()
                .setRuleId(violation.ruleId())
                .setRuleType(violation.type().value())
                .setHard(violation.hard())
                .setEmployeeId(violation.employeeId().toString())
                .setShiftId(violation.shiftId().toString())
                .setMessage(violation.message())
                .build();
    }

    private static UUID uuid(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notAUuid) {
            throw new InvalidProposal(field + " must be a uuid.");
        }
    }

    private static Instant instant(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }
}
