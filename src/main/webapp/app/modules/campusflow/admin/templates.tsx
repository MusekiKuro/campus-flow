import React, { useCallback, useEffect, useState } from 'react';
import axios from 'axios';
import type { CategoryDTO, Locale, MilestoneTemplateDTO, MilestoneTemplateItemRequest } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { CfIcon } from '../shared/cf-icon';
import { adminApi } from './admin-api';
import { percentValid, templateApi } from './templates-api';
import { templateText } from './templates-copy';
import './admin.scss';

type ItemForm = {
  titleKk: string;
  titleRu: string;
  titleEn: string;
  descriptionKk: string;
  descriptionRu: string;
  descriptionEn: string;
  relativePercent: number;
};
type TemplateForm = {
  id?: number;
  expectedVersion?: number;
  categoryId: string;
  nameKk: string;
  nameRu: string;
  nameEn: string;
  descriptionKk: string;
  descriptionRu: string;
  descriptionEn: string;
  active: boolean;
  items: ItemForm[];
};

export const blankItem = (percent = 100): ItemForm => ({
  titleKk: '',
  titleRu: '',
  titleEn: '',
  descriptionKk: '',
  descriptionRu: '',
  descriptionEn: '',
  relativePercent: percent,
});
const blankForm = (): TemplateForm => ({
  categoryId: '',
  nameKk: '',
  nameRu: '',
  nameEn: '',
  descriptionKk: '',
  descriptionRu: '',
  descriptionEn: '',
  active: true,
  items: [blankItem()],
});
const fromTemplate = (item: MilestoneTemplateDTO): TemplateForm => ({
  id: item.id,
  expectedVersion: item.version,
  categoryId: item.categoryId ? String(item.categoryId) : '',
  nameKk: item.nameKk,
  nameRu: item.nameRu,
  nameEn: item.nameEn,
  descriptionKk: item.descriptionKk ?? '',
  descriptionRu: item.descriptionRu ?? '',
  descriptionEn: item.descriptionEn ?? '',
  active: item.active,
  items: item.items.map(row => ({
    titleKk: row.titleKk,
    titleRu: row.titleRu,
    titleEn: row.titleEn,
    descriptionKk: row.descriptionKk ?? '',
    descriptionRu: row.descriptionRu ?? '',
    descriptionEn: row.descriptionEn ?? '',
    relativePercent: row.relativePercent,
  })),
});
const optional = (value: string) => (value.trim() ? value.trim() : undefined);

export const templateFormValid = (form: TemplateForm): boolean =>
  [form.nameKk, form.nameRu, form.nameEn].every(value => value.trim()) &&
  form.items.length > 0 &&
  form.items.every(item => [item.titleKk, item.titleRu, item.titleEn].every(value => value.trim()) && percentValid(item.relativePercent));

const toItems = (items: ItemForm[]): MilestoneTemplateItemRequest[] =>
  items.map(item => ({
    titleKk: item.titleKk.trim(),
    titleRu: item.titleRu.trim(),
    titleEn: item.titleEn.trim(),
    descriptionKk: optional(item.descriptionKk),
    descriptionRu: optional(item.descriptionRu),
    descriptionEn: optional(item.descriptionEn),
    relativePercent: item.relativePercent,
  }));

const localName = (item: { nameKk: string; nameRu: string; nameEn: string }, locale: Locale) =>
  locale === 'kk' ? item.nameKk : locale === 'ru' ? item.nameRu : item.nameEn;

