package com.campusflow.domain;

import com.campusflow.domain.enumeration.ProjectEventType;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "cf_project_history")
public class ProjectHistory extends CampusFlowEntity {

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", insertable = false, updatable = false)
    private Project project;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private ProjectEventType eventType;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", insertable = false, updatable = false)
    private User actor;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status")
    private ProjectStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status")
    private ProjectStatus newStatus;

    @Column(name = "reason", length = 10000)
    private String reason;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public ProjectEventType getEventType() {
        return eventType;
    }

    public void setEventType(ProjectEventType eventType) {
        this.eventType = eventType;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public ProjectStatus getPreviousStatus() {
        return previousStatus;
    }

    public void setPreviousStatus(ProjectStatus previousStatus) {
        this.previousStatus = previousStatus;
    }

    public ProjectStatus getNewStatus() {
        return newStatus;
    }

    public void setNewStatus(ProjectStatus newStatus) {
        this.newStatus = newStatus;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public Project getProject() {
        return project;
    }

    public User getActor() {
        return actor;
    }
}
