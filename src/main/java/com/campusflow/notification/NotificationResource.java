package com.campusflow.notification;

import com.campusflow.account.SessionGuard;
import com.campusflow.shared.VersionedRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationResource {

    private final NotificationService notifications;
    private final SessionGuard sessions;

    public NotificationResource(NotificationService notifications, SessionGuard sessions) {
        this.notifications = notifications;
        this.sessions = sessions;
    }

    @GetMapping("/api/notifications")
    public PageNotificationDTO list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                    @RequestParam(defaultValue = "false") boolean unreadOnly) {
        return notifications.list(sessions.currentActor(), page, size, unreadOnly);
    }

    @PostMapping("/api/notifications/{id}/read")
    public NotificationDTO markRead(@PathVariable @Min(1) long id, @Valid @RequestBody VersionedRequest request) {
        return notifications.markRead(sessions.currentActor(), id, request.expectedVersion());
    }
}