export const MilestoneTemplates = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [templates, setTemplates] = useState<MilestoneTemplateDTO[]>([]);
  const [categories, setCategories] = useState<CategoryDTO[]>([]);
  const [state, setState] = useState<'loading' | 'ready' | 'error'>('loading');
  const [form, setForm] = useState<TemplateForm>();
  const [saving, setSaving] = useState(false);
  const [confirmId, setConfirmId] = useState<number>();
  const [message, setMessage] = useState<{ kind: 'status' | 'alert'; text: string }>();
  const t = (key: Parameters<typeof templateText>[1], values?: Record<string, string | number>) => templateText(locale, key, values);

  const load = useCallback(async () => {
    setState('loading');
    try {
      const [loaded, cats] = await Promise.all([templateApi.list(), adminApi.categories()]);
      setTemplates(loaded);
      setCategories(cats);
      setState('ready');
    } catch {
      setState('error');
    }
  }, []);
  useEffect(() => {
    void load();
  }, [load]);

  const categoryName = (id?: number) => {
    const found = categories.find(category => category.id === id);
    return found ? localName(found, locale) : t('generalTemplate');
  };
  const patch = (changes: Partial<TemplateForm>) => setForm(current => (current ? { ...current, ...changes } : current));
  const patchItem = (index: number, changes: Partial<ItemForm>) =>
    setForm(current =>
      current
        ? { ...current, items: current.items.map((item, position) => (position === index ? { ...item, ...changes } : item)) }
        : current,
    );
  const moveItem = (index: number, delta: number) =>
    setForm(current => {
      if (!current) return current;
      const target = index + delta;
      if (target < 0 || target >= current.items.length) return current;
      const items = [...current.items];
      [items[index], items[target]] = [items[target], items[index]];
      return { ...current, items };
    });

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!form || saving) return;
    if (form.items.length === 0) {
      setMessage({ kind: 'alert', text: t('needStage') });
      return;
    }
    if (!templateFormValid(form)) {
      setMessage({ kind: 'alert', text: t('invalid') });
      return;
    }
    const body = {
      categoryId: form.categoryId ? Number(form.categoryId) : undefined,
      nameKk: form.nameKk.trim(),
      nameRu: form.nameRu.trim(),
      nameEn: form.nameEn.trim(),
      descriptionKk: optional(form.descriptionKk),
      descriptionRu: optional(form.descriptionRu),
      descriptionEn: optional(form.descriptionEn),
      active: form.active,
      items: toItems(form.items),
    };
    setSaving(true);
    setMessage(undefined);
    try {
      if (form.id !== undefined) await templateApi.update(form.id, { ...body, expectedVersion: form.expectedVersion ?? 0 });
      else await templateApi.create(body);
      setForm(undefined);
      setMessage({ kind: 'status', text: t('saved') });
      await load();
    } catch (error) {
      setMessage({ kind: 'alert', text: axios.isAxiosError(error) && error.response?.status === 409 ? t('conflict') : t('saveError') });
    } finally {
      setSaving(false);
    }
  };

  const remove = async (item: MilestoneTemplateDTO) => {
    setConfirmId(undefined);
    try {
      await templateApi.remove(item.id, item.version);
      setMessage({ kind: 'status', text: t('deleted') });
    } catch (error) {
      setMessage({ kind: 'alert', text: axios.isAxiosError(error) && error.response?.status === 409 ? t('conflict') : t('saveError') });
    }
    await load();
  };

  return (
    <section className="cf-page cf-admin cf-admin-templates">
      <header className="cf-admin-head">
        <h1>
          <CfIcon name="grid" size={28} />
          {t('title')}
        </h1>
        <button className="cf-primary" type="button" onClick={() => setForm(blankForm())}>
          {t('create')}
        </button>
      </header>
      {state === 'loading' && <p role="status">{t('loading')}</p>}
      {state === 'error' && (
        <p role="alert">
          {t('loadError')}{' '}
          <button type="button" onClick={() => void load()}>
            {t('retry')}
          </button>
        </p>
      )}
      {message && <p role={message.kind}>{message.text}</p>}
      {state === 'ready' && templates.length === 0 && <p>{t('empty')}</p>}
      {state === 'ready' && templates.length > 0 && (
        <div className="cf-admin-table-wrap">
          <table>
            <thead>
              <tr>
                <th scope="col">{t('name')}</th>
                <th scope="col">{t('category')}</th>
                <th scope="col">{t('items')}</th>
                <th scope="col">{t('status')}</th>
                <th scope="col">{t('actions')}</th>
              </tr>
            </thead>
            <tbody>
              {templates.map(item => (
                <tr key={item.id}>
                  <td>{localName(item, locale)}</td>
                  <td>{categoryName(item.categoryId)}</td>
                  <td>{t('itemsCount', { count: item.items.length })}</td>
                  <td>{t(item.active ? 'active' : 'inactive')}</td>
                  <td>
                    <button
                      type="button"
                      aria-label={`${t('edit')}: ${localName(item, locale)}`}
                      onClick={() => setForm(fromTemplate(item))}
                    >
                      {t('edit')}
                    </button>
                    {confirmId === item.id ? (
                      <>
                        <span role="alert">{t('confirmRemove')}</span>
                        <button type="button" onClick={() => void remove(item)}>
                          {t('confirmDelete')}
                        </button>
                        <button type="button" onClick={() => setConfirmId(undefined)}>
                          {t('cancel')}
                        </button>
                      </>
                    ) : (
                      <button type="button" aria-label={`${t('remove')}: ${localName(item, locale)}`} onClick={() => setConfirmId(item.id)}>
                        {t('remove')}
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {form && (
        <section className="cf-admin-editor" aria-label={t('save')}>
          <h2>{form.id === undefined ? t('create') : t('edit')}</h2>
          <form onSubmit={event => void submit(event)}>
            {(['Kk', 'Ru', 'En'] as const).map(code => {
              const name = `name${code}` as const;
              const description = `description${code}` as const;
              return (
                <React.Fragment key={code}>
                  <div className="cf-admin-field">
                    <label htmlFor={`cf-template-${name}`}>{t(name)}</label>
                    <input
                      id={`cf-template-${name}`}
                      required
                      maxLength={200}
                      value={form[name]}
                      onChange={event => patch({ [name]: event.target.value })}
                    />
                  </div>
                  <div className="cf-admin-field">
                    <label htmlFor={`cf-template-${description}`}>{t(description)}</label>
                    <textarea
                      id={`cf-template-${description}`}
                      maxLength={10000}
                      value={form[description]}
                      onChange={event => patch({ [description]: event.target.value })}
                    />
                  </div>
                </React.Fragment>
              );
            })}
            <div className="cf-admin-field">
              <label htmlFor="cf-template-category">{t('category')}</label>
              <select id="cf-template-category" value={form.categoryId} onChange={event => patch({ categoryId: event.target.value })}>
                <option value="">{t('generalTemplate')}</option>
                {categories.map(category => (
                  <option key={category.id} value={category.id}>
                    {localName(category, locale)}
                  </option>
                ))}
              </select>
            </div>
            <div className="cf-admin-field">
              <label className="cf-admin-check" htmlFor="cf-template-active">
                <input
                  id="cf-template-active"
                  type="checkbox"
                  checked={form.active}
                  onChange={event => patch({ active: event.target.checked })}
                />
                {t('active')}
              </label>
            </div>
            <h3>{t('items')}</h3>
            {form.items.map((item, index) => (
              <fieldset key={index} className="cf-template-item">
                <legend>{t('stageN', { number: index + 1 })}</legend>
                {(['Kk', 'Ru', 'En'] as const).map(code => {
                  const title = `title${code}` as const;
                  return (
                    <div className="cf-admin-field" key={code}>
                      <label htmlFor={`cf-template-item-${index}-${title}`}>{t(title)}</label>
                      <input
                        id={`cf-template-item-${index}-${title}`}
                        required
                        maxLength={200}
                        value={item[title]}
                        onChange={event => patchItem(index, { [title]: event.target.value })}
                      />
                    </div>
                  );
                })}
                <div className="cf-admin-field">
                  <label htmlFor={`cf-template-item-${index}-percent`}>{t('percent')}</label>
                  <input
                    id={`cf-template-item-${index}-percent`}
                    type="number"
                    min={1}
                    max={100}
                    step={1}
                    required
                    value={Number.isNaN(item.relativePercent) ? '' : item.relativePercent}
                    onChange={event => patchItem(index, { relativePercent: event.target.value === '' ? NaN : Number(event.target.value) })}
                  />
                </div>
                <details>
                  <summary>{t('stageDescriptions')}</summary>
                  {(['Kk', 'Ru', 'En'] as const).map(code => {
                    const description = `description${code}` as const;
                    return (
                      <div className="cf-admin-field" key={code}>
                        <label htmlFor={`cf-template-item-${index}-${description}`}>{t(description)}</label>
                        <textarea
                          id={`cf-template-item-${index}-${description}`}
                          maxLength={10000}
                          value={item[description]}
                          onChange={event => patchItem(index, { [description]: event.target.value })}
                        />
                      </div>
                    );
                  })}
                </details>
                <div className="cf-admin-buttons">
                  <button type="button" disabled={index === 0} onClick={() => moveItem(index, -1)}>
                    {t('moveUp')}
                  </button>
                  <button type="button" disabled={index === form.items.length - 1} onClick={() => moveItem(index, 1)}>
                    {t('moveDown')}
                  </button>
                  <button
                    type="button"
                    disabled={form.items.length === 1}
                    onClick={() => patch({ items: form.items.filter((_, position) => position !== index) })}
                  >
                    {t('removeStage')}
                  </button>
                </div>
              </fieldset>
            ))}
            <div className="cf-admin-buttons">
              <button type="button" disabled={form.items.length >= 30} onClick={() => patch({ items: [...form.items, blankItem()] })}>
                {t('addStage')}
              </button>
            </div>
            <div className="cf-admin-buttons">
              <button className="cf-primary" type="submit" disabled={saving}>
                {t('save')}
              </button>
              <button type="button" onClick={() => setForm(undefined)}>
                {t('cancel')}
              </button>
            </div>
          </form>
        </section>
      )}
    </section>
  );
};
