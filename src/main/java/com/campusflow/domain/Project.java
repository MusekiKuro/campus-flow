package com.campusflow.domain;

import com.campusflow.domain.enumeration.ProjectStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "cf_project")
public class Project extends SoftDeletedEntity {

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id", insertable = false, updatable = false)
    private Team team;

    @Column(name = "category_id", nullable = false)
    private Long categoryId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id", insertable = false, updatable = false)
    private Category category;

    @Column(name = "mentor_id")
    private Long mentorId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mentor_id", insertable = false, updatable = false)
    private User mentor;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, length = 10000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private ProjectStatus status;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "deadline", nullable = false)
    private LocalDate deadline;

    @Column(name = "last_submitted_at")
    private Instant lastSubmittedAt;

    @Column(name = "submission_number", nullable = false)
    private Integer submissionNumber;

    @Column(name = "problem_flag", nullable = false)
    private Boolean problemFlag;

    @Column(name = "problem_reason", length = 10000)
    private String problemReason;

    @Column(name = "problem_by_user_id")
    private Long problemByUserId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "problem_by_user_id", insertable = false, updatable = false)
    private User problemByUser;

    @Column(name = "problem_at")
    private Instant problemAt;

    public Long getTeamId() {
        return teamId;
    }

    public void setTeamId(Long teamId) {
        this.teamId = teamId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public Long getMentorId() {
        return mentorId;
    }

    public void setMentorId(Long mentorId) {
        this.mentorId = mentorId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public ProjectStatus getStatus() {
        return status;
    }

    public void setStatus(ProjectStatus status) {
        this.status = status;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getDeadline() {
        return deadline;
    }

    public void setDeadline(LocalDate deadline) {
        this.deadline = deadline;
    }

    public Instant getLastSubmittedAt() {
        return lastSubmittedAt;
    }

    public void setLastSubmittedAt(Instant lastSubmittedAt) {
        this.lastSubmittedAt = lastSubmittedAt;
    }

    public Integer getSubmissionNumber() {
        return submissionNumber;
    }

    public void setSubmissionNumber(Integer submissionNumber) {
        this.submissionNumber = submissionNumber;
    }

    public Boolean getProblemFlag() {
        return problemFlag;
    }

    public void setProblemFlag(Boolean problemFlag) {
        this.problemFlag = problemFlag;
    }

    public String getProblemReason() {
        return problemReason;
    }

    public void setProblemReason(String problemReason) {
        this.problemReason = problemReason;
    }

    public Long getProblemByUserId() {
        return problemByUserId;
    }

    public void setProblemByUserId(Long problemByUserId) {
        this.problemByUserId = problemByUserId;
    }

    public Instant getProblemAt() {
        return problemAt;
    }

    public void setProblemAt(Instant problemAt) {
        this.problemAt = problemAt;
    }

    public Team getTeam() {
        return team;
    }

    public Category getCategory() {
        return category;
    }

    public User getMentor() {
        return mentor;
    }

    public User getProblemByUser() {
        return problemByUser;
    }
}
