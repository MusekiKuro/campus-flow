import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { ContributionFlag, GlobalRole, Locale, ParticipantContributionDTO, ProjectContributionsDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatDate, formatNumber } from '../shared/locale';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';

const contributionCopy = {
  kk: {
    title: 'Команда қатысушыларының үлесі',
    subtitle: 'Қорытынды баға жобаға толық қойылады; кесте жеке үлесті көрсетеді.',
    totalDone: 'Жабылған тапсырмалар: {count}',
    participant: 'Қатысушы',
    role: 'Рөлі',
    tasks: 'Тапсырмалар (К/О/Т/Д)',
    overdue: 'Мерзімі өткен',
    returned: 'Қайтарылды',
    artifacts: 'Пікір / Файл',
    lastActivity: 'Соңғы белсенділік',
    flags: 'Назар аудару',
    leader: 'Көшбасшы',
    member: 'Қатысушы',
    inactive: 'Шыққан',
    noActivity: '—',
    empty: 'Қатысушылар бойынша деректер әлі жоқ.',
    loadError: 'Үлес аналитикасын жүктеу мүмкін болмады.',
    retry: 'Қайталау',
    loading: 'Жүктелуде…',
    flagZERO_ACTIVITY: 'Белсенділік жоқ',
    flagWORKLOAD_SKEW: 'Жүктеме ауытқуы',
  },
  ru: {
    title: 'Вклад участников команды',
    subtitle: 'Итоговая оценка ставится проекту целиком; таблица показывает личный вклад.',
    totalDone: 'Закрыто задач: {count}',
    participant: 'Участник',
    role: 'Роль',
    tasks: 'Задачи (О/Р/П/Г)',
    overdue: 'Просрочено',
    returned: 'Возвраты',
    artifacts: 'Комм. / Файлы',
    lastActivity: 'Последняя активность',
    flags: 'Индикаторы',
    leader: 'Лидер',
    member: 'Участник',
    inactive: 'Вышел',
    noActivity: '—',
    empty: 'Данных по участникам пока нет.',
    loadError: 'Не удалось загрузить аналитику вклада.',
    retry: 'Повторить',
    loading: 'Загрузка…',
    flagZERO_ACTIVITY: 'Нет активности',
    flagWORKLOAD_SKEW: 'Перекос нагрузки',
  },
  en: {
    title: 'Team member contributions',
    subtitle: 'Final grade applies to the whole project; this breakdown highlights individual activity.',
    totalDone: 'Completed tasks: {count}',
    participant: 'Participant',
    role: 'Role',
    tasks: 'Tasks (T/IP/R/D)',
    overdue: 'Overdue',
    returned: 'Returned',
    artifacts: 'Comments / Files',
    lastActivity: 'Last activity',
    flags: 'Signals',
    leader: 'Leader',
    member: 'Member',
    inactive: 'Left',
    noActivity: '—',
    empty: 'No participant contribution data yet.',
    loadError: 'Could not load team contribution analytics.',
    retry: 'Try again',
    loading: 'Loading…',
    flagZERO_ACTIVITY: 'Zero activity',
    flagWORKLOAD_SKEW: 'Workload skew',
  },
} as const;

const flagLabel = (flag: ContributionFlag, t: (typeof contributionCopy)[Locale]): string =>
  flag === 'ZERO_ACTIVITY' ? t.flagZERO_ACTIVITY : t.flagWORKLOAD_SKEW;

