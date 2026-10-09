package com.campusflow.domain;

import com.campusflow.domain.enumeration.TaskEventType;
import com.campusflow.domain.enumeration.TaskStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "cf_task_history")
public class TaskHistory extends CampusFlowEntity {

    @Column(name = "task_id", nullable = false)
    private Long taskId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", insertable = false, updatable = false)
    private Task task;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private TaskEventType eventType;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", insertable = false, updatable = false)
    private User actor;

    @Column(name = "previous_assignee_id")
    private Long previousAssigneeId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_assignee_id", insertable = false, updatable = false)
    private User previousAssignee;

    @Column(name = "new_assignee_id")
    private Long newAssigneeId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "new_assignee_id", insertable = false, updatable = false)
    private User newAssignee;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status")
    private TaskStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status")
    private TaskStatus newStatus;

    @Column(name = "reason", length = 10000)
    private String reason;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(Long taskId) {
        this.taskId = taskId;
    }

    public TaskEventType getEventType() {
        return eventType;
    }

    public void setEventType(TaskEventType eventType) {
        this.eventType = eventType;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public Long getPreviousAssigneeId() {
        return previousAssigneeId;
    }

    public void setPreviousAssigneeId(Long previousAssigneeId) {
        this.previousAssigneeId = previousAssigneeId;
    }

    public Long getNewAssigneeId() {
        return newAssigneeId;
    }

    public void setNewAssigneeId(Long newAssigneeId) {
        this.newAssigneeId = newAssigneeId;
    }

    public TaskStatus getPreviousStatus() {
        return previousStatus;
    }

    public void setPreviousStatus(TaskStatus previousStatus) {
        this.previousStatus = previousStatus;
    }

    public TaskStatus getNewStatus() {
        return newStatus;
    }

    public void setNewStatus(TaskStatus newStatus) {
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

    public Task getTask() {
        return task;
    }

    public User getActor() {
        return actor;
    }

    public User getPreviousAssignee() {
        return previousAssignee;
    }

    public User getNewAssignee() {
        return newAssignee;
    }
}
