import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { CategoryDTO, Locale, ProjectDefenseSheetDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatDate, formatLocalDate, formatNumber, message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { useTeamSession } from '../teams/team-session';
import { projectApi } from './project-api';
import './projects.scss';

type RubricRow = {
  key: 'ideaScore' | 'implementationScore' | 'taskScore' | 'technicalScore' | 'presentationScore';
  labelKey: MessageKey;
  max: number;
};

const rubricRows: RubricRow[] = [
  { key: 'ideaScore', labelKey: 'rubricCriterionIDEA', max: 15 },
  { key: 'implementationScore', labelKey: 'rubricCriterionIMPLEMENTATION', max: 30 },
  { key: 'taskScore', labelKey: 'rubricCriterionTASK', max: 20 },
  { key: 'technicalScore', labelKey: 'rubricCriterionTECHNICAL', max: 20 },
  { key: 'presentationScore', labelKey: 'rubricCriterionPRESENTATION', max: 15 },
];

const categoryName = (category: CategoryDTO, locale: Locale): string => {
  if (locale === 'kk') return category.nameKk;
  if (locale === 'ru') return category.nameRu;
  return category.nameEn;
};

const formatBytes = (bytes: number): string => {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
};

/** FEAT-05.2: Printable A4 Swiss B&W project defense sheet. */
export const DefenseSheetPage = () => {
  const { id: rawId } = useParams();
  const id = Number(rawId);
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const session = useTeamSession(accountId, id);
  const sessionRef = useRef(session);
  sessionRef.current = session;

  const [sheet, setSheet] = useState<ProjectDefenseSheetDTO>();
  const [state, setState] = useState<State>('loading');
  const [retry, setRetry] = useState(0);
  const abortRef = useRef<AbortController | undefined>(undefined);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    if (!Number.isSafeInteger(id) || id < 1) {
      setSheet(undefined);
      setState('denied');
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    const current = sessionRef.current.capture();
    setState('loading');
    try {
      const next = await projectApi.defenseSheet(id, controller.signal);
      if (!current() || controller.signal.aborted) return;
      setSheet(next);
      setState('ready');
    } catch (error) {
      if (!current() || controller.signal.aborted) return;
      setSheet(undefined);
      setState(requestState(error));
    }
  }, [id, retry]);

  useEffect(() => {
    void load();
    return () => abortRef.current?.abort();
  }, [load]);

  if (!Number.isSafeInteger(id) || id < 1) {
    return (
      <section className="cf-page cf-defense-page">
        <RequestState state="denied" />
      </section>
    );
  }

  return (
    <section className="cf-page cf-defense-page" aria-labelledby="cf-defense-title">
      <div className="cf-defense-toolbar cf-no-print">
        <Link className="cf-secondary" to={`/projects/${id}/overview`}>
          {message(locale, 'defenseSheetBack')}
        </Link>
        {state === 'ready' && sheet && (
          <button type="button" className="cf-primary" onClick={() => window.print()}>
            {message(locale, 'defenseSheetPrint')}
          </button>
        )}
      </div>

      <RequestState state={state} retry={() => setRetry(value => value + 1)} />

      {state === 'ready' && sheet && (
        <article className="cf-defense-sheet">
          <header className="cf-defense-header">
            <div>
              <p className="cf-defense-eyebrow">CampusFlow · {message(locale, 'defenseSheetTitle')}</p>
              <h1 id="cf-defense-title">{sheet.title}</h1>
            </div>
            <div className="cf-defense-meta-top">
              <span className="cf-defense-status">{message(locale, `projectStatus${sheet.status}` as MessageKey)}</span>
              <small>
                {message(locale, 'defenseSheetGenerated')}:{' '}
                <time dateTime={sheet.generatedAt}>{formatDate(sheet.generatedAt, locale)}</time>
              </small>
            </div>
          </header>

          <dl className="cf-defense-passport">
            <div>
              <dt>{message(locale, 'projectTeam')}</dt>
              <dd>{sheet.teamName}</dd>
            </div>
            <div>
              <dt>{message(locale, 'defenseSheetCategory')}</dt>
              <dd>{categoryName(sheet.category, locale)}</dd>
            </div>
            <div>
              <dt>{message(locale, 'defenseSheetMentor')}</dt>
              <dd>
                {sheet.mentor ? `${sheet.mentor.firstName} ${sheet.mentor.lastName}`.trim() : message(locale, 'defenseSheetUnassigned')}
              </dd>
            </div>
            <div>
              <dt>{message(locale, 'projectStartDateLabel')}</dt>
              <dd>
                <time dateTime={sheet.startDate}>{formatLocalDate(sheet.startDate, locale)}</time>
              </dd>
            </div>
            <div>
              <dt>{message(locale, 'defenseSheetDeadline')}</dt>
              <dd>
                <time dateTime={sheet.deadline}>{formatLocalDate(sheet.deadline, locale)}</time>
              </dd>
            </div>
            <div>
              <dt>{message(locale, 'defenseSheetTasksDone')}</dt>
              <dd>{`${formatNumber(sheet.doneTasks, locale)} / ${formatNumber(sheet.totalTasks, locale)} (${formatNumber(sheet.progressPercent, locale)}%)`}</dd>
            </div>
            {sheet.completedAt && (
              <div>
                <dt>{message(locale, 'defenseSheetCompletedAt')}</dt>
                <dd>
                  <time dateTime={sheet.completedAt}>{formatDate(sheet.completedAt, locale)}</time>
                </dd>
              </div>
            )}
          </dl>

          <section className="cf-defense-section" aria-labelledby="cf-defense-desc-heading">
            <h2 id="cf-defense-desc-heading">{message(locale, 'defenseSheetDescription')}</h2>
            <p className="cf-defense-description">{sheet.description}</p>
          </section>

          <section className="cf-defense-section" aria-labelledby="cf-defense-members-heading">
            <h2 id="cf-defense-members-heading">{message(locale, 'defenseSheetMembers')}</h2>
            <div className="cf-defense-table-wrap">
              <table className="cf-defense-table">
                <thead>
                  <tr>
                    <th scope="col">{message(locale, 'defenseSheetMemberName')}</th>
                    <th scope="col">{message(locale, 'defenseSheetMemberRole')}</th>
                    <th scope="col">{message(locale, 'defenseSheetMemberTasks')}</th>
                    <th scope="col">{message(locale, 'defenseSheetMemberComments')}</th>
                    <th scope="col">{message(locale, 'defenseSheetMemberFiles')}</th>
                  </tr>
                </thead>
                <tbody>
                  {sheet.members.map(member => (
                    <tr key={member.user.id}>
                      <td>{`${member.user.firstName} ${member.user.lastName}`.trim()}</td>
                      <td>{member.teamRole}</td>
                      <td>{`${member.doneTaskCount} / ${member.totalTaskCount}`}</td>
                      <td>{member.commentCount}</td>
                      <td>{member.attachmentCount}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </section>

          <div className="cf-defense-two-col">
            <section className="cf-defense-section" aria-labelledby="cf-defense-milestones-heading">
              <h2 id="cf-defense-milestones-heading">{message(locale, 'defenseSheetMilestones')}</h2>
              {sheet.completedMilestones.length === 0 ? (
                <p className="cf-defense-muted">{message(locale, 'defenseSheetNoMilestones')}</p>
              ) : (
                <ul className="cf-defense-list">
                  {sheet.completedMilestones.map(milestone => (
                    <li key={milestone.id}>
                      <strong>{milestone.title}</strong>
                      <span>{formatLocalDate(milestone.deadline, locale)}</span>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            <section className="cf-defense-section" aria-labelledby="cf-defense-files-heading">
              <h2 id="cf-defense-files-heading">{message(locale, 'defenseSheetAttachments')}</h2>
              {sheet.attachments.length === 0 ? (
                <p className="cf-defense-muted">{message(locale, 'defenseSheetNoAttachments')}</p>
              ) : (
                <ul className="cf-defense-list">
                  {sheet.attachments.map(file => (
                    <li key={file.id}>
                      <span>{file.fileName}</span>
                      <small>{formatBytes(file.sizeBytes)}</small>
                    </li>
                  ))}
                </ul>
              )}
            </section>
          </div>

          <section className="cf-defense-section cf-defense-rubric-section" aria-labelledby="cf-defense-eval-heading">
            <h2 id="cf-defense-eval-heading">{message(locale, 'defenseSheetEvaluation')}</h2>
            {!sheet.evaluation && <p className="cf-defense-muted">{message(locale, 'defenseSheetPendingRubric')}</p>}
            <div className="cf-defense-table-wrap">
              <table className="cf-defense-table cf-defense-rubric-table">
                <thead>
                  <tr>
                    <th scope="col">{message(locale, 'defenseSheetCriterion')}</th>
                    <th scope="col">{message(locale, 'defenseSheetMaxPoints')}</th>
                    <th scope="col">{message(locale, 'defenseSheetScore')}</th>
                    {!sheet.evaluation && <th scope="col">{message(locale, 'defenseSheetNotes')}</th>}
                  </tr>
                </thead>
                <tbody>
                  {rubricRows.map(row => (
                    <tr key={row.key}>
                      <td>{message(locale, row.labelKey)}</td>
                      <td>{row.max}</td>
                      <td>{sheet.evaluation ? sheet.evaluation[row.key] : `____ / ${row.max}`}</td>
                      {!sheet.evaluation && <td className="cf-defense-blank-cell" />}
                    </tr>
                  ))}
                </tbody>
                <tfoot>
                  <tr>
                    <th scope="row">{message(locale, 'evaluationFinalTotal')}</th>
                    <td>100</td>
                    <td>
                      <strong>{sheet.evaluation ? `${sheet.evaluation.totalScore} / 100` : '____ / 100'}</strong>
                    </td>
                    {!sheet.evaluation && <td />}
                  </tr>
                </tfoot>
              </table>
            </div>

            {sheet.evaluation && (
              <div className="cf-defense-feedback">
                <h3>{message(locale, 'evaluationFeedback')}</h3>
                <p>{sheet.evaluation.feedback}</p>
                <small>
                  {`${sheet.evaluation.mentor.firstName} ${sheet.evaluation.mentor.lastName}`.trim()} ·{' '}
                  <time dateTime={sheet.evaluation.createdAt}>{formatDate(sheet.evaluation.createdAt, locale)}</time>
                </small>
              </div>
            )}
          </section>

          <footer className="cf-defense-signatures">
            <div>
              <span>{message(locale, 'defenseSheetCommissionChair')}</span>
              <span className="cf-defense-sig-line" />
            </div>
            <div>
              <span>{message(locale, 'defenseSheetMentor')}</span>
              <span className="cf-defense-sig-line" />
            </div>
            <div>
              <span>{message(locale, 'defenseSheetSignature')}</span>
              <span className="cf-defense-sig-line" />
            </div>
          </footer>
        </article>
      )}
    </section>
  );
};
