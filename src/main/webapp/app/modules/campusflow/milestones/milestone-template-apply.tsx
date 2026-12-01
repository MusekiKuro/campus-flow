import React, { useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { Locale, MilestoneTemplateDTO, MilestoneTemplatePreviewDTO, ProjectDTO } from 'app/shared/api/campusflow';
import { formatLocalDate, localeNames, supportedLocales } from '../shared/locale';
import { templateApi } from '../admin/templates-api';
import { templateText, type TemplateCopyKey } from '../admin/templates-copy';

type Props = { project: ProjectDTO; disabled?: boolean; onApplied: () => void };

const templateName = (template: MilestoneTemplateDTO, locale: Locale) =>
  locale === 'kk' ? template.nameKk : locale === 'ru' ? template.nameRu : template.nameEn;

/** Leader-only helper: pick a template, review the computed dates, then add the stages in one request. */
export const MilestoneTemplateApply = ({ project, disabled = false, onApplied }: Props) => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [open, setOpen] = useState(false);
  const [templates, setTemplates] = useState<MilestoneTemplateDTO[]>();
  const [templateId, setTemplateId] = useState<number>();
  const [stageLocale, setStageLocale] = useState<Locale>(locale);
  const [preview, setPreview] = useState<MilestoneTemplatePreviewDTO>();
  const [status, setStatus] = useState<{ kind: 'status' | 'alert'; key: TemplateCopyKey; count?: number }>();
  const [busy, setBusy] = useState(false);
  const generationRef = useRef(0);
  const t = (key: TemplateCopyKey, values?: Record<string, string | number>) => templateText(locale, key, values);

  useEffect(() => {
    if (!open) return undefined;
    const controller = new AbortController();
    setTemplates(undefined);
    templateApi
      .list({ categoryId: project.categoryId, active: true }, controller.signal)
      .then(items => {
        setTemplates(items);
        setTemplateId(current => (items.some(item => item.id === current) ? current : items[0]?.id));
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setTemplates([]);
          setStatus({ kind: 'alert', key: 'previewFailed' });
        }
      });
    return () => controller.abort();
  }, [open, project.categoryId, project.id]);

  useEffect(() => {
    if (!open || templateId === undefined) {
      setPreview(undefined);
      return undefined;
    }
    const controller = new AbortController();
    const current = ++generationRef.current;
    setPreview(undefined);
    templateApi
      .preview(project.id, templateId, stageLocale, controller.signal)
      .then(result => {
        if (generationRef.current === current) setPreview(result);
      })
      .catch(() => {
        if (!controller.signal.aborted && generationRef.current === current) setStatus({ kind: 'alert', key: 'previewFailed' });
      });
    return () => controller.abort();
  }, [open, templateId, stageLocale, project.id]);

  const apply = async () => {
    if (templateId === undefined || busy) return;
    setBusy(true);
    setStatus(undefined);
    try {
      const created = await templateApi.apply(project.id, { templateId, locale: stageLocale });
      setStatus({ kind: 'status', key: 'applyDone', count: created.length });
      setOpen(false);
      onApplied();
    } catch {
      setStatus({ kind: 'alert', key: 'applyFailed' });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="cf-milestone-template">
      <button type="button" className="cf-milestone-secondary" disabled={disabled} onClick={() => setOpen(value => !value)}>
        {t('applyButton')}
      </button>
      {status && <p role={status.kind}>{status.count === undefined ? t(status.key) : t(status.key, { count: status.count })}</p>}
      {open && (
        <section className="cf-milestone-template-panel" aria-label={t('applyTitle')}>
          <h3>{t('applyTitle')}</h3>
          <p>{t('applyHint')}</p>
          {templates === undefined && <p role="status">{t('previewLoading')}</p>}
          {templates !== undefined && templates.length === 0 && <p>{t('applyNoTemplates')}</p>}
          {templates !== undefined && templates.length > 0 && (
            <>
              <label htmlFor="cf-apply-template">{t('applyTemplate')}</label>
              <select id="cf-apply-template" value={templateId ?? ''} onChange={event => setTemplateId(Number(event.target.value))}>
                {templates.map(item => (
                  <option key={item.id} value={item.id}>
                    {templateName(item, locale)}
                  </option>
                ))}
              </select>
              <label htmlFor="cf-apply-locale">{t('applyLanguage')}</label>
              <select id="cf-apply-locale" value={stageLocale} onChange={event => setStageLocale(event.target.value as Locale)}>
                {supportedLocales.map(code => (
                  <option key={code} value={code}>
                    {localeNames[code]}
                  </option>
                ))}
              </select>
              <h4>{t('applyPreview')}</h4>
              {!preview && <p role="status">{t('previewLoading')}</p>}
              {preview && (
                <>
                  <p>
                    {t('dateRange', {
                      today: formatLocalDate(preview.today, locale),
                      deadline: formatLocalDate(preview.projectDeadline, locale),
                    })}
                  </p>
                  <ol aria-label={t('applyPreview')}>
                    {preview.items.map(item => (
                      <li key={item.sortOrder}>
                        <strong>{item.title}</strong> — {t('stageDue', { date: formatLocalDate(item.deadline, locale) })}
                      </li>
                    ))}
                  </ol>
                </>
              )}
              <div className="cf-milestone-actions">
                <button type="button" className="cf-milestone-primary" disabled={!preview || busy} onClick={() => void apply()}>
                  {t('applyConfirm')}
                </button>
                <button type="button" className="cf-milestone-secondary" onClick={() => setOpen(false)}>
                  {t('applyClose')}
                </button>
              </div>
            </>
          )}
        </section>
      )}
    </div>
  );
};
