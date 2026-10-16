package com.campusflow.team;

import com.campusflow.account.SessionGuard;
import com.campusflow.domain.enumeration.MembershipRequestStatus;
import com.campusflow.shared.VersionedRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/membership-requests")
public class MembershipRequestResource {
    private final MembershipRequestService requests;
    private final SessionGuard guard;

    public MembershipRequestResource(MembershipRequestService requests, SessionGuard guard) {
        this.requests = requests; this.guard = guard;
    }

    @GetMapping
    public List<MembershipRequestDTO> list(@RequestParam(required = false) MembershipRequestStatus status,
                                           @RequestParam(required = false) Long teamId) {
        return requests.list(guard.currentActor(), status, teamId);
    }

    @PostMapping("/{id}/decision")
    public MembershipRequestDTO decide(@PathVariable @Min(1) long id, @Valid @RequestBody MembershipDecisionRequest decision) {
        return requests.decide(guard.currentActor(), id, decision.decision(), decision.expectedVersion());
    }

    @PostMapping("/{id}/cancel")
    public MembershipRequestDTO cancel(@PathVariable @Min(1) long id, @Valid @RequestBody VersionedRequest request) {
        return requests.cancel(guard.currentActor(), id, request.expectedVersion());
    }
}
