import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { ConsultationSlotDTO, GlobalRole, Locale, ProjectConsultationsDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { calendarApi } from './calendar-api';
import { calendarCopy, slotErrorMessage } from './calendar-copy';
import { formatDateTime, problemCode } from './calendar-utils';
import './calendar.scss';

/** Nearest booking and slot booking for a project; only the project leader can book or release. */
export const ProjectConsultations = ({
  projectId,
  role,
  isLeader = false,
}: {
  projectId: number;
  role?: GlobalRole;
  isLeader?: boolean;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const t = calendarCopy[locale];
  const enabled = role === 'STUDENT' || role === 'MENTOR';
  const session = useTeamSession(accountId, projectId);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const [data, setData] = useState<ProjectConsultationsDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${projectId}:${retry}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';
  const [booking, setBooking] = useState<number>();
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();

  const load = useCallback(() => {
    abortRef.current?.abort();
    if (!enabled || !accountId) return;
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    calendarApi
      .projectSlots(projectId, controller.signal)
      .then(result => {
        if (!current() || controller.signal.aborted) return;
        setData(result && Array.isArray(result.slots) ? result : undefined);
        setLoadedKey(requestKey);
        setState(result && Array.isArray(result.slots) ? 'ready' : 'denied');
      })
      .catch(failure => {
        if (!current() || controller.signal.aborted) return;
        setData(undefined);
        setLoadedKey(requestKey);
        setState(requestState(failure));
      });
  }, [enabled, accountId, projectId, requestKey]);

  useEffect(() => {
    load();
    return () => abortRef.current?.abort();
  }, [load]);

  if (!enabled) return null;

  const run = async (action: () => Promise<unknown>) => {
    if (busy) return;
    setBusy(true);
    setError(undefined);
    try {
      await action();
      setBooking(undefined);
      setNote('');
      setRetry(value => value + 1);
    } catch (failure) {
      setError(slotErrorMessage(t, problemCode(failure)));
      setRetry(value => value + 1);
    } finally {
      setBusy(false);
    }
  };

  const mine = (data?.slots ?? []).filter(slot => slot.status === 'BOOKED' && slot.projectId === projectId);
  const open = (data?.slots ?? []).filter(slot => slot.status === 'OPEN');
  const next = mine[0];
  const slotLine = (slot: ConsultationSlotDTO) => (
    <>
      <time dateTime={slot.startsAt}>{formatDateTime(slot.startsAt, locale)}</time> · {t.slotTypes[slot.slotType]} · {slot.location}
    </>
  );

  return (
    <section className="cf-consultations" aria-labelledby={`cf-consultations-${projectId}`}>
      <h3 id={`cf-consultations-${projectId}`}>{t.panelTitle}</h3>
      <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />
      {visibleState === 'ready' && data && (
        <>
          <div className="cf-consultations-next">
            <h4>{t.nextBooking}</h4>
            {next ? (
              <p>
                {slotLine(next)}
                {next.mentorName && (
                  <span className="cf-calendar-project">
                    {t.mentor}: {next.mentorName}
                  </span>
                )}
                {next.bookingNote && (
                  <span className="cf-calendar-project">
                    {t.note}: {next.bookingNote}
                  </span>
                )}
              </p>
            ) : (
              <p className="cf-calendar-empty">{t.noBooking}</p>
            )}
            {mine.map(slot =>
              role === 'STUDENT' && isLeader ? (
                <button
                  key={slot.id}
                  type="button"
                  className="cf-link-button"
                  disabled={busy}
                  onClick={() => void run(() => calendarApi.cancelBooking(slot.id, { expectedVersion: slot.version }))}
                >
                  {t.cancelBooking} · {formatDateTime(slot.startsAt, locale)}
                </button>
              ) : null,
            )}
          </div>

          {data.mentorId === undefined ? (
            <p className="cf-calendar-empty">{t.noMentor}</p>
          ) : (
            <div className="cf-consultations-open">
              <h4>{t.openSlots}</h4>
              {open.length === 0 ? (
                <p className="cf-calendar-empty">{t.noOpenSlots}</p>
              ) : (
                <ul>
                  {open.map(slot => (
                    <li key={slot.id}>
                      <span>{slotLine(slot)}</span>
                      {data.canBook && booking !== slot.id && (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => {
                            setBooking(slot.id);
                            setNote('');
                          }}
                        >
                          {t.book}
                        </button>
                      )}
                      {data.canBook && booking === slot.id && (
                        <span className="cf-consultations-book">
                          <label>
                            {t.bookNote}
                            <input type="text" maxLength={1000} value={note} onChange={event => setNote(event.target.value)} />
                          </label>
                          <button
                            type="button"
                            disabled={busy}
                            onClick={() =>
                              void run(() =>
                                calendarApi.book(slot.id, {
                                  expectedVersion: slot.version,
                                  projectId,
                                  ...(note.trim() ? { note: note.trim() } : {}),
                                }),
                              )
                            }
                          >
                            {t.bookConfirm}
                          </button>
                        </span>
                      )}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </>
      )}
      {error && (
        <p role="alert" className="cf-calendar-error">
          {error}
        </p>
      )}
    </section>
  );
};
