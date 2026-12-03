import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { CalendarEventDTO, Locale } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { calendarApi } from './calendar-api';
import { calendarCopy } from './calendar-copy';
import {
  dayHeading,
  eventLink,
  formatTime,
  groupByDate,
  monthGrid,
  monthTitle,
  shiftMonth,
  todayAlmaty,
  weekdayLabels,
} from './calendar-utils';
import './calendar.scss';

export const CalendarPage = () => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const role = useAppSelector(state => state.authentication.account.role);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const t = calendarCopy[locale];
  const session = useTeamSession(accountId, -400);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const today = todayAlmaty();
  const [cursor, setCursor] = useState(() => {
    const [year, month] = today.split('-').map(Number);
    return { year, month0: month - 1 };
  });
  const grid = useMemo(() => monthGrid(cursor.year, cursor.month0), [cursor]);
  const [events, setEvents] = useState<CalendarEventDTO[]>([]);
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const [exportBusy, setExportBusy] = useState(false);
  const [exportError, setExportError] = useState(false);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${grid.from}:${grid.to}:${retry}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';

  const load = useCallback(() => {
    abortRef.current?.abort();
    if (!accountId || (role !== 'STUDENT' && role !== 'MENTOR' && role !== 'HEAD')) {
      setEvents([]);
      setLoadedKey(requestKey);
      setState('denied');
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    calendarApi
      .events(grid.from, grid.to, controller.signal)
      .then(result => {
        if (!current() || controller.signal.aborted) return;
        const list = Array.isArray(result?.events) ? result.events : [];
        setEvents(list);
        setLoadedKey(requestKey);
        setState('ready');
      })
      .catch(error => {
        if (!current() || controller.signal.aborted) return;
        setEvents([]);
        setLoadedKey(requestKey);
        setState(requestState(error));
      });
  }, [accountId, role, grid.from, grid.to, requestKey]);

  useEffect(() => {
    load();
    return () => abortRef.current?.abort();
  }, [load]);

  const byDate = useMemo(() => groupByDate(events), [events]);
  const monthPrefix = `${cursor.year}-${String(cursor.month0 + 1).padStart(2, '0')}-`;
  const agendaDays = Object.keys(byDate)
    .filter(day => day.startsWith(monthPrefix))
    .sort();
  const weekdays = useMemo(() => weekdayLabels(locale), [locale]);

  const download = async () => {
    if (exportBusy) return;
    setExportBusy(true);
    setExportError(false);
    try {
      await calendarApi.downloadIcs(grid.from, grid.to, locale);
    } catch {
      setExportError(true);
    } finally {
      setExportBusy(false);
    }
  };

  const eventLabel = (event: CalendarEventDTO): string => `${event.startsAt ? `${formatTime(event.startsAt, locale)} ` : ''}${event.title}`;

  return (
    <section className="cf-page cf-calendar" aria-labelledby="cf-calendar-heading">
      <header className="cf-calendar-head">
        <div>
          <h1 id="cf-calendar-heading">
            <CfIcon name="calendar" size={28} />
            {t.title}
          </h1>
          <p className="cf-calendar-subtitle">{t.subtitle}</p>
        </div>
        <button
          type="button"
          className="cf-calendar-download"
          disabled={exportBusy || visibleState === 'denied'}
          onClick={() => void download()}
        >
          {exportBusy ? t.downloading : t.download}
        </button>
      </header>
      {exportError && (
        <p role="alert" className="cf-calendar-error">
          {t.downloadError}
        </p>
      )}

      <div className="cf-calendar-toolbar">
        <button type="button" aria-label={t.prev} onClick={() => setCursor(value => shiftMonth(value.year, value.month0, -1))}>
          <CfIcon name="chevron-left" size={18} />
        </button>
        <h2 aria-live="polite">{monthTitle(cursor.year, cursor.month0, locale)}</h2>
        <button type="button" aria-label={t.next} onClick={() => setCursor(value => shiftMonth(value.year, value.month0, 1))}>
          <CfIcon name="chevron-right" size={18} />
        </button>
        <button
          type="button"
          className="cf-calendar-today"
          onClick={() => {
            const [year, month] = today.split('-').map(Number);
            setCursor({ year, month0: month - 1 });
          }}
        >
          {t.today}
        </button>
      </div>

      <RequestState state={visibleState} retry={() => setRetry(value => value + 1)} />

      {visibleState === 'ready' && (
        <>
          <div className="cf-calendar-grid" role="grid" aria-label={t.gridLabel}>
            <div className="cf-calendar-weekdays" role="row">
              {weekdays.map(label => (
                <span key={label} role="columnheader">
                  {label}
                </span>
              ))}
            </div>
            {grid.weeks.map(week => (
              <div className="cf-calendar-week" role="row" key={week[0]}>
                {week.map(day => {
                  const inMonth = day.startsWith(monthPrefix);
                  const items = byDate[day] ?? [];
                  return (
                    <div
                      key={day}
                      role="gridcell"
                      className={`cf-calendar-cell${inMonth ? '' : ' is-outside'}${day === today ? ' is-today' : ''}`}
                      aria-label={dayHeading(day, locale)}
                    >
                      <span className="cf-calendar-day">{Number(day.slice(8))}</span>
                      <ul>
                        {items.slice(0, 3).map(event => (
                          <li key={event.id} className={`cf-calendar-chip is-${event.type.toLowerCase()}${event.done ? ' is-done' : ''}`}>
                            <Link to={eventLink(event)} title={`${t.eventTypes[event.type]}: ${event.title}`}>
                              {eventLabel(event)}
                            </Link>
                          </li>
                        ))}
                        {items.length > 3 && <li className="cf-calendar-more">+{items.length - 3}</li>}
                      </ul>
                    </div>
                  );
                })}
              </div>
            ))}
          </div>

          <section className="cf-calendar-agenda" aria-labelledby="cf-calendar-agenda-heading">
            <h2 id="cf-calendar-agenda-heading">{t.listHeading}</h2>
            {agendaDays.length === 0 ? (
              <p className="cf-calendar-empty">{t.noEvents}</p>
            ) : (
              agendaDays.map(day => (
                <div className="cf-calendar-agenda-day" key={day}>
                  <h3>{dayHeading(day, locale)}</h3>
                  <ul>
                    {byDate[day].map(event => (
                      <li key={event.id} className={`is-${event.type.toLowerCase()}${event.done ? ' is-done' : ''}`}>
                        <span className="cf-calendar-kind">{t.eventTypes[event.type]}</span>
                        <Link to={eventLink(event)}>{eventLabel(event)}</Link>
                        <span className="cf-calendar-project">{event.projectTitle}</span>
                        {event.location && <span className="cf-calendar-project">{event.location}</span>}
                        {event.done && <span className="cf-calendar-flag">{t.done}</span>}
                        {event.overdue && <span className="cf-calendar-flag is-overdue">{t.overdue}</span>}
                      </li>
                    ))}
                  </ul>
                </div>
              ))
            )}
          </section>
        </>
      )}
    </section>
  );
};
