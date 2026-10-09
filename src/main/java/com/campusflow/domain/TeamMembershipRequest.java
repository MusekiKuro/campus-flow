package com.campusflow.domain;

import com.campusflow.domain.enumeration.MembershipRequestKind;
import com.campusflow.domain.enumeration.MembershipRequestStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "cf_team_membership_request")
public class TeamMembershipRequest extends CampusFlowEntity {

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", insertable = false, updatable = false)
    private Team team;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", insertable = false, updatable = false)
    private User user;

    @Column(name = "initiated_by_user_id", nullable = false)
    private Long initiatedByUserId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "initiated_by_user_id", insertable = false, updatable = false)
    private User initiatedByUser;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private MembershipRequestKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private MembershipRequestStatus status;

    @Column(name = "decided_by_user_id")
    private Long decidedByUserId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by_user_id", insertable = false, updatable = false)
    private User decidedByUser;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_reason", length = 10000)
    private String decisionReason;

    public Long getTeamId() {
        return teamId;
    }

    public void setTeamId(Long teamId) {
        this.teamId = teamId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getInitiatedByUserId() {
        return initiatedByUserId;
    }

    public void setInitiatedByUserId(Long initiatedByUserId) {
        this.initiatedByUserId = initiatedByUserId;
    }

    public MembershipRequestKind getKind() {
        return kind;
    }

    public void setKind(MembershipRequestKind kind) {
        this.kind = kind;
    }

    public MembershipRequestStatus getStatus() {
        return status;
    }

    public void setStatus(MembershipRequestStatus status) {
        this.status = status;
    }

    public Long getDecidedByUserId() {
        return decidedByUserId;
    }

    public void setDecidedByUserId(Long decidedByUserId) {
        this.decidedByUserId = decidedByUserId;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public void setDecisionReason(String decisionReason) {
        this.decisionReason = decisionReason;
    }

    public Team getTeam() {
        return team;
    }

    public User getUser() {
        return user;
    }

    public User getInitiatedByUser() {
        return initiatedByUser;
    }

    public User getDecidedByUser() {
        return decidedByUser;
    }
}
