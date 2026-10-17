import React, { useCallback, useEffect, useRef, useState } from 'react';
import type { CategoryDTO, CategoryDraft, CategoryUpdateRequest, Locale } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { draftState } from '../shared/draft-state';
import { requestState, type RequestState as State } from '../shared/api-client';
import { CfIcon } from '../shared/cf-icon';
import { message, type MessageKey } from '../shared/locale';
import { RequestState } from '../shell/request-state';
import { adminApi } from './admin-api';
import { adminFieldProblems, replaceName, useAdminSession } from './admin-state';
import './admin.scss';

type CategoryForm = Required<CategoryDraft> & { active: boolean; expectedVersion?: number };
type CategoryField = 'nameKk' | 'nameRu' | 'nameEn' | 'descriptionKk' | 'descriptionRu' | 'descriptionEn' | 'active';
const categoryFields: CategoryField[] = ['nameKk', 'nameRu', 'nameEn', 'descriptionKk', 'descriptionRu', 'descriptionEn', 'active'];
const categoryIdentity = (form: CategoryForm) =>
  [form.nameKk, form.nameRu, form.nameEn].map(value => value.trim().toLocaleLowerCase()).join('\u001f');
const blank = (): CategoryForm => ({
  nameKk: '',
  nameRu: '',
  nameEn: '',
  descriptionKk: '',
  descriptionRu: '',
  descriptionEn: '',
  active: true,
});
const fromCategory = (item: CategoryDTO): CategoryForm => ({
  nameKk: item.nameKk,
  nameRu: item.nameRu,
  nameEn: item.nameEn,
  descriptionKk: item.descriptionKk || '',
  descriptionRu: item.descriptionRu || '',
  descriptionEn: item.descriptionEn || '',
  active: item.active,
  expectedVersion: item.version,
});
const sameCategory = (item: CategoryDTO, form: CategoryForm) =>
  item.nameKk === form.nameKk.trim() &&
  item.nameRu === form.nameRu.trim() &&
  item.nameEn === form.nameEn.trim() &&
  (item.descriptionKk || '') === form.descriptionKk &&
  (item.descriptionRu || '') === form.descriptionRu &&
  (item.descriptionEn || '') === form.descriptionEn &&
  item.active === form.active;
const localName = (item: CategoryDTO, locale: Locale) => (locale === 'kk' ? item.nameKk : locale === 'ru' ? item.nameRu : item.nameEn);

