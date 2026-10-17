import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, MilestoneDTO, ProjectDTO, ProjectSummaryDTO, TaskDTO, TaskStatus, UserSummaryDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatLocalDate, message } from '../shared/locale';
import { CfIcon } from '../shared/cf-icon';
import { useTeamSession } from '../teams/team-session';
import { taskApi } from '../tasks/task-api';
import { taskText, type TaskCopyKey } from '../tasks/task-copy';
import { milestoneApi } from '../milestones/milestone-api';
import { milestoneText, type MilestoneCopyKey } from '../milestones/milestone-copy';

const activeTaskStatuses: TaskStatus[] = ['TODO', 'IN_PROGRESS', 'REVIEW'];

const copy = {
  en: {
    allTasks: 'All tasks',
    nearby: 'Upcoming tasks',
    team: 'Team',
    members: 'Participants',
    tasksError: 'Tasks could not be loaded.',
    milestonesError: 'Milestones could not be loaded.',
    membersError: 'Participants could not be loaded.',
    loading: 'Loading…',
    noTasks: 'No upcoming tasks.',
    noMilestones: 'No milestones have been added.',
    noMembers: 'No current participants.',
    of: 'of',
    retry: 'Try again',
  },
  ru: {
    allTasks: 'Все задачи',
    nearby: 'Ближайшие задачи',
    team: 'Команда',
    members: 'Участники',
    tasksError: 'Не удалось загрузить задачи.',
    milestonesError: 'Не удалось загрузить этапы.',
    membersError: 'Не удалось загрузить участников.',
    loading: 'Загрузка…',
    noTasks: 'Нет предстоящих задач.',
    noMilestones: 'Этапы ещё не добавлены.',
    noMembers: 'Нет действующих участников.',
    of: 'из',
    retry: 'Повторить',
  },
  kk: {
    allTasks: 'Барлық тапсырмалар',
    nearby: 'Алдағы тапсырмалар',
    team: 'Команда',
    members: 'Қатысушылар',
    tasksError: 'Тапсырмалар жүктелмеді.',
    milestonesError: 'Кезеңдер жүктелмеді.',
    membersError: 'Қатысушылар жүктелмеді.',
    loading: 'Жүктелуде…',
    noTasks: 'Алдағы тапсырмалар жоқ.',
    noMilestones: 'Әлі кезең қосылмаған.',
    noMembers: 'Қазіргі қатысушылар жоқ.',
    of: 'ішінен',
    retry: 'Қайталау',
  },
} as const;

type Read<T> = { key: string; state: State; data?: T };
const initialRead = <T,>(): Read<T> => ({ key: '', state: 'loading' });

