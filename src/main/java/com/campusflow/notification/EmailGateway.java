package com.campusflow.notification;

import java.time.Duration;

public interface EmailGateway {

    EmailSendResult send(EmailMessage message, String idempotencyKey);

    Duration idempotencyWindow();

    default Duration requestTimeout() {
        return Duration.ofSeconds(3);
    }
}
