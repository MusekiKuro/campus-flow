import axios from 'axios';
import type {
  PageTaskDTO,
  ReasonedTaskActionRequest,
  TaskActionRequest,
  TaskDTO,
  TaskDraft,
  TaskHistoryDTO,
  TaskFilter,
  TaskPriority,
  TaskStatus,
  TaskUpdateRequest,
} from 'app/shared/api/campusflow';

export type TaskFilters = { status?: TaskStatus; priority?: TaskPriority; assigneeId?: number };
export type MyTaskFilters = Pick<TaskFilter, 'teamId' | 'projectId' | 'status' | 'priority' | 'deadlineFrom' | 'deadlineTo'>;
export type TaskAction = 'start' | 'submit-review' | 'approve' | 'return' | 'reopen';

const pageSize = 20;

export const taskApi = {
  list: async (
    projectId: number,
    page: number,
    filters: TaskFilters = {},
    signal?: AbortSignal,
    sort = 'deadline,asc',
    size = pageSize,
  ): Promise<PageTaskDTO> =>
    (
      await axios.get<PageTaskDTO>('api/tasks', {
        params: { projectId, page, size, sort, ...filters },
        signal,
      })
    ).data,
  myTasks: async (
    page: number,
    filters: MyTaskFilters = {},
    size = pageSize,
    sort = 'deadline,asc',
    signal?: AbortSignal,
  ): Promise<PageTaskDTO> =>
    (
      await axios.get<PageTaskDTO>('api/my-tasks', {
        params: { page, size, sort, ...filters },
        signal,
      })
    ).data,
  leaderReviews: async (page: number, size = pageSize, sort = 'deadline,asc', signal?: AbortSignal): Promise<PageTaskDTO> =>
    (
      await axios.get<PageTaskDTO>('api/leader/task-reviews', {
        params: { page, size, sort },
        signal,
      })
    ).data,
  get: async (id: number, signal?: AbortSignal): Promise<TaskDTO> => (await axios.get<TaskDTO>(`api/tasks/${id}`, { signal })).data,
  history: async (id: number, signal?: AbortSignal): Promise<TaskHistoryDTO[]> =>
    (await axios.get<TaskHistoryDTO[]>(`api/tasks/${id}/history`, { signal })).data,
  create: async (draft: TaskDraft): Promise<TaskDTO> => (await axios.post<TaskDTO>('api/tasks', draft)).data,
  update: async (id: number, request: TaskUpdateRequest): Promise<TaskDTO> => (await axios.put<TaskDTO>(`api/tasks/${id}`, request)).data,
  assign: async (id: number, assigneeId: number, expectedVersion: number): Promise<TaskDTO> =>
    (await axios.put<TaskDTO>(`api/tasks/${id}/assignee`, { assigneeId, expectedVersion })).data,
  async remove(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/tasks/${id}`, { params: { expectedVersion } });
  },
  action: async (id: number, action: TaskAction, request: TaskActionRequest | ReasonedTaskActionRequest): Promise<TaskDTO> =>
    (await axios.post<TaskDTO>(`api/tasks/${id}/actions/${action}`, request)).data,
};
