import axios from 'axios';
import type {
  AssistantChatRequest,
  AssistantChatResponse,
  AssistantStatusDTO,
  MentorBriefRequest,
  MentorBriefResponseDTO,
} from 'app/shared/api/campusflow';

export const assistantApi = {
  status: async (projectId: number, signal?: AbortSignal): Promise<AssistantStatusDTO> =>
    (await axios.get<AssistantStatusDTO>(`api/projects/${projectId}/assistant/status`, { signal })).data,
  chat: async (projectId: number, request: AssistantChatRequest, signal?: AbortSignal): Promise<AssistantChatResponse> =>
    (await axios.post<AssistantChatResponse>(`api/projects/${projectId}/assistant/chat`, request, { signal, timeout: 65000 })).data,
  mentorBrief: async (projectId: number, request: MentorBriefRequest, signal?: AbortSignal): Promise<MentorBriefResponseDTO> =>
    (await axios.post<MentorBriefResponseDTO>(`api/projects/${projectId}/assistant/mentor-brief`, request, { signal, timeout: 65000 }))
      .data,
};
