package com.campusflow.task;

import com.campusflow.account.SessionGuard;
import com.campusflow.domain.enumeration.TaskPriority;
import com.campusflow.domain.enumeration.TaskStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class TaskResource {
    private final TaskService tasks;
    private final TaskQueryService queries;
    private final SessionGuard sessions;
    public TaskResource(TaskService tasks, TaskQueryService queries, SessionGuard sessions) {
        this.tasks = tasks;
        this.queries = queries;
        this.sessions = sessions;
    }

    @GetMapping("/api/tasks")
    PageTaskDTO list(@RequestParam @Min(1) long projectId,
                     @RequestParam(defaultValue = "0") @Min(0) int page,
                     @RequestParam(defaultValue = "20") @Min(1) int size,
                     @RequestParam(defaultValue = "id,asc") String sort,
                     @RequestParam(required = false) TaskStatus status,
                     @RequestParam(required = false) TaskPriority priority,
                     @RequestParam(required = false) @Min(1) Long assigneeId) {
        return tasks.list(sessions.currentActor(), projectId, page, size, sort, status, priority, assigneeId);
    }

    @GetMapping("/api/my-tasks")
    PageTaskDTO myTasks(@RequestParam(defaultValue = "0") @Min(0) int page,
                        @RequestParam(defaultValue = "20") @Min(1) int size,
                        @RequestParam(defaultValue = "id,asc") String sort,
                        @RequestParam(required = false) @Min(1) Long projectId,
                        @RequestParam(required = false) @Min(1) Long teamId,
                        @RequestParam(required = false) TaskStatus status,
                        @RequestParam(required = false) TaskPriority priority,
                        @RequestParam(required = false) LocalDate deadlineFrom,
                        @RequestParam(required = false) LocalDate deadlineTo) {
        return queries.myTasks(sessions.currentActor(), page, size, sort, projectId, teamId, status, priority,
            deadlineFrom, deadlineTo);
    }

    @GetMapping("/api/leader/task-reviews")
    PageTaskDTO leaderTaskReviews(@RequestParam(defaultValue = "0") @Min(0) int page,
                                  @RequestParam(defaultValue = "20") @Min(1) int size,
                                  @RequestParam(defaultValue = "id,asc") String sort) {
        return queries.leaderTaskReviews(sessions.currentActor(), page, size, sort);
    }
    @PostMapping("/api/tasks") @ResponseStatus(HttpStatus.CREATED)
    TaskDTO create(@Valid @RequestBody TaskDraft draft) { return tasks.create(sessions.currentActor(), draft); }
    @GetMapping("/api/tasks/{id}")
    TaskDTO get(@PathVariable @Min(1) long id) { return tasks.get(sessions.currentActor(), id); }
    @PutMapping("/api/tasks/{id}")
    TaskDTO update(@PathVariable @Min(1) long id, @Valid @RequestBody TaskUpdateRequest request) {
        return tasks.update(sessions.currentActor(), id, request);
    }
    @DeleteMapping("/api/tasks/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable @Min(1) long id, @RequestParam @Min(0) long expectedVersion) {
        tasks.delete(sessions.currentActor(), id, expectedVersion);
    }
    @PutMapping("/api/tasks/{taskId}/assignee")
    TaskDTO assignee(@PathVariable @Min(1) long taskId, @Valid @RequestBody TaskAssigneeRequest request) {
        return tasks.assign(sessions.currentActor(), taskId, request);
    }
    @PostMapping("/api/tasks/{taskId}/actions/start")
    TaskDTO start(@PathVariable @Min(1) long taskId, @Valid @RequestBody TaskActionRequest request) {
        return tasks.transition(sessions.currentActor(), taskId, TaskService.Action.START, request.expectedVersion(), request.reason());
    }
    @PostMapping("/api/tasks/{taskId}/actions/submit-review")
    TaskDTO submitReview(@PathVariable @Min(1) long taskId, @Valid @RequestBody TaskActionRequest request) {
        return tasks.transition(sessions.currentActor(), taskId, TaskService.Action.SUBMIT_REVIEW, request.expectedVersion(), request.reason());
    }
    @PostMapping("/api/tasks/{taskId}/actions/approve")
    TaskDTO approve(@PathVariable @Min(1) long taskId, @Valid @RequestBody TaskActionRequest request) {
        return tasks.transition(sessions.currentActor(), taskId, TaskService.Action.APPROVE, request.expectedVersion(), request.reason());
    }
    @PostMapping("/api/tasks/{taskId}/actions/return")
    TaskDTO returned(@PathVariable @Min(1) long taskId, @Valid @RequestBody ReasonedTaskActionRequest request) {
        return tasks.transition(sessions.currentActor(), taskId, TaskService.Action.RETURN, request.expectedVersion(), request.reason());
    }
    @PostMapping("/api/tasks/{taskId}/actions/reopen")
    TaskDTO reopen(@PathVariable @Min(1) long taskId, @Valid @RequestBody ReasonedTaskActionRequest request) {
        return tasks.transition(sessions.currentActor(), taskId, TaskService.Action.REOPEN, request.expectedVersion(), request.reason());
    }
    @GetMapping("/api/tasks/{taskId}/history")
    List<TaskHistoryDTO> history(@PathVariable @Min(1) long taskId) { return tasks.history(sessions.currentActor(), taskId); }
}
