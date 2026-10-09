package com.campusflow.access;

import com.campusflow.domain.Project;
import com.campusflow.domain.Task;
import com.campusflow.domain.enumeration.GlobalRole;
import com.campusflow.domain.enumeration.ProjectStatus;
import com.campusflow.repository.TaskRepository;
import com.campusflow.shared.ApiException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ContentAccessPolicy {

    private final ProjectAccessPolicy projects;
    private final TaskRepository tasks;

    public ContentAccessPolicy(ProjectAccessPolicy projects, TaskRepository tasks) {
        this.projects = projects;
        this.tasks = tasks;
    }

    @Transactional(readOnly = true)
    public Project require(Actor actor, ContentTarget target, ContentAction action) {
        Project project = projects.requireRead(actor, target.projectId());
        if (target.taskId() != null) {
            Task task = tasks.findById(target.taskId()).orElseThrow(ApiException::notFound);
            if (task.getDeletedAt() != null || !task.getProjectId().equals(target.projectId())) throw ApiException.notFound();
        }

        if (action == ContentAction.READ) return project;
        if (project.getStatus() == ProjectStatus.COMPLETED) throw ApiException.forbidden();

        boolean review = project.getStatus() == ProjectStatus.REVIEW;
        switch (action) {
            case UPLOAD_FILE, DELETE_FILE -> {
                if (review) throw ApiException.forbidden();
            }
            case CREATE_COMMENT, EDIT_COMMENT -> {
                if (review && actor.role() == GlobalRole.ADMIN) throw ApiException.forbidden();
            }
            case MODERATE_COMMENT -> {
                if (actor.role() != GlobalRole.ADMIN || review) throw ApiException.forbidden();
            }
            case CREATE_FEEDBACK -> {
                if (actor.role() != GlobalRole.MENTOR || !Long.valueOf(actor.userId()).equals(project.getMentorId())) {
                    throw ApiException.forbidden();
                }
            }
            default -> throw ApiException.forbidden();
        }
        return project;
    }
}