export const TeamContributionPanel = ({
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
  const session = useTeamSession(accountId, projectId);
  const sessionRef = useRef(session);
  sessionRef.current = session;

  const canView = role === 'MENTOR' || role === 'ADMIN' || role === 'HEAD' || (role === 'STUDENT' && isLeader);
  const [data, setData] = useState<ProjectContributionsDTO>();
  const [state, setState] = useState<State>('loading');
  const [loadedKey, setLoadedKey] = useState('');
  const [retry, setRetry] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);
  const requestKey = `${accountId}:${role}:${isLeader}:${projectId}:${retry}`;
  const visibleState = loadedKey === requestKey ? state : 'loading';
  const t = contributionCopy[locale];

  const load = useCallback(async () => {
    abortRef.current?.abort();
    if (!canView || !accountId) return;
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    try {
      const next = await projectApi.contributions(projectId, controller.signal);
      if (!current() || controller.signal.aborted) return;
      if (!next || !Array.isArray(next.participants)) {
        setData(undefined);
        setLoadedKey(requestKey);
        setState('denied');
        return;
      }
      setData(next);
      setLoadedKey(requestKey);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setData(undefined);
      setLoadedKey(requestKey);
      setState(requestState(error));
    }
  }, [accountId, canView, projectId, requestKey]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  if (!canView || visibleState === 'denied') return null;

  return (
    <section className="cf-contribution-panel" aria-labelledby={`cf-contributions-heading-${projectId}`}>
      <header className="cf-contribution-head">
        <div>
          <h3 id={`cf-contributions-heading-${projectId}`}>{t.title}</h3>
          <p className="cf-contribution-subtitle">{t.subtitle}</p>
        </div>
        {visibleState === 'ready' && data && (
          <span className="cf-contribution-total">{t.totalDone.replace('{count}', formatNumber(data.totalDoneTasks, locale))}</span>
        )}
      </header>

      {visibleState === 'loading' && <p className="cf-contribution-status">{t.loading}</p>}

      {visibleState !== 'ready' && visibleState !== 'loading' && (
        <p role="alert" className="cf-contribution-status">
          {t.loadError}{' '}
          <button type="button" onClick={() => setRetry(value => value + 1)}>
            {t.retry}
          </button>
        </p>
      )}

      {visibleState === 'ready' &&
        data &&
        Array.isArray(data.participants) &&
        (data.participants.length === 0 ? (
          <p className="cf-contribution-status">{t.empty}</p>
        ) : (
          <div className="cf-contribution-table-wrap">
            <table className="cf-contribution-table">
              <thead>
                <tr>
                  <th scope="col">{t.participant}</th>
                  <th scope="col">{t.role}</th>
                  <th scope="col">{t.tasks}</th>
                  <th scope="col">{t.overdue}</th>
                  <th scope="col">{t.returned}</th>
                  <th scope="col">{t.artifacts}</th>
                  <th scope="col">{t.lastActivity}</th>
                  <th scope="col">{t.flags}</th>
                </tr>
              </thead>
              <tbody>
                {data.participants.map((item: ParticipantContributionDTO) => {
                  const fullName = `${item.user.firstName} ${item.user.lastName}`.trim();
                  return (
                    <tr key={item.user.id}>
                      <td>
                        <span>{fullName}</span>
                        {!item.activeMember && <span className="cf-contrib-inactive"> ({t.inactive})</span>}
                      </td>
                      <td>{item.teamRole === 'LEADER' ? t.leader : t.member}</td>
                      <td>{`${item.todoCount} / ${item.inProgressCount} / ${item.reviewCount} / ${item.doneCount}`}</td>
                      <td>{formatNumber(item.overdueTaskCount, locale)}</td>
                      <td>{formatNumber(item.returnedFromReviewCount, locale)}</td>
                      <td>{`${formatNumber(item.commentCount, locale)} / ${formatNumber(item.attachmentCount, locale)}`}</td>
                      <td>{item.lastActivityAt ? formatDate(item.lastActivityAt, locale) : t.noActivity}</td>
                      <td>
                        <div className="cf-contrib-flags">
                          {item.flags.map(flag => (
                            <span key={flag} className={`cf-contrib-flag cf-contrib-flag-${flag.toLowerCase()}`}>
                              {flagLabel(flag, t)}
                            </span>
                          ))}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        ))}
    </section>
  );
};
