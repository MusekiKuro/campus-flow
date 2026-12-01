import axios from 'axios';
import type {
  ApplyMilestoneTemplateRequest,
  Locale,
  MilestoneDTO,
  MilestoneTemplateDTO,
  MilestoneTemplateDraft,
  MilestoneTemplatePreviewDTO,
  MilestoneTemplateUpdateRequest,
} from 'app/shared/api/campusflow';

export const templateApi = {
  list: async (params: { categoryId?: number; active?: boolean } = {}, signal?: AbortSignal): Promise<MilestoneTemplateDTO[]> =>
    (await axios.get<MilestoneTemplateDTO[]>('api/milestone-templates', { params, signal })).data,
  create: async (draft: MilestoneTemplateDraft): Promise<MilestoneTemplateDTO> =>
    (await axios.post<MilestoneTemplateDTO>('api/milestone-templates', draft)).data,
  update: async (id: number, request: MilestoneTemplateUpdateRequest): Promise<MilestoneTemplateDTO> =>
    (await axios.put<MilestoneTemplateDTO>(`api/milestone-templates/${id}`, request)).data,
  async remove(id: number, expectedVersion: number): Promise<void> {
    await axios.delete(`api/milestone-templates/${id}`, { params: { expectedVersion } });
  },
  preview: async (projectId: number, templateId: number, locale: Locale, signal?: AbortSignal): Promise<MilestoneTemplatePreviewDTO> =>
    (
      await axios.get<MilestoneTemplatePreviewDTO>(`api/projects/${projectId}/milestones/template-preview`, {
        params: { templateId, locale },
        signal,
      })
    ).data,
  apply: async (projectId: number, request: ApplyMilestoneTemplateRequest): Promise<MilestoneDTO[]> =>
    (await axios.post<MilestoneDTO[]>(`api/projects/${projectId}/milestones/apply-template`, request)).data,
};

export const percentValid = (value: number): boolean => Number.isInteger(value) && value >= 1 && value <= 100;
