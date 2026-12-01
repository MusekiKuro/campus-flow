import React, { useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { useAppSelector } from 'app/config/store';
import type { Locale, PageShowcaseProjectDTO, ShowcaseCategoryDTO, ShowcaseProjectDTO } from 'app/shared/api/campusflow';
import { requestState, type RequestState as State } from '../shared/api-client';
import { formatLocalDate } from '../shared/locale';
import { safeDemoUrl, showcaseApi } from './showcase-api';
import { showcaseText } from './showcase-copy';
import './showcase.scss';

export const categoryName = (category: ShowcaseCategoryDTO, locale: Locale): string =>
  locale === 'kk' ? category.nameKk : locale === 'ru' ? category.nameRu : category.nameEn;

const positiveInt = (value: string | null): number | undefined => {
  if (!value || !/^\d{1,12}$/.test(value)) return undefined;
  const parsed = Number(value);
  return parsed > 0 ? parsed : undefined;
};

const Card = ({ project, locale }: { project: ShowcaseProjectDTO; locale: Locale }) => (
  <li className="cf-showcase-card">
    <p className="cf-showcase-category">{categoryName(project.category, locale)}</p>
    <h2>
      <Link to={`/showcase/${project.projectId}`}>{project.title}</Link>
    </h2>
    <p className="cf-showcase-summary">{project.publicSummary}</p>
    <dl className="cf-showcase-meta">
      <div>
        <dt>{showcaseText(locale, 'team')}</dt>
        <dd>{project.teamName}</dd>
      </div>
      <div>
        <dt>{showcaseText(locale, 'completed')}</dt>
        <dd>
          <time dateTime={project.completedOn}>{formatLocalDate(project.completedOn, locale)}</time>
        </dd>
      </div>
    </dl>
    <Link className="cf-showcase-more" to={`/showcase/${project.projectId}`}>
      {showcaseText(locale, 'openCard')}
    </Link>
  </li>
);

export const ShowcaseListPage = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get('page')) || 0);
  const categoryId = positiveInt(params.get('categoryId'));
  const q = (params.get('q') ?? '').slice(0, 100);
  const [draft, setDraft] = useState(q);
  const [categories, setCategories] = useState<ShowcaseCategoryDTO[]>([]);
  const [result, setResult] = useState<{ key: string; state: State; data?: PageShowcaseProjectDTO }>({ key: '', state: 'loading' });
  const [reload, setReload] = useState(0);
  const key = `${page}:${categoryId ?? ''}:${q}:${reload}`;

  useEffect(() => setDraft(q), [q]);
  useEffect(() => {
    const controller = new AbortController();
    showcaseApi
      .categories(controller.signal)
      .then(rows => setCategories(Array.isArray(rows) ? rows : []))
      .catch(() => undefined);
    return () => controller.abort();
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    showcaseApi
      .list({ page, categoryId, q }, controller.signal)
      .then(data => {
        if (controller.signal.aborted) return;
        if (!data || !Array.isArray(data.content)) throw new Error('Invalid showcase page');
        setResult({ key, state: data.content.length === 0 ? 'empty' : 'ready', data });
      })
      .catch(error => {
        if (!controller.signal.aborted) setResult({ key, state: requestState(error) === 'denied' ? 'empty' : 'error' });
      });
    return () => controller.abort();
  }, [key, page, categoryId, q]);

  const update = (next: { page?: number; categoryId?: number; q?: string }) => {
    const merged = { page: next.page ?? 0, categoryId: 'categoryId' in next ? next.categoryId : categoryId, q: 'q' in next ? next.q : q };
    const query = new URLSearchParams();
    if (merged.page > 0) query.set('page', String(merged.page));
    if (merged.categoryId) query.set('categoryId', String(merged.categoryId));
    if (merged.q) query.set('q', merged.q);
    setParams(query);
  };
  const state = result.key === key ? result.state : 'loading';
  const data = result.key === key ? result.data : undefined;
  const totalPages = data?.totalPages ?? 0;

  return (
    <section className="cf-page cf-showcase" aria-labelledby="cf-showcase-title">
      <p className="cf-eyebrow">CampusFlow</p>
      <h1 id="cf-showcase-title">{showcaseText(locale, 'title')}</h1>
      <p className="cf-showcase-intro">{showcaseText(locale, 'intro')}</p>
      <form
        className="cf-showcase-filters"
        role="search"
        onSubmit={event => {
          event.preventDefault();
          update({ q: draft.trim().slice(0, 100) });
        }}
      >
        <label>
          <span>{showcaseText(locale, 'searchLabel')}</span>
          <input
            type="search"
            value={draft}
            maxLength={100}
            placeholder={showcaseText(locale, 'searchPlaceholder')}
            onChange={event => setDraft(event.target.value)}
          />
        </label>
        <label>
          <span>{showcaseText(locale, 'categoryLabel')}</span>
          <select value={categoryId ?? ''} onChange={event => update({ categoryId: positiveInt(event.target.value) })}>
            <option value="">{showcaseText(locale, 'allCategories')}</option>
            {categories.map(category => (
              <option key={category.id} value={category.id}>
                {categoryName(category, locale)}
              </option>
            ))}
          </select>
        </label>
        <button type="submit" className="cf-primary">
          {showcaseText(locale, 'search')}
        </button>
      </form>
      {state === 'loading' && <p role="status">{showcaseText(locale, 'loading')}</p>}
      {state === 'empty' && <p role="status">{showcaseText(locale, 'empty')}</p>}
      {state === 'error' && (
        <p role="alert">
          {showcaseText(locale, 'loadError')}{' '}
          <button type="button" className="cf-link-button" onClick={() => setReload(value => value + 1)}>
            {showcaseText(locale, 'retry')}
          </button>
        </p>
      )}
      {state === 'ready' && data && (
        <>
          <ul className="cf-showcase-grid">
            {data.content.map(project => (
              <Card key={project.projectId} project={project} locale={locale} />
            ))}
          </ul>
          {totalPages > 1 && (
            <nav className="cf-showcase-pager" aria-label={showcaseText(locale, 'title')}>
              <button type="button" disabled={page <= 0} onClick={() => update({ page: page - 1 })}>
                {showcaseText(locale, 'previous')}
              </button>
              <span>
                {showcaseText(locale, 'pageOf')
                  .replace('{page}', String(page + 1))
                  .replace('{total}', String(totalPages))}
              </span>
              <button type="button" disabled={page + 1 >= totalPages} onClick={() => update({ page: page + 1 })}>
                {showcaseText(locale, 'next')}
              </button>
            </nav>
          )}
        </>
      )}
    </section>
  );
};

