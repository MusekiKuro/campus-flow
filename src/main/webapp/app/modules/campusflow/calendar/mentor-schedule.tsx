import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { ConsultationSlotDTO, ConsultationSlotType, Locale } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { calendarApi } from './calendar-api';
import { calendarCopy, slotErrorMessage } from './calendar-copy';
import { addDays, addMinutes, almatyLocalToInstant, formatDateTime, problemCode, todayAlmaty } from './calendar-utils';
import './calendar.scss';

const durations = [15, 20, 30, 45, 60, 90];
const horizonDays = 90;

export const MentorSchedulePage = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const t = calendarCopy[locale];
  const session = useTeamSession(accountId, -401);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const [slots, setSlots] = useState<ConsultationSlotDTO[]>([]);
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${retry}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';

  const [slotType, setSlotType] = useState<ConsultationSlotType>('CONSULTATION');
  const [start, setStart] = useState('');
  const [duration, setDuration] = useState(30);
  const [location, setLocation] = useState('');
  const [repeatCount, setRepeatCount] = useState(1);
  const [repeatEvery, setRepeatEvery] = useState(7);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ kind: 'ok' | 'error'; text: string }>();
  const [cancelling, setCancelling] = useState<number>();
  const [reason, setReason] = useState('');

  const load = useCallback(() => {
    abortRef.current?.abort();
    if (!accountId || role !== 'MENTOR') {
      setSlots([]);
      setLoadedKey(requestKey);
      setState('denied');
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    const today = todayAlmaty();
    setState('loading');
    calendarApi
      .mentorSlots(today, addDays(today, horizonDays), controller.signal)
      .then(result => {
        if (!current() || controller.signal.aborted) return;
        setSlots(Array.isArray(result?.slots) ? result.slots : []);
        setLoadedKey(requestKey);
        setState('ready');
      })
      .catch(error => {
        if (!current() || controller.signal.aborted) return;
        setSlots([]);
        setLoadedKey(requestKey);
        setState(requestState(error));
      });
  }, [accountId, role, requestKey]);

  useEffect(() => {
    load();
    return () => abortRef.current?.abort();
  }, [load]);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busy || !start || !location.trim()) return;
    setBusy(true);
    setMessage(undefined);
    const startsAt = almatyLocalToInstant(start);
    try {
      await calendarApi.createSlots({
        slotType,
        startsAt,
        endsAt: addMinutes(startsAt, duration),
        location: location.trim(),
        ...(repeatCount > 1 ? { repeatCount, repeatEveryDays: repeatEvery } : {}),
      });
      setMessage({ kind: 'ok', text: t.created });
      setRetry(value => value + 1);
    } catch (error) {
      setMessage({ kind: 'error', text: slotErrorMessage(t, problemCode(error)) });
    } finally {
      setBusy(false);
    }
  };

  const confirmCancel = async (slot: ConsultationSlotDTO) => {
    if (busy || !reason.trim()) return;
    setBusy(true);
    setMessage(undefined);
    try {
      await calendarApi.cancelSlot(slot.id, { expectedVersion: slot.version, reason: reason.trim() });
      setCancelling(undefined);
      setReason('');
      setRetry(value => value + 1);
    } catch (error) {
      setMessage({ kind: 'error', text: slotErrorMessage(t, problemCode(error)) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="cf-page cf-calendar cf-schedule" aria-labelledby="cf-schedule-heading">
      <header className="cf-calendar-head">
        <div>
          <h1 id="cf-schedule-heading">
            <CfIcon name="calendar" size={28} />
            {t.scheduleTitle}
          </h1>
          <p className="cf-calendar-subtitle">{t.scheduleSubtitle}</p>
        </div>
      </header>

      <form className="cf-schedule-form" onSubmit={event => void submit(event)} aria-labelledby="cf-schedule-create">
        <h2 id="cf-schedule-create">{t.createHeading}</h2>
        <label>
          {t.fieldType}
          <select value={slotType} onChange={event => setSlotType(event.target.value === 'PREDEFENSE' ? 'PREDEFENSE' : 'CONSULTATION')}>
            <option value="CONSULTATION">{t.slotTypes.CONSULTATION}</option>
            <option value="PREDEFENSE">{t.slotTypes.PREDEFENSE}</option>
          </select>
        </label>
        <label>
          {t.fieldStart}
          <input type="datetime-local" required value={start} onChange={event => setStart(event.target.value)} />
        </label>
        <label>
          {t.fieldDuration}
          <select value={duration} onChange={event => setDuration(Number(event.target.value))}>
            {durations.map(value => (
              <option key={value} value={value}>
                {value} {t.minutes}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t.fieldLocation}
          <input
            type="text"
            required
            maxLength={300}
            placeholder={t.fieldLocationHint}
            value={location}
            onChange={event => setLocation(event.target.value)}
          />
        </label>
        <label>
          {t.fieldRepeat}
          <input
            type="number"
            min={1}
            max={20}
            value={repeatCount}
            onChange={event => setRepeatCount(Math.min(20, Math.max(1, Number(event.target.value) || 1)))}
          />
        </label>
        {repeatCount > 1 && (
          <label>
            {t.fieldRepeatEvery}
            <input
              type="number"
              min={1}
              max={31}
              value={repeatEvery}
              onChange={event => setRepeatEvery(Math.min(31, Math.max(1, Number(event.target.value) || 7)))}
            />
          </label>
        )}
        <button type="submit" disabled={busy || !start || !location.trim()}>
          {busy ? t.creating : t.create}
        </button>
      </form>
      {message && (
        <p
          role={message.kind === 'error' ? 'alert' : 'status'}
          className={message.kind === 'error' ? 'cf-calendar-error' : 'cf-calendar-ok'}
        >
          {message.text}
        </p>
      )}

      <section aria-labelledby="cf-schedule-list">
        <h2 id="cf-schedule-list">{t.slotsHeading}</h2>
        <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />
        {visibleState === 'ready' && slots.length === 0 && <p className="cf-calendar-empty">{t.noSlots}</p>}
        {visibleState === 'ready' && slots.length > 0 && (
          <div className="cf-calendar-table-wrap">
            <table className="cf-calendar-table">
              <thead>
                <tr>
                  <th scope="col">{t.time}</th>
                  <th scope="col">{t.type}</th>
                  <th scope="col">{t.location}</th>
                  <th scope="col">{t.status}</th>
                  <th scope="col">{t.booking}</th>
                  <th scope="col">{t.actions}</th>
                </tr>
              </thead>
              <tbody>
                {slots.map(slot => {
                  const canCancel = slot.status !== 'CANCELLED' && new Date(slot.startsAt).getTime() > Date.now();
                  return (
                    <tr key={slot.id} className={`is-${slot.status.toLowerCase()}`}>
                      <td>
                        <time dateTime={slot.startsAt}>{formatDateTime(slot.startsAt, locale)}</time>
                      </td>
                      <td>{t.slotTypes[slot.slotType]}</td>
                      <td>{slot.location}</td>
                      <td>{t.slotStatuses[slot.status]}</td>
                      <td>
                        {slot.status === 'BOOKED' && (
                          <>
                            <strong>{slot.projectTitle}</strong>
                            <span className="cf-calendar-project">
                              {slot.teamName}
                              {slot.bookedByName ? ` · ${slot.bookedByName}` : ''}
                            </span>
                            {slot.bookingNote && (
                              <span className="cf-calendar-project">
                                {t.note}: {slot.bookingNote}
                              </span>
                            )}
                          </>
                        )}
                        {slot.status === 'CANCELLED' && slot.cancelReason && (
                          <span className="cf-calendar-project">
                            {t.cancelledReason}: {slot.cancelReason}
                          </span>
                        )}
                      </td>
                      <td>
                        {canCancel && cancelling !== slot.id && (
                          <button
                            type="button"
                            className="cf-link-button"
                            onClick={() => {
                              setCancelling(slot.id);
                              setReason('');
                            }}
                          >
                            {t.cancelSlot}
                          </button>
                        )}
                        {canCancel && cancelling === slot.id && (
                          <div className="cf-schedule-cancel">
                            <label>
                              {t.cancelReason}
                              <input type="text" maxLength={1000} value={reason} onChange={event => setReason(event.target.value)} />
                            </label>
                            <button type="button" disabled={busy || !reason.trim()} onClick={() => void confirmCancel(slot)}>
                              {t.cancelConfirm}
                            </button>
                            <button type="button" className="cf-link-button" onClick={() => setCancelling(undefined)}>
                              {t.cancelAbort}
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </section>
  );
};
