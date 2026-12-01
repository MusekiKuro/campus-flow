package com.campusflow.account;

import com.campusflow.notification.InvitationEmailSender;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** ADMIN-only invitation management. The one-time link is returned only by create and resend. */
@RestController
@RequestMapping("/api/admin/invitations")
@PreAuthorize("hasAuthority('ROLE_ADMIN')")
public class InvitationResource {

    private final InvitationService invitations;
    private final InvitationEmailSender mailer;
    private final SessionGuard guard;

    public InvitationResource(InvitationService invitations, InvitationEmailSender mailer, SessionGuard guard) {
        this.invitations = invitations;
        this.mailer = mailer;
        this.guard = guard;
    }

    @PostMapping
    public ResponseEntity<InvitationIssuedDTO> create(@Valid @RequestBody InvitationCreateRequest request) {
        var issued = invitations.create(guard.currentActor(), request.email(), request.role(), request.preferredLocale());
        return ResponseEntity.status(HttpStatus.CREATED)
            .cacheControl(org.springframework.http.CacheControl.noStore())
            .body(publish(issued));
    }

    @PostMapping("/batch")
    public ResponseEntity<InvitationBatchResult> createBatch(@Valid @RequestBody InvitationBatchRequest request) {
        var result = invitations.createBatch(
            guard.currentActor(),
            request.emails(),
            request.role(),
            request.preferredLocale(),
            this::publish
        );
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(result);
    }

    @GetMapping
    public PageInvitationDTO list(
        @RequestParam(defaultValue = "0") @Min(0) int page,
        @RequestParam(defaultValue = "20") @Min(1) int size,
        @RequestParam(required = false) String status
    ) {
        return invitations.list(page, size, status);
    }

    @PostMapping("/{id}/revoke")
    public InvitationDTO revoke(@PathVariable long id) {
        return invitations.revoke(id);
    }

    @PostMapping("/{id}/resend")
    public ResponseEntity<InvitationIssuedDTO> resend(@PathVariable long id) {
        return ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.noStore())
            .body(publish(invitations.resend(id)));
    }

    private InvitationIssuedDTO publish(InvitationService.Issued issued) {
        InvitationDTO dto = issued.invitation();
        String link = invitations.link(issued.token());
        boolean sent = mailer.send(
            dto.email(),
            dto.preferredLocale(),
            link,
            invitations.ttlDays(),
            "invite:" + dto.id() + ":" + dto.version()
        );
        return new InvitationIssuedDTO(dto, link, sent);
    }
}
