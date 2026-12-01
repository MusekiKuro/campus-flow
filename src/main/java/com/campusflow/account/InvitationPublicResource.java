package com.campusflow.account;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Public token preview. The token travels in a header so it never lands in URLs or access logs. */
@RestController
@RequestMapping("/api/auth/invitation")
public class InvitationPublicResource {

    static final String HEADER = "X-Invitation-Token";
    private final InvitationService invitations;

    public InvitationPublicResource(InvitationService invitations) {
        this.invitations = invitations;
    }

    @GetMapping
    public ResponseEntity<InvitationPreviewDTO> preview(@RequestHeader(value = HEADER, required = false) String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(invitations.preview(token));
    }
}
