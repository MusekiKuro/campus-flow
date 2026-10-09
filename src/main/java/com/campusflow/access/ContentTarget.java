package com.campusflow.access;

public record ContentTarget(long projectId, Long taskId) {
    public ContentTarget {
        if (projectId <= 0 || (taskId != null && taskId <= 0)) throw new IllegalArgumentException("invalid content target");
    }
}
