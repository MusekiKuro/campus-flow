import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router';
import axios from 'axios';
import { useAppSelector } from 'app/config/store';
import type { GlobalRole, Locale, ProjectStatus, ShowcaseManagementDTO } from 'app/shared/api/campusflow';
import { requestState } from '../shared/api-client';
import { safeDemoUrl, showcaseApi } from './showcase-api';
import { showcaseText, type ShowcaseCopyKey } from './showcase-copy';
import './showcase.scss';

type Failure = 'conflict' | 'invalidUrl' | 'invalidSummary' | 'failed';

const failureOf = (error: unknown): Failure => {
  if (axios.isAxiosError(error)) {
    if (error.response?.status === 409) return 'conflict';
    if (error.response?.status === 400) return error.response.data?.code === 'showcase.invalidUrl' ? 'invalidUrl' : 'invalidSummary';
  }
  return 'failed';
};

/** Publication controls on the overview tab of a completed project. Shown to the leader, assigned mentor and ADMIN. */
export const ShowcasePanel = ({
  projectId,
  status,
  role,
  isLeader = false,
}: {
  projectId: number;
  status: ProjectStatus;
  role?: GlobalRole;
  isLeader?: boolean;
}) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const accountId = useAppSelector(state => state.authentication.account.id);
  const eligible = status === 'COMPLETED' && (role === 'ADMIN' || role === 'MENTOR' || (role === 'STUDENT' && isLeader));
  const [view, setView] = useState<ShowcaseManagementDTO>();
  const [hidden, setHidden] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Failure>();
  const [reload, setReload] = useState(0);
  const [summary, setSummary] = useState('');
  const [demo, setDemo] = useState('');
  const t = (key: ShowcaseCopyKey) => showcaseText(locale, key);

  const adopt = useCallback((next: ShowcaseManagementDTO) => {
    setView(next);
    setSummary(next.publicSummary ?? '');
    setDemo(next.externalDemoUrl ?? '');
  }, []);

  useEffect(() => {
    if (!eligible) return undefined;
    const controller = new AbortController();
    setHidden(false);
    showcaseApi
      .management(projectId, controller.signal)
      .then(next => {
        if (!controller.signal.aborted) adopt(next);
      })
      .catch(error => {
        // An unrelated viewer (404/403) simply gets no panel; other failures also keep the page quiet.
        if (!controller.signal.aborted && requestState(error) !== 'unknown') setHidden(true);
      });
    return () => controller.abort();
  }, [eligible, projectId, accountId, reload, adopt]);

  if (!eligible || hidden || !view) return null;

  const run = async (action: () => Promise<ShowcaseManagementDTO>) => {
    setBusy(true);
    setFailure(undefined);
    try {
      adopt(await action());
    } catch (error) {
      setFailure(failureOf(error));
    } finally {
      setBusy(false);
    }
  };
  const trimmedSummary = summary.trim();
  const summaryValid = trimmedSummary.length > 0 && trimmedSummary.length <= 2000;
  const demoValue = demo.trim();
  const demoValid = demoValue === '' || safeDemoUrl(demoValue) !== undefined;
  const formValid = summaryValid && demoValid;
  const version = view.version;
  const editing = view.canRecommend || view.canConsent;
  const stateKey = (view.state ? `state${view.state}` : 'stateNone') as ShowcaseCopyKey;

  return (
    <section className="cf-showcase-panel" aria-labelledby={`cf-showcase-panel-${projectId}`}>
      <h3 id={`cf-showcase-panel-${projectId}`}>{t('panelTitle')}</h3>
      <p className="cf-showcase-note">{t('panelIntro')}</p>
      <p>
        <strong data-testid="showcase-state">{t(stateKey)}</strong>
        {view.state === 'RECOMMENDED' && <span> — {view.leaderConsentedAt ? t('consentGiven') : t('consentPending')}</span>}
      </p>
      {editing && (
        <form
          onSubmit={event => {
            event.preventDefault();
            if (!formValid || busy) return;
            const request = { publicSummary: trimmedSummary, externalDemoUrl: demoValue || undefined };
            if (view.canConsent && version !== undefined)
              void run(() => showcaseApi.consent(projectId, { ...request, expectedVersion: version }));
            else void run(() => showcaseApi.recommend(projectId, { ...request, expectedVersion: version }));
          }}
        >
          <label>
            <span>{t('summaryField')}</span>
            <textarea value={summary} maxLength={2000} rows={5} onChange={event => setSummary(event.target.value)} />
          </label>
          <p className="cf-showcase-note">{t('summaryHint')}</p>
          <label>
            <span>{t('demoField')}</span>
            <input type="url" inputMode="url" value={demo} maxLength={500} onChange={event => setDemo(event.target.value)} />
          </label>
          {!demoValid && <p role="alert">{t('invalidUrl')}</p>}
          <button type="submit" className="cf-primary" disabled={!formValid || busy}>
            {busy ? t('saving') : view.canConsent ? t('consent') : view.state === 'HIDDEN' ? t('recommendAgain') : t('recommend')}
          </button>
        </form>
      )}
      <div className="cf-showcase-actions">
        {view.canPublish && version !== undefined && (
          <button
            type="button"
            className="cf-primary"
            disabled={busy}
            onClick={() => void run(() => showcaseApi.publish(projectId, version))}
          >
            {t('publish')}
          </button>
        )}
        {view.canHide && version !== undefined && (
          <button type="button" disabled={busy} onClick={() => void run(() => showcaseApi.hide(projectId, version))}>
            {t('hide')}
          </button>
        )}
        {view.state === 'PUBLISHED' && <Link to={`/showcase/${projectId}`}>{t('viewPublic')}</Link>}
      </div>
      {failure && (
        <p role="alert">
          {t(failure)}{' '}
          {failure === 'conflict' && (
            <button type="button" className="cf-link-button" onClick={() => setReload(value => value + 1)}>
              {t('reload')}
            </button>
          )}
        </p>
      )}
    </section>
  );
};
