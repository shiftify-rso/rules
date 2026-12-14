package org.shiftify.rules.validation.domain;

import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The complete proposed assignment set of one schedule; days and weeks are local to {@code zone}. */
public record Proposal(ZoneId zone, List<ProposedShift> shifts, List<ProposedAssignment> assignments) {

    public Proposal {
        shifts = List.copyOf(shifts);
        assignments = List.copyOf(assignments);
        var byId = new HashMap<UUID, ProposedShift>();
        for (var shift : shifts) {
            if (!shift.start().isBefore(shift.end())) {
                throw new InvalidProposal("Shift " + shift.id() + " must end after it starts.");
            }
            if (byId.put(shift.id(), shift) != null) {
                throw new InvalidProposal("Shift " + shift.id() + " appears twice.");
            }
        }
        for (var assignment : assignments) {
            if (!byId.containsKey(assignment.shiftId())) {
                throw new InvalidProposal("An assignment refers to shift " + assignment.shiftId() + ", which is not in the request.");
            }
        }
    }

    public Map<UUID, ProposedShift> shiftsById() {
        var byId = new HashMap<UUID, ProposedShift>();
        shifts.forEach(shift -> byId.put(shift.id(), shift));
        return byId;
    }

    public List<UUID> employeeIds() {
        return assignments.stream().map(ProposedAssignment::employeeId).distinct().toList();
    }
}
