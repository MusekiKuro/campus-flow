import axios from 'axios';
import type {
  BookConsultationSlotRequest,
  CalendarEventsDTO,
  CancelConsultationBookingRequest,
  CancelConsultationSlotRequest,
  ConsultationSlotDTO,
  ConsultationSlotsPageDTO,
  CreateConsultationSlotsRequest,
  Locale,
  ProjectConsultationsDTO,
} from 'app/shared/api/campusflow';
import { downloadCsvExport } from '../shared/csv-export';

export const calendarApi = {
  events: async (from: string, to: string, signal?: AbortSignal): Promise<CalendarEventsDTO> =>
    (await axios.get<CalendarEventsDTO>('api/calendar/events', { params: { from, to }, signal })).data,
  /** Downloads the RFC 5545 export through the authenticated client. */
  downloadIcs: async (from: string, to: string, lang: Locale): Promise<void> =>
    downloadCsvExport('api/calendar/events.ics', { from, to, lang }, 'campusflow.ics'),
  mentorSlots: async (from: string, to: string, signal?: AbortSignal): Promise<ConsultationSlotsPageDTO> =>
    (await axios.get<ConsultationSlotsPageDTO>('api/consultation-slots', { params: { from, to }, signal })).data,
  createSlots: async (request: CreateConsultationSlotsRequest): Promise<ConsultationSlotDTO[]> =>
    (await axios.post<ConsultationSlotDTO[]>('api/consultation-slots', request)).data,
  cancelSlot: async (id: number, request: CancelConsultationSlotRequest): Promise<ConsultationSlotDTO> =>
    (await axios.post<ConsultationSlotDTO>(`api/consultation-slots/${id}/actions/cancel`, request)).data,
  projectSlots: async (projectId: number, signal?: AbortSignal): Promise<ProjectConsultationsDTO> =>
    (await axios.get<ProjectConsultationsDTO>(`api/projects/${projectId}/consultation-slots`, { signal })).data,
  book: async (id: number, request: BookConsultationSlotRequest): Promise<ConsultationSlotDTO> =>
    (await axios.post<ConsultationSlotDTO>(`api/consultation-slots/${id}/actions/book`, request)).data,
  cancelBooking: async (id: number, request: CancelConsultationBookingRequest): Promise<ConsultationSlotDTO> =>
    (await axios.post<ConsultationSlotDTO>(`api/consultation-slots/${id}/actions/cancel-booking`, request)).data,
};
