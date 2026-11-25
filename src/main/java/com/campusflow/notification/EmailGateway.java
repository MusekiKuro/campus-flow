package com.campusflow.notification;

import java.time.Duration;

public interface EmailGateway {
    EmailSendResult send(EmailMessage message, String idempotencyKey);

    default EmailSendOutcome sendOutcome(EmailMessage message, String idempotencyKey) {
        return new EmailSendOutcome(send(message, idempotencyKey), null, 0);
    }

    /** Persisted before network I/O; changing identity must never resend an existing envelope. */
    default String deliveryIdentity() {
        return "local-fake-v1";
    }

    /** Pure preparation only: fingerprint the exact wire payload without making a network request. */
    default String deliveryIdentity(String immutableEnvelope) {
        return deliveryIdentity();
    }

    default boolean requiresBoundEnvelope() {
        return false;
    }

    Duration idempotencyWindow();

    default Duration requestTimeout() {
        return Duration.ofSeconds(3);
    }
}
