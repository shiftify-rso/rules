package org.shiftify.rules.validation.grpc;

import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.shiftify.rules.RulesServiceTest;
import org.shiftify.rules.contracts.v1.Assignment;
import org.shiftify.rules.contracts.v1.RulesValidatorGrpc;
import org.shiftify.rules.contracts.v1.Shift;
import org.shiftify.rules.contracts.v1.ValidateRequest;
import org.shiftify.rules.contracts.v1.Violation;
import org.shiftify.rules.validation.domain.WeeklySlot;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ValidateGrpcTest extends RulesServiceTest {
    static final ZoneId ZONE = ZoneId.of("Europe/Ljubljana");
    final UUID ana = UUID.randomUUID();
    final UUID position = UUID.randomUUID();
    ManagedChannel channel;

    @BeforeEach
    void connect() {
        channel = ManagedChannelBuilder.forAddress("localhost", GRPC_PORT).usePlaintext().build();
        availability.down.set(false);
        availability.weeks.clear();
    }

    @AfterEach
    void disconnect() {
        channel.shutdownNow();
    }

    RulesValidatorGrpc.RulesValidatorBlockingStub as(String token) {
        var headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
        return RulesValidatorGrpc.newBlockingStub(channel).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(headers));
    }

    /** Ana works 10 h Monday to Friday of the week of 2026-12-14. */
    ValidateRequest fiftyHourWeek() {
        var request = ValidateRequest.newBuilder().setScheduleId(UUID.randomUUID().toString()).setTimeZone(ZONE.getId());
        for (int day = 14; day <= 18; day++) {
            var start = LocalDateTime.of(2026, 12, day, 8, 0).atZone(ZONE).toInstant();
            var shiftId = UUID.randomUUID().toString();
            request.addShifts(Shift.newBuilder().setShiftId(shiftId)
                    .setStartsAt(Timestamp.newBuilder().setSeconds(start.getEpochSecond()))
                    .setEndsAt(Timestamp.newBuilder().setSeconds(start.plusSeconds(10 * 3600).getEpochSecond())));
            request.addAssignments(Assignment.newBuilder().setEmployeeId(ana.toString()).setShiftId(shiftId)
                    .setPositionId(position.toString()));
        }
        return request.build();
    }

    @Test
    void defaultsApplyToAnOrganizationWithoutRules() {
        availability.weeks.put(ana, List.of(new WeeklySlot(DayOfWeek.MONDAY, 0, 1440, WeeklySlot.Kind.PREFER_NOT)));
        var violations = as(token("manager", org)).validate(fiftyHourWeek()).getViolationsList();
        assertThat(violations).extracting(Violation::getRuleId, Violation::getHard)
                .containsExactlyInAnyOrder(
                        tuple("default:max_hours_per_week", true),
                        tuple("default:respect_preferences", false));
        assertThat(availability.lastToken).isEqualTo(token("manager", org));
    }

    @Test
    void anOrganizationsRuleReplacesTheDefault() throws Exception {
        var rule = new HashMap<String, Object>(Map.of("type", "max_hours_per_week", "scope", "global", "hard", false,
                "weight", 2, "params", Map.of("hours", 50)));
        assertThat(send("POST", "/v1/rules", token("admin", org), rule).statusCode()).isEqualTo(201);
        assertThat(as(token("admin", org)).validate(fiftyHourWeek()).getViolationsList()).isEmpty();
        // Another organization still has the default.
        assertThat(as(token("admin", UUID.randomUUID())).validate(fiftyHourWeek()).getViolationsList()).hasSize(1);
    }

    @Test
    void unreadableAvailabilityIsUnavailableNotClean() {
        availability.down.set(true);
        assertThatThrownBy(() -> as(token("manager", org)).validate(fiftyHourWeek()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE));
    }

    @Test
    void callersAreChecked() {
        assertThatThrownBy(() -> RulesValidatorGrpc.newBlockingStub(channel).validate(fiftyHourWeek()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED));
        assertThatThrownBy(() -> as(token("employee", org)).validate(fiftyHourWeek()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
        assertThatThrownBy(() -> as("manager.").validate(fiftyHourWeek()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED));
    }

    @Test
    void malformedRequestsAreInvalidArgument() {
        var badZone = fiftyHourWeek().toBuilder().setTimeZone("Mars/Olympus").build();
        assertThatThrownBy(() -> as(token("manager", org)).validate(badZone))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
        var unknownShift = fiftyHourWeek().toBuilder().addAssignments(Assignment.newBuilder()
                .setEmployeeId(ana.toString()).setShiftId(UUID.randomUUID().toString()).setPositionId(position.toString())).build();
        assertThatThrownBy(() -> as(token("manager", org)).validate(unknownShift))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        error -> assertThat(error.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }
}
