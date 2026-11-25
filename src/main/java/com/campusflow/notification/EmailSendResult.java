package com.campusflow.notification;

public enum EmailSendResult {
    CONFIRMED,
    RETRYABLE,
    UNKNOWN,
    PERMANENT_FAILURE,
    RECONCILIATION_REQUIRED,
}