export const Categories = () => {
  const accountId = useAppSelector(s => s.authentication.account.id);
  const locale = useAppSelector(s => (s.locale.currentLocale || 'kk') as Locale);
  const session = useAdminSession(accountId);
  const [items, setItems] = useState<CategoryDTO[]>([]);
  const [state, setState] = useState<State>('loading');
  const [loadedOwner, setLoadedOwner] = useState<number>();
  const [mode, setMode] = useState<'create' | 'edit' | null>(null);
  const [target, setTarget] = useState<CategoryDTO>();
  const [form, setForm] = useState<CategoryForm>(blank);
  const [formOwner, setFormOwner] = useState(accountId);
  const [writeState, setWriteState] = useState<State>('ready');
  const [currentCategory, setCurrentCategory] = useState<CategoryDTO>();
  const [unknownCreate, setUnknownCreate] = useState(false);
  const [unknownIdentities, setUnknownIdentities] = useState<string[]>([]);
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<CategoryField, MessageKey>>>({});
  const [notice, setNotice] = useState('');
  const busyRef = useRef(false);
  const editorRef = useRef<{ key: string | null; generation: number }>({ key: null, generation: 0 });
  const visibleState = loadedOwner === accountId ? state : 'loading';
  const visibleForm = formOwner === accountId ? form : blank();
  const visibleMode = formOwner === accountId ? mode : null;

  useEffect(() => {
    editorRef.current = { key: null, generation: editorRef.current.generation + 1 };
    setFormOwner(accountId);
    setMode(null);
    setTarget(undefined);
    setCurrentCategory(undefined);
    setUnknownCreate(false);
    setUnknownIdentities(
      accountId ? (draftState.get(accountId, 'admin-category-uncertain', 'new')?.identities as string[] | undefined) || [] : [],
    );
    setFieldErrors({});
    setForm(blank());
    setWriteState('ready');
    setNotice('');
  }, [accountId]);
  const startEditor = (key: string) => {
    editorRef.current = { key, generation: editorRef.current.generation + 1 };
  };
  const operationCurrent = () => {
    const generation = editorRef.current.generation;
    const active = session.current();
    return () => active() && editorRef.current.generation === generation;
  };
  const editorCurrent = (key: string) => {
    const active = operationCurrent();
    return () => active() && editorRef.current.key === key;
  };
  const rememberUnknown = (identity: string) => {
    const previous = accountId
      ? (draftState.get(accountId, 'admin-category-uncertain', 'new')?.identities as string[] | undefined) || []
      : [];
    const identities = [...new Set([...previous, identity])];
    setUnknownIdentities(identities);
    if (accountId) draftState.set(accountId, 'admin-category-uncertain', 'new', { identities });
  };
  const forgetUnknown = (identity: string, updateUi: boolean) => {
    const previous = accountId
      ? (draftState.get(accountId, 'admin-category-uncertain', 'new')?.identities as string[] | undefined) || []
      : [];
    const identities = previous.filter(value => value !== identity);
    if (updateUi) setUnknownIdentities(identities);
    if (accountId) {
      if (identities.length) draftState.set(accountId, 'admin-category-uncertain', 'new', { identities });
      else draftState.delete(accountId, 'admin-category-uncertain', 'new');
    }
  };
  const load = useCallback(async () => {
    const current = session.capture();
    setState('loading');
    try {
      const result = await adminApi.categories();
      if (current()) {
        setItems(result);
        setLoadedOwner(accountId);
        setState(result.length ? 'ready' : 'empty');
      }
    } catch (error) {
      if (current()) {
        setLoadedOwner(accountId);
        setState(requestState(error));
      }
    }
  }, [accountId]);
  useEffect(() => {
    void load();
  }, [load]);
  const change = <K extends keyof CategoryForm>(key: K, value: CategoryForm[K]) => {
    const next = { ...visibleForm, [key]: value };
    setForm(next);
    setFormOwner(accountId);
    if (!unknownCreate && writeState !== 'conflict' && writeState !== 'unknown') setWriteState('ready');
    setFieldErrors(previous => ({ ...previous, [key]: undefined }));
    setNotice('');
    if (accountId) draftState.set(accountId, 'admin-category', visibleMode === 'edit' ? String(target?.id) : 'new', next);
  };
  const openCreate = () => {
    startEditor('create');
    const uncertain = accountId && (draftState.get(accountId, 'admin-category-uncertain', 'new')?.identities as string[] | undefined);
    setUnknownIdentities(uncertain || []);
    setForm((accountId && (draftState.get(accountId, 'admin-category', 'new') as CategoryForm | undefined)) || blank());
    setFormOwner(accountId);
    setMode('create');
    setTarget(undefined);
    setCurrentCategory(undefined);
    setWriteState(uncertain?.length ? 'unknown' : 'ready');
    setUnknownCreate(Boolean(uncertain?.length));
    setFieldErrors({});
    setNotice('');
  };
  const openEdit = (item: CategoryDTO) => {
    startEditor(`edit:${item.id}`);
    const cached = accountId && (draftState.get(accountId, 'admin-category', String(item.id)) as CategoryForm | undefined);
    const stale = Boolean(cached && cached.expectedVersion !== item.version);
    setForm(cached || fromCategory(item));
    setFormOwner(accountId);
    setMode('edit');
    setTarget(item);
    setCurrentCategory(stale ? item : undefined);
    setWriteState(stale ? 'conflict' : 'ready');
    setUnknownCreate(false);
    setFieldErrors({});
    setNotice('');
  };
  const close = () => {
    editorRef.current = { key: null, generation: editorRef.current.generation + 1 };
    setMode(null);
    setTarget(undefined);
    setCurrentCategory(undefined);
    setWriteState('ready');
    setUnknownCreate(false);
    setFieldErrors({});
  };
  const startDifferent = () => {
    startEditor('create');
    setForm(blank());
    setFormOwner(accountId);
    setUnknownCreate(false);
    setWriteState('ready');
    setFieldErrors({});
    if (accountId) draftState.delete(accountId, 'admin-category', 'new');
  };
  const reconcile = async () => {
    if (visibleMode === 'create') {
      await load();
      return;
    }
    if (!target) return;
    const current = editorCurrent(`edit:${target.id}`);
    setWriteState('loading');
    try {
      const latest = await adminApi.category(target.id);
      if (!current()) return;
      setCurrentCategory(latest);
      if (sameCategory(latest, visibleForm)) {
        setForm(fromCategory(latest));
        setTarget(latest);
        setWriteState('ready');
        setNotice(message(locale, 'adminCategorySaved'));
        if (accountId) draftState.delete(accountId, 'admin-category', String(target.id));
      } else setWriteState('conflict');
    } catch (error) {
      if (current()) setWriteState(requestState(error));
    }
  };
  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (busyRef.current || unknownCreate || !visibleMode || writeState === 'conflict' || writeState === 'unknown') return;
    const draft = {
      ...visibleForm,
      nameKk: visibleForm.nameKk.trim(),
      nameRu: visibleForm.nameRu.trim(),
      nameEn: visibleForm.nameEn.trim(),
    };
    if (!draft.nameKk || !draft.nameRu || !draft.nameEn) {
      setWriteState('error');
      return;
    }
    if (visibleMode === 'create' && unknownIdentities.includes(categoryIdentity(draft))) {
      setUnknownCreate(true);
      setWriteState('unknown');
      return;
    }
    busyRef.current = true;
    setWriteState('loading');
    setNotice('');
    const identity = categoryIdentity(draft);
    if (visibleMode === 'create') rememberUnknown(identity);
    const current = editorCurrent(visibleMode === 'create' ? 'create' : `edit:${target?.id}`);
    const owner = session.owner();
    try {
      if (visibleMode === 'create') {
        await adminApi.createCategory({
          nameKk: draft.nameKk,
          nameRu: draft.nameRu,
          nameEn: draft.nameEn,
          descriptionKk: draft.descriptionKk,
          descriptionRu: draft.descriptionRu,
          descriptionEn: draft.descriptionEn,
        });
        if (owner()) forgetUnknown(identity, current());
        if (current() && accountId) draftState.delete(accountId, 'admin-category', 'new');
      } else if (target) {
        const update: CategoryUpdateRequest = {
          ...draft,
          active: draft.active,
          expectedVersion: target.version,
        };
        await adminApi.updateCategory(target.id, update);
        if (current() && accountId) draftState.delete(accountId, 'admin-category', String(target.id));
      }
      if (!current()) return;
      close();
      setNotice(message(locale, 'adminCategorySaved'));
      await load();
    } catch (error) {
      const next = requestState(error, true);
      const active = current();
      if (visibleMode === 'create' && next !== 'unknown' && owner()) forgetUnknown(identity, active);
      if (!active) return;
      const problems = adminFieldProblems(error, categoryFields);
      if (Object.keys(problems).length) {
        setFieldErrors(problems);
        setWriteState('ready');
        return;
      }
      if (next === 'unknown' && visibleMode === 'create') {
        setUnknownCreate(true);
      }
      setWriteState(next);
      if (next === 'unknown' && visibleMode === 'edit') void reconcile();
    } finally {
      busyRef.current = false;
    }
  };
  const remove = async (item: CategoryDTO) => {
    if (busyRef.current || !window.confirm(message(locale, 'adminConfirmDeleteCategory'))) return;
    busyRef.current = true;
    setWriteState('loading');
    setNotice('');
    const current = operationCurrent();
    try {
      await adminApi.deleteCategory(item.id, item.version);
      if (!current()) return;
      close();
      await load();
      setNotice(message(locale, 'adminCategoryDeleteResult'));
    } catch (error) {
      if (current()) {
        setWriteState(requestState(error, true));
        if (requestState(error, true) === 'unknown') void load();
      }
    } finally {
      busyRef.current = false;
    }
  };
  return (
    <section className="cf-page cf-admin">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="grid" size={28} />
          {message(locale, 'adminCategoriesTitle')}
        </h1>
        <button className="cf-primary" type="button" onClick={openCreate}>
          {message(locale, 'adminCreateCategory')}
        </button>
      </header>
      <RequestState state={visibleState} retry={load} emptyMessage="adminCategoryEmpty" />
      {!visibleMode && writeState !== 'ready' && (
        <RequestState
          state={writeState}
          retry={writeState === 'error' || writeState === 'conflict' || writeState === 'unknown' ? load : undefined}
        />
      )}
      {notice && <p role="status">{notice}</p>}
      {visibleState === 'ready' && (
        <div className="cf-admin-table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">{message(locale, 'categories')}</th>
                <th scope="col">{message(locale, 'adminStatus')}</th>
                <th scope="col">{message(locale, 'adminActions')}</th>
              </tr>
            </thead>
            <tbody>
              {items.map(item => (
                <tr key={item.id}>
                  <td>{localName(item, locale)}</td>
                  <td>
                    <span className="cf-admin-cell-label" aria-hidden="true">
                      {message(locale, 'adminStatus')}:{' '}
                    </span>
                    {message(locale, item.active ? 'adminActive' : 'adminInactive')}
                  </td>
                  <td>
                    <button type="button" onClick={() => openEdit(item)}>
                      {replaceName(message(locale, 'adminEditCategory'), localName(item, locale))}
                    </button>
                    <button
                      type="button"
                      aria-label={replaceName(message(locale, 'adminDeleteCategoryNamed'), localName(item, locale))}
                      onClick={() => void remove(item)}
                    >
                      {message(locale, 'adminDeleteCategory')}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {visibleMode && (
        <section
          className="cf-admin-editor"
          aria-label={message(locale, visibleMode === 'create' ? 'adminCreateCategory' : 'adminSaveCategory')}
        >
          <h2>{message(locale, visibleMode === 'create' ? 'adminCreateCategory' : 'adminSaveCategory')}</h2>
          <form onSubmit={submit}>
            {(['Kk', 'Ru', 'En'] as const).map(code => {
              const name = `name${code}` as const;
              const description = `description${code}` as const;
              return (
                <React.Fragment key={code}>
                  <div className="cf-admin-field">
                    <label htmlFor={`cf-admin-category-${name}`}>{message(locale, `adminName${code}`)}</label>
                    <input
                      id={`cf-admin-category-${name}`}
                      required
                      maxLength={200}
                      value={visibleForm[name]}
                      aria-invalid={Boolean(fieldErrors[name])}
                      aria-describedby={fieldErrors[name] ? `cf-admin-category-${name}-error` : undefined}
                      disabled={writeState === 'loading'}
                      onChange={e => change(name, e.target.value)}
                    />
                    {fieldErrors[name] && (
                      <small id={`cf-admin-category-${name}-error`} role="alert">
                        {message(locale, fieldErrors[name])}
                      </small>
                    )}
                  </div>
                  <div className="cf-admin-field">
                    <label htmlFor={`cf-admin-category-${description}`}>{message(locale, `adminDescription${code}`)}</label>
                    <textarea
                      id={`cf-admin-category-${description}`}
                      maxLength={10000}
                      value={visibleForm[description]}
                      aria-invalid={Boolean(fieldErrors[description])}
                      aria-describedby={fieldErrors[description] ? `cf-admin-category-${description}-error` : undefined}
                      disabled={writeState === 'loading'}
                      onChange={e => change(description, e.target.value)}
                    />
                    {fieldErrors[description] && (
                      <small id={`cf-admin-category-${description}-error`} role="alert">
                        {message(locale, fieldErrors[description])}
                      </small>
                    )}
                  </div>
                </React.Fragment>
              );
            })}
            {visibleMode === 'edit' && (
              <div className="cf-admin-field">
                <label className="cf-admin-check" htmlFor="cf-admin-category-active">
                  <input
                    id="cf-admin-category-active"
                    type="checkbox"
                    checked={visibleForm.active}
                    disabled={writeState === 'loading'}
                    aria-invalid={Boolean(fieldErrors.active)}
                    aria-describedby={fieldErrors.active ? 'cf-admin-category-active-error' : undefined}
                    onChange={e => change('active', e.target.checked)}
                  />
                  {message(locale, 'adminActive')}
                </label>
                {fieldErrors.active && (
                  <small id="cf-admin-category-active-error" role="alert">
                    {message(locale, fieldErrors.active)}
                  </small>
                )}
              </div>
            )}
            {writeState === 'unknown' && (
              <p role="alert">
                {message(locale, visibleMode === 'create' ? 'adminUnknownCreate' : 'adminUnknownChange')}{' '}
                <button type="button" onClick={() => void (visibleMode === 'create' ? load() : reconcile())}>
                  {message(locale, 'reload')}
                </button>
                {visibleMode === 'create' && (
                  <button type="button" onClick={startDifferent}>
                    {message(locale, 'adminStartDifferent')}
                  </button>
                )}
              </p>
            )}
            <RequestState
              state={writeState === 'unknown' ? 'ready' : writeState}
              retry={['error', 'conflict'].includes(writeState) ? reconcile : undefined}
            />
            {currentCategory && writeState === 'conflict' && (
              <div className="cf-admin-current">
                <h3>{message(locale, 'adminCurrentValues')}</h3>
                <p>
                  {currentCategory.nameKk} · {currentCategory.nameRu} · {currentCategory.nameEn} ·{' '}
                  {message(locale, currentCategory.active ? 'adminActive' : 'adminInactive')}
                </p>
                <button
                  type="button"
                  onClick={() => {
                    setForm(fromCategory(currentCategory));
                    setTarget(currentCategory);
                    if (accountId) draftState.delete(accountId, 'admin-category', String(currentCategory.id));
                    setCurrentCategory(undefined);
                    setWriteState('ready');
                    setFieldErrors({});
                  }}
                >
                  {message(locale, 'adminUseCurrent')}
                </button>
                <button
                  type="button"
                  onClick={() => {
                    const next = { ...visibleForm, expectedVersion: currentCategory.version };
                    setForm(next);
                    setTarget(currentCategory);
                    if (accountId) draftState.set(accountId, 'admin-category', String(currentCategory.id), next);
                    setCurrentCategory(undefined);
                    setWriteState('ready');
                    setFieldErrors({});
                  }}
                >
                  {message(locale, 'adminKeepEdits')}
                </button>
              </div>
            )}
            <div className="cf-admin-buttons">
              <button
                className="cf-primary"
                type="submit"
                disabled={writeState === 'loading' || writeState === 'conflict' || writeState === 'unknown' || unknownCreate}
              >
                {message(locale, 'adminSaveCategory')}
              </button>
              <button type="button" onClick={close}>
                {message(locale, 'cancel')}
              </button>
            </div>
          </form>
        </section>
      )}
    </section>
  );
};
