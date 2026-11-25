package com.campusflow.notification;

/** Sanitized provider outcome: never contains a response body, address, API key or exception message. */
public record EmailSendOutcome(EmailSendResult result, String error, long retryAfterSeconds) {}
