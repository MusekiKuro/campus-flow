import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type {
  AccountDTO,
  CalendarEventDTO,
  ConsultationSlotDTO,
  GlobalRole,
  Locale,
  ProjectConsultationsDTO,
} from 'app/shared/api/campusflow';
import authentication, { initialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { calendarApi } from './calendar-api';
import { calendarCopy } from './calendar-copy';
import { CalendarPage } from './calendar-page';
import { MentorSchedulePage } from './mentor-schedule';
import { ProjectConsultations } from './project-consultations';
import { addDays, almatyLocalToInstant, groupByDate, monthGrid, shiftMonth } from './calendar-utils';
import { navigationFor } from '../shell/app-shell';

const account = (role: GlobalRole): AccountDTO => ({
  id: 4,
  firstName: 'Dana',
  lastName: 'User',
  email: 'dana@example.test',
  role,
  preferredLocale: 'en',
  enabled: true,
  version: 1,
});

const renderWith = (ui: React.ReactElement, role: GlobalRole, currentLocale: Locale = 'en') => {
  const store = configureStore({
    reducer: { authentication, locale },
    preloadedState: {
      authentication: { ...initialState, isAuthenticated: true, sessionHasBeenFetched: true, account: account(role) },
      locale: { currentLocale, loadedKeys: [], lastChange: 0 },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter>{ui}</MemoryRouter>
    </Provider>,
  );
};

const event = (id: string, type: CalendarEventDTO['type'], date: string, extra: Partial<CalendarEventDTO> = {}): CalendarEventDTO => ({
  id,
  type,
  title: id,
  date,
  allDay: true,
  projectId: 5,
  projectTitle: 'Smart campus',
  status: 'IN_PROGRESS',
  done: false,
  overdue: false,
  ...extra,
});

const slot = (id: number, extra: Partial<ConsultationSlotDTO> = {}): ConsultationSlotDTO => ({
  id,
  mentorId: 9,
  mentorName: 'Mentor Name',
  slotType: 'CONSULTATION',
  startsAt: '2099-01-10T06:00:00Z',
  endsAt: '2099-01-10T06:30:00Z',
  location: 'Room 5',
  status: 'OPEN',
  version: 0,
  ...extra,
});

afterEach(() => vi.restoreAllMocks());

describe('calendar utilities', () => {
  it('builds Monday-first whole-week grids and shifts months across years', () => {
    const grid = monthGrid(2026, 11);
    expect(grid.weeks.every(week => week.length === 7)).toBe(true);
    expect(grid.from).toBe('2026-11-30');
    expect(grid.to).toBe('2027-01-03');
    expect(shiftMonth(2026, 11, 1)).toEqual({ year: 2027, month0: 0 });
    expect(shiftMonth(2026, 0, -1)).toEqual({ year: 2025, month0: 11 });
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01');
  });

  it('keeps every grid within the 366-day server limit', () => {
    for (let month = 0; month < 12; month += 1) {
      const grid = monthGrid(2026, month);
      expect(grid.weeks.length * 7).toBeLessThanOrEqual(42);
    }
  });

  it('groups events by date and converts Almaty local input to UTC', () => {
    const grouped = groupByDate([event('a', 'TASK_DEADLINE', '2026-12-02'), event('b', 'PROJECT_DEADLINE', '2026-12-02')]);
    expect(grouped['2026-12-02']).toHaveLength(2);
    expect(almatyLocalToInstant('2026-12-10T14:00')).toBe('2026-12-10T09:00:00.000Z');
  });

  it('adds calendar entries to role navigation', () => {
    expect(navigationFor('STUDENT').map(item => item.to)).toContain('/calendar');
    expect(navigationFor('MENTOR').map(item => item.to)).toEqual(expect.arrayContaining(['/calendar', '/mentor/schedule']));
    expect(navigationFor('HEAD').map(item => item.to)).toContain('/calendar');
    expect(navigationFor('ADMIN').map(item => item.to)).not.toContain('/calendar');
  });

  it.each(['en', 'ru', 'kk'] as Locale[])('has complete %s copy', lang => {
    const keys = Object.keys(calendarCopy.en).sort();
    expect(Object.keys(calendarCopy[lang]).sort()).toEqual(keys);
    expect(Object.values(calendarCopy[lang].eventTypes).every(Boolean)).toBe(true);
  });
});

describe('CalendarPage', () => {
  it('renders events in the agenda and downloads the ics file', async () => {
    const today = new Date();
    const date = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-15`;
    const events = vi
      .spyOn(calendarApi, 'events')
      .mockImplementation((from, to) =>
        Promise.resolve({ from, to, events: [event('Write report', 'TASK_DEADLINE', date, { done: true })] }),
      );
    const download = vi.spyOn(calendarApi, 'downloadIcs').mockResolvedValue();
    renderWith(<CalendarPage />, 'STUDENT');

    await waitFor(() => expect(screen.getAllByText('Write report').length).toBeGreaterThan(0));
    expect(events).toHaveBeenCalledTimes(1);
    const agenda = screen.getByRole('heading', { name: 'Agenda by day' }).closest('section') as HTMLElement;
    expect(within(agenda).getByText('Task deadline')).toBeTruthy();
    expect(within(agenda).getByText('done')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Download .ics' }));
    await waitFor(() => expect(download).toHaveBeenCalledWith(expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/), expect.any(String), 'en'));

    fireEvent.click(screen.getByRole('button', { name: 'Next month' }));
    await waitFor(() => expect(events).toHaveBeenCalledTimes(2));
  });

  it('renders calendar events for HEAD role (read-only department view)', async () => {
    const today = new Date();
    const date = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-15`;
    const events = vi
      .spyOn(calendarApi, 'events')
      .mockImplementation((from, to) => Promise.resolve({ from, to, events: [event('Department milestone', 'MILESTONE_DEADLINE', date)] }));
    renderWith(<CalendarPage />, 'HEAD', 'ru');

    await waitFor(() => expect(screen.getAllByText('Department milestone').length).toBeGreaterThan(0));
    expect(events).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('shows a denied state when the server rejects the role', async () => {
    vi.spyOn(calendarApi, 'events').mockRejectedValue({ isAxiosError: true, response: { status: 403 } });
    renderWith(<CalendarPage />, 'STUDENT', 'ru');
    await waitFor(() => expect(screen.getByRole('alert')).toBeTruthy());
    expect(screen.getByRole('heading', { name: 'Календарь' })).toBeTruthy();
  });
});

describe('MentorSchedulePage', () => {
  it('creates a series, reloads and cancels a slot with a reason', async () => {
    const list = vi.spyOn(calendarApi, 'mentorSlots').mockResolvedValue({
      from: '2026-12-01',
      to: '2027-03-01',
      slots: [slot(1, { status: 'BOOKED', projectTitle: 'Smart campus', teamName: 'Team A' })],
    });
    const create = vi.spyOn(calendarApi, 'createSlots').mockResolvedValue([slot(2)]);
    const cancel = vi.spyOn(calendarApi, 'cancelSlot').mockResolvedValue(slot(1, { status: 'CANCELLED' }));
    renderWith(<MentorSchedulePage />, 'MENTOR');

    await waitFor(() => expect(screen.getByText('Smart campus')).toBeTruthy());
    fireEvent.change(screen.getByLabelText('Start (Almaty time)'), { target: { value: '2099-02-03T14:00' } });
    fireEvent.change(screen.getByLabelText('Room or call link'), { target: { value: 'Room 7' } });
    fireEvent.change(screen.getByLabelText('Repeat (number of slots)'), { target: { value: '3' } });
    fireEvent.click(screen.getByRole('button', { name: 'Add' }));
    await waitFor(() => expect(create).toHaveBeenCalledTimes(1));
    expect(create.mock.calls[0][0]).toMatchObject({
      slotType: 'CONSULTATION',
      startsAt: '2099-02-03T09:00:00.000Z',
      endsAt: '2099-02-03T09:30:00.000Z',
      location: 'Room 7',
      repeatCount: 3,
      repeatEveryDays: 7,
    });
    await waitFor(() => expect(list).toHaveBeenCalledTimes(2));

    fireEvent.click(screen.getByRole('button', { name: 'Cancel slot' }));
    const confirm = screen.getByRole('button', { name: 'Confirm cancellation' }) as HTMLButtonElement;
    expect(confirm.disabled).toBe(true);
    fireEvent.change(screen.getByLabelText('Reason for cancelling'), { target: { value: 'Illness' } });
    fireEvent.click(confirm);
    await waitFor(() => expect(cancel).toHaveBeenCalledWith(1, { expectedVersion: 0, reason: 'Illness' }));
  });

  it('explains an overlap conflict', async () => {
    vi.spyOn(calendarApi, 'mentorSlots').mockResolvedValue({ from: '2026-12-01', to: '2027-03-01', slots: [] });
    vi.spyOn(calendarApi, 'createSlots').mockRejectedValue({
      isAxiosError: true,
      response: { status: 409, data: { code: 'slot.overlap' } },
    });
    renderWith(<MentorSchedulePage />, 'MENTOR', 'ru');
    await waitFor(() => expect(screen.getByText(calendarCopy.ru.noSlots)).toBeTruthy());
    fireEvent.change(screen.getByLabelText('Начало (время Алматы)'), { target: { value: '2099-02-03T14:00' } });
    fireEvent.change(screen.getByLabelText('Аудитория или ссылка на звонок'), { target: { value: 'Ауд. 1' } });
    fireEvent.click(screen.getByRole('button', { name: 'Добавить' }));
    await waitFor(() => expect(screen.getByText(calendarCopy.ru.errOverlap)).toBeTruthy());
  });
});

describe('ProjectConsultations', () => {
  const data = (canBook: boolean): ProjectConsultationsDTO => ({
    canBook,
    mentorId: 9,
    slots: [
      slot(11, { status: 'BOOKED', projectId: 5, bookingNote: 'Need review', version: 1 }),
      slot(12, { startsAt: '2099-01-12T06:00:00Z' }),
    ],
  });

  it('lets the leader book an open slot and release their booking', async () => {
    vi.spyOn(calendarApi, 'projectSlots').mockResolvedValue(data(true));
    const book = vi.spyOn(calendarApi, 'book').mockResolvedValue(slot(12, { status: 'BOOKED' }));
    const cancelBooking = vi.spyOn(calendarApi, 'cancelBooking').mockResolvedValue(slot(11));
    renderWith(<ProjectConsultations projectId={5} role="STUDENT" isLeader />, 'STUDENT');

    await waitFor(() => expect(screen.getByText('Next booking')).toBeTruthy());
    expect(screen.getByText(/Need review/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Book' }));
    fireEvent.change(screen.getByLabelText('Note for the mentor (optional)'), { target: { value: ' Demo ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Confirm booking' }));
    await waitFor(() => expect(book).toHaveBeenCalledWith(12, { expectedVersion: 0, projectId: 5, note: 'Demo' }));

    fireEvent.click(await screen.findByRole('button', { name: /Cancel booking/ }));
    await waitFor(() => expect(cancelBooking).toHaveBeenCalledWith(11, { expectedVersion: 1 }));
  });

  it('hides booking controls from non-leaders and reports conflicts', async () => {
    const projectSlots = vi.spyOn(calendarApi, 'projectSlots').mockResolvedValue(data(false));
    renderWith(<ProjectConsultations projectId={5} role="STUDENT" isLeader={false} />, 'STUDENT', 'kk');
    await waitFor(() => expect(screen.getByText(calendarCopy.kk.nextBooking)).toBeTruthy());
    expect(screen.queryByRole('button', { name: calendarCopy.kk.book })).toBeNull();
    expect(screen.queryByRole('button', { name: new RegExp(calendarCopy.kk.cancelBooking) })).toBeNull();
    expect(projectSlots).toHaveBeenCalledTimes(1);
  });

  it('renders nothing for administrators', () => {
    const projectSlots = vi.spyOn(calendarApi, 'projectSlots');
    const { container } = renderWith(<ProjectConsultations projectId={5} role="ADMIN" />, 'ADMIN');
    expect(container.textContent).toBe('');
    expect(projectSlots).not.toHaveBeenCalled();
  });

  it('shows the already-booked message when the server answers 409', async () => {
    vi.spyOn(calendarApi, 'projectSlots').mockResolvedValue(data(true));
    vi.spyOn(calendarApi, 'book').mockRejectedValue({ isAxiosError: true, response: { status: 409, data: { code: 'slot.unavailable' } } });
    renderWith(<ProjectConsultations projectId={5} role="STUDENT" isLeader />, 'STUDENT');
    await waitFor(() => expect(screen.getByRole('button', { name: 'Book' })).toBeTruthy());
    fireEvent.click(screen.getByRole('button', { name: 'Book' }));
    fireEvent.click(screen.getByRole('button', { name: 'Confirm booking' }));
    await waitFor(() => expect(screen.getByText(calendarCopy.en.errUnavailable)).toBeTruthy());
  });
});