export const ProjectOverview = ({
  project,
  summary,
  participants,
  participantsState,
}: {
  project: ProjectDTO;
  summary: ProjectSummaryDTO;
  participants?: UserSummaryDTO[];
  participantsState: State;
}) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, project.id);
  const sessionRef = useRef(session);
  sessionRef.current = session;
  const resourceKey = `${accountId}:${project.id}`;
  const [tasks, setTasks] = useState<Read<{ total: number; done: number; upcoming: TaskDTO[] }>>(initialRead);
  const [milestones, setMilestones] = useState<Read<MilestoneDTO[]>>(initialRead);
  const [retry, setRetry] = useState(0);
  const labels = copy[locale];

  const load = useCallback(() => {
    const controller = new AbortController();
    const current = sessionRef.current.capture();
    setTasks({ key: resourceKey, state: 'loading' });
    setMilestones({ key: resourceKey, state: 'loading' });
    void Promise.all([
      taskApi.list(project.id, 0, {}, controller.signal, 'deadline,asc', 1),
      taskApi.list(project.id, 0, { status: 'DONE' }, controller.signal, 'deadline,asc', 1),
      ...activeTaskStatuses.map(status => taskApi.list(project.id, 0, { status }, controller.signal, 'deadline,asc', 3)),
    ])
      .then(([all, done, ...activePages]) => {
        if (!current() || controller.signal.aborted) return;
        if (
          ![all, done, ...activePages].every(
            page =>
              Array.isArray(page.content) &&
              page.content.every(item => item.projectId === project.id) &&
              Number.isSafeInteger(page.totalElements) &&
              page.totalElements >= 0,
          ) ||
          done.totalElements > all.totalElements ||
          activePages.some((page, index) => page.content.some(item => item.status !== activeTaskStatuses[index]))
        )
          throw new Error('Invalid task page');
        const upcoming = activePages
          .flatMap(page => page.content)
          .sort((left, right) => left.deadline.localeCompare(right.deadline) || left.id - right.id)
          .slice(0, 3);
        setTasks({ key: resourceKey, state: 'ready', data: { total: all.totalElements, done: done.totalElements, upcoming } });
      })
      .catch(error => {
        if (current() && !controller.signal.aborted) setTasks({ key: resourceKey, state: requestState(error) });
      });
    void milestoneApi
      .list(project.id, controller.signal)
      .then(rows => {
        if (!current() || controller.signal.aborted) return;
        if (!Array.isArray(rows) || rows.some(item => item.projectId !== project.id)) throw new Error('Invalid milestone list');
        setMilestones({
          key: resourceKey,
          state: 'ready',
          data: [...rows].sort((a, b) => a.deadline.localeCompare(b.deadline) || a.id - b.id),
        });
      })
      .catch(error => {
        if (current() && !controller.signal.aborted) setMilestones({ key: resourceKey, state: requestState(error) });
      });
    return () => controller.abort();
  }, [project.id, resourceKey, retry]);

  useEffect(load, [load]);
  const taskRead = tasks.key === resourceKey ? tasks : initialRead<{ total: number; done: number; upcoming: TaskDTO[] }>();
  const milestoneRead = milestones.key === resourceKey ? milestones : initialRead<MilestoneDTO[]>();
  const allMilestones = milestoneRead.state === 'ready' ? (milestoneRead.data ?? []) : [];
  const completedMilestones = allMilestones.filter(item => item.status === 'COMPLETED').length;
  const people = participantsState === 'ready' ? (participants ?? []) : [];

  return (
    <div className="cf-project-overview-composition">
      <div className="cf-project-summary-card">
        <dl className="cf-project-summary-stats">
          <div>
            <CfIcon name="tasks" />
            <dt>{message(locale, 'projectTasksTab')}</dt>
            <dd>
              {taskRead.state === 'ready' && taskRead.data
                ? `${taskRead.data.done} ${labels.of} ${taskRead.data.total}`
                : taskRead.state === 'loading'
                  ? labels.loading
                  : labels.tasksError}
            </dd>
          </div>
          <div>
            <CfIcon name="flag" />
            <dt>{message(locale, 'projectMilestonesTab')}</dt>
            <dd>
              {milestoneRead.state === 'ready'
                ? `${completedMilestones} ${labels.of} ${allMilestones.length}`
                : milestoneRead.state === 'loading'
                  ? labels.loading
                  : labels.milestonesError}
            </dd>
          </div>
          <div>
            <CfIcon name="calendar" />
            <dt>{message(locale, 'projectDeadlineLabel')}</dt>
            <dd>
              <time dateTime={summary.deadline}>{formatLocalDate(summary.deadline, locale)}</time>
            </dd>
          </div>
        </dl>
        {milestoneRead.state === 'ready' && allMilestones.length > 0 && (
          <ol className="cf-project-stage-line" aria-label={message(locale, 'projectMilestonesTab')}>
            {allMilestones.map((stage, index) => (
              <li key={stage.id} data-status={stage.status}>
                <Link
                  to={`/projects/${project.id}/milestones?milestoneId=${stage.id}`}
                  aria-label={`${stage.title} — ${milestoneText(locale, `status${stage.status}` as MilestoneCopyKey)} — ${index + 1}`}
                >
                  <span className="cf-project-stage-node" aria-hidden="true">
                    {stage.status === 'COMPLETED' ? <CfIcon name="check" size={18} /> : index + 1}
                  </span>
                  <span className="cf-project-stage-title">{stage.title}</span>
                  <span className="cf-project-stage-status">{milestoneText(locale, `status${stage.status}` as MilestoneCopyKey)}</span>
                </Link>
              </li>
            ))}
          </ol>
        )}
        {milestoneRead.state === 'ready' && allMilestones.length === 0 && (
          <p className="cf-project-overview-empty">{labels.noMilestones}</p>
        )}
        {milestoneRead.state !== 'ready' && milestoneRead.state !== 'loading' && (
          <p role="alert">
            {labels.milestonesError}{' '}
            <button type="button" onClick={() => setRetry(value => value + 1)}>
              {labels.retry}
            </button>
          </p>
        )}
      </div>
      <div className="cf-project-overview-lower">
        <section className="cf-project-nearby" aria-labelledby="cf-project-nearby-title">
          <header>
            <h3 id="cf-project-nearby-title">{labels.nearby}</h3>
            <Link to={`/projects/${project.id}/tasks`}>
              {labels.allTasks}
              <CfIcon name="chevron-right" size={18} />
            </Link>
          </header>
          {taskRead.state === 'ready' &&
            taskRead.data &&
            (taskRead.data.upcoming.length > 0 ? (
              <ul>
                {taskRead.data.upcoming.map(task => (
                  <li key={task.id}>
                    <Link to={`/projects/${project.id}/tasks?task=${task.id}`}>
                      <span>{task.title}</span>
                    </Link>
                    <span className="cf-project-task-status">{taskText(locale, `status${task.status}` as TaskCopyKey)}</span>
                    <time dateTime={task.deadline}>{formatLocalDate(task.deadline, locale)}</time>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="cf-project-overview-empty">{labels.noTasks}</p>
            ))}
          {taskRead.state === 'loading' && <p className="cf-project-overview-empty">{labels.loading}</p>}
          {taskRead.state !== 'ready' && taskRead.state !== 'loading' && (
            <p role="alert">
              {labels.tasksError}{' '}
              <button type="button" onClick={() => setRetry(value => value + 1)}>
                {labels.retry}
              </button>
            </p>
          )}
        </section>
        <section className="cf-project-team-card" aria-labelledby="cf-project-team-title">
          <h3 id="cf-project-team-title">{labels.team}</h3>
          {participantsState === 'ready' ? (
            <>
              <ul className="cf-project-participants">
                {people.map(person => (
                  <li
                    key={person.id}
                    aria-label={`${person.firstName} ${person.lastName}`.trim()}
                    title={`${person.firstName} ${person.lastName}`.trim()}
                  >
                    {`${person.firstName[0] ?? ''}${person.lastName[0] ?? ''}`.toUpperCase()}
                  </li>
                ))}
              </ul>
              <p>
                {labels.members}: {people.length}
              </p>
              {people.length === 0 && <p>{labels.noMembers}</p>}
            </>
          ) : (
            <p>{participantsState === 'loading' ? labels.loading : labels.membersError}</p>
          )}
          <div className="cf-project-team-mentor">
            <CfIcon name="user" />
            <div>
              <strong>{message(locale, 'projectMentor')}</strong>
              <p>{summary.mentor ? `${summary.mentor.firstName} ${summary.mentor.lastName}`.trim() : message(locale, 'projectNoMentor')}</p>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
};
