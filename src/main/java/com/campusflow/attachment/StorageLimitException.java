package com.campusflow.attachment;

import java.io.IOException;

/** A rejected storage write; no attachment metadata has been committed. */
public final class StorageLimitException extends IOException {

    public enum Reason {
        QUOTA_EXCEEDED,
        FREE_SPACE_LOW,
        BUSY,
    }

    private final Reason reason;

    public StorageLimitException(Reason reason) {
        super("Attachment storage rejected the write: " + reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