export const ShowcaseDetailPage = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const { id } = useParams();
  const projectId = positiveInt(id ?? null);
  const [result, setResult] = useState<{ id?: number; state: State; data?: ShowcaseProjectDTO }>({ state: 'loading' });
  const [reload, setReload] = useState(0);

  useEffect(() => {
    if (!projectId) {
      setResult({ id: undefined, state: 'denied' });
      return undefined;
    }
    const controller = new AbortController();
    setResult({ id: projectId, state: 'loading' });
    showcaseApi
      .detail(projectId, controller.signal)
      .then(data => {
        if (!controller.signal.aborted)
          setResult({ id: projectId, state: data && data.projectId === projectId ? 'ready' : 'denied', data });
      })
      .catch(error => {
        if (!controller.signal.aborted) setResult({ id: projectId, state: requestState(error) });
      });
    return () => controller.abort();
  }, [projectId, reload]);

  const project = result.state === 'ready' ? result.data : undefined;
  const demo = safeDemoUrl(project?.externalDemoUrl);
  return (
    <section className="cf-page cf-showcase cf-showcase-detail">
      <Link className="cf-showcase-back" to="/showcase">
        {showcaseText(locale, 'back')}
      </Link>
      {result.state === 'loading' && <p role="status">{showcaseText(locale, 'loading')}</p>}
      {(result.state === 'denied' || result.state === 'empty') && <p role="alert">{showcaseText(locale, 'notFound')}</p>}
      {['error', 'unknown', 'conflict', 'expired'].includes(result.state) && (
        <p role="alert">
          {showcaseText(locale, 'loadError')}{' '}
          <button type="button" className="cf-link-button" onClick={() => setReload(value => value + 1)}>
            {showcaseText(locale, 'retry')}
          </button>
        </p>
      )}
      {project && (
        <article aria-labelledby="cf-showcase-detail-title">
          <p className="cf-showcase-category">{categoryName(project.category, locale)}</p>
          <h1 id="cf-showcase-detail-title">{project.title}</h1>
          <dl className="cf-showcase-meta">
            <div>
              <dt>{showcaseText(locale, 'team')}</dt>
              <dd>{project.teamName}</dd>
            </div>
            {project.mentorName && (
              <div>
                <dt>{showcaseText(locale, 'mentor')}</dt>
                <dd>{project.mentorName}</dd>
              </div>
            )}
            <div>
              <dt>{showcaseText(locale, 'completed')}</dt>
              <dd>
                <time dateTime={project.completedOn}>{formatLocalDate(project.completedOn, locale)}</time>
              </dd>
            </div>
          </dl>
          <h2>{showcaseText(locale, 'summary')}</h2>
          <p className="cf-showcase-text">{project.publicSummary}</p>
          <h2>{showcaseText(locale, 'participants')}</h2>
          <ul className="cf-showcase-members">
            {project.members.map((name, index) => (
              <li key={`${name}-${index}`}>{name}</li>
            ))}
          </ul>
          {demo && (
            <p>
              <a className="cf-primary cf-showcase-demo" href={demo} target="_blank" rel="noopener noreferrer nofollow">
                {showcaseText(locale, 'demo')}
              </a>
              <small className="cf-showcase-note">{showcaseText(locale, 'demoNote')}</small>
            </p>
          )}
        </article>
      )}
    </section>
  );
};
