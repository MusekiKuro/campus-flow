package com.campusflow.domain.enumeration;

public enum GlobalRole {
    STUDENT,
    MENTOR,
    ADMIN,
    HEAD;

    /** Roles that see the whole department: the administrator and the read-only head of department. */
    public boolean isDepartmentViewer() {
        return this == ADMIN || this == HEAD;
    }
}
