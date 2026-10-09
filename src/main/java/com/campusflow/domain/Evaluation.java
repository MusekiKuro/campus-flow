package com.campusflow.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

@Entity
@Table(name = "cf_evaluation")
public class Evaluation extends CampusFlowEntity {

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", insertable = false, updatable = false)
    private Project project;

    @Column(name = "mentor_id", nullable = false)
    private Long mentorId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mentor_id", insertable = false, updatable = false)
    private User mentor;

    @Column(name = "idea_score", nullable = false)
    private Integer ideaScore;

    @Column(name = "implementation_score", nullable = false)
    private Integer implementationScore;

    @Column(name = "task_score", nullable = false)
    private Integer taskScore;

    @Column(name = "technical_score", nullable = false)
    private Integer technicalScore;

    @Column(name = "presentation_score", nullable = false)
    private Integer presentationScore;

    @Column(name = "total_score", nullable = false)
    private Integer totalScore;

    @Column(name = "feedback", nullable = false, length = 10000)
    private String feedback;

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public Long getMentorId() {
        return mentorId;
    }

    public void setMentorId(Long mentorId) {
        this.mentorId = mentorId;
    }

    public Integer getIdeaScore() {
        return ideaScore;
    }

    public void setIdeaScore(Integer ideaScore) {
        this.ideaScore = ideaScore;
    }

    public Integer getImplementationScore() {
        return implementationScore;
    }

    public void setImplementationScore(Integer implementationScore) {
        this.implementationScore = implementationScore;
    }

    public Integer getTaskScore() {
        return taskScore;
    }

    public void setTaskScore(Integer taskScore) {
        this.taskScore = taskScore;
    }

    public Integer getTechnicalScore() {
        return technicalScore;
    }

    public void setTechnicalScore(Integer technicalScore) {
        this.technicalScore = technicalScore;
    }

    public Integer getPresentationScore() {
        return presentationScore;
    }

    public void setPresentationScore(Integer presentationScore) {
        this.presentationScore = presentationScore;
    }

    public Integer getTotalScore() {
        return totalScore;
    }

    public void setTotalScore(Integer totalScore) {
        this.totalScore = totalScore;
    }

    public String getFeedback() {
        return feedback;
    }

    public void setFeedback(String feedback) {
        this.feedback = feedback;
    }

    public Project getProject() {
        return project;
    }

    public User getMentor() {
        return mentor;
    }
}
