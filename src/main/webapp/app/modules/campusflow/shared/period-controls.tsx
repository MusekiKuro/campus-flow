import React, { useEffect, useId, useState } from 'react';
import type { Locale, PeriodComparisonDTO } from 'app/shared/api/campusflow';
import {
  almatyToday,
  deltaSentence,
  deltaView,
  periodText,
  selectionFor,
  validatePeriod,
  type PeriodPreset,
  type PeriodSelection,
} from './analytics-period';
import { formatNumber } from './locale';
import './period-controls.scss';

const presets: PeriodPreset[] = ['ALL', 'YEAR', 'AUTUMN', 'SPRING', 'CUSTOM'];

type SelectorProps = { locale: Locale; value: PeriodSelection; onApply: (selection: PeriodSelection) => void; disabled?: boolean };

/** Period presets (all time, academic year, semesters) and a validated custom range. Presets apply immediately. */
export const PeriodSelector = ({ locale, value, onApply, disabled }: SelectorProps) => {
  const t = periodText(locale);
  const id = useId();
  const [preset, setPreset] = useState<PeriodPreset>(value.preset);
  const [from, setFrom] = useState(value.from ?? '');
  const [to, setTo] = useState(value.to ?? '');
  const [error, setError] = useState<'incomplete' | 'order' | 'tooLong'>();

  useEffect(() => {
    setPreset(value.preset);
    setFrom(value.from ?? '');
    setTo(value.to ?? '');
  }, [value.preset, value.from, value.to]);

  const choose = (next: PeriodPreset) => {
    setPreset(next);
    setError(undefined);
    const selection = selectionFor(next, almatyToday(), { preset: next, from: from || undefined, to: to || undefined });
    if (next === 'CUSTOM') {
      setFrom(selection.from ?? '');
      setTo(selection.to ?? '');
      return;
    }
    onApply(selection);
  };

  const applyCustom = () => {
    const problem = validatePeriod(from, to);
    setError(problem);
    if (!problem) onApply({ preset: 'CUSTOM', from, to });
  };

  return (
    <div className="cf-period" role="group" aria-label={t.period}>
      <div className="cf-period-field">
        <label htmlFor={`${id}-preset`}>{t.period}</label>
        <select id={`${id}-preset`} value={preset} disabled={disabled} onChange={event => choose(event.target.value as PeriodPreset)}>
          {presets.map(item => (
            <option key={item} value={item}>
              {t[item]}
            </option>
          ))}
        </select>
      </div>
      {preset === 'CUSTOM' && (
        <>
          <div className="cf-period-field">
            <label htmlFor={`${id}-from`}>{t.from}</label>
            <input id={`${id}-from`} type="date" value={from} onChange={event => setFrom(event.target.value)} />
          </div>
          <div className="cf-period-field">
            <label htmlFor={`${id}-to`}>{t.to}</label>
            <input id={`${id}-to`} type="date" value={to} onChange={event => setTo(event.target.value)} />
          </div>
          <button type="button" className="cf-period-apply" onClick={applyCustom}>
            {t.apply}
          </button>
          {error && (
            <p className="cf-period-error" role="alert">
              {t[error]}
            </p>
          )}
        </>
      )}
    </div>
  );
};

type StripProps = { locale: Locale; comparison?: PeriodComparisonDTO };

const value = (number: number | undefined, locale: Locale) => (number === undefined ? '—' : formatNumber(number, locale));

/** Key metrics against the previous period of the same length; arrows carry the direction, colour the verdict. */
export const ComparisonStrip = ({ locale, comparison }: StripProps) => {
  if (!comparison) return null;
  const t = periodText(locale);
  return (
    <section className="cf-period-compare" aria-label={t.compareTitle}>
      <h2>{t.compareTitle}</h2>
      <p className="cf-period-compare-range">
        {t.comparedWith.replace('{from}', comparison.previousPeriod.from).replace('{to}', comparison.previousPeriod.to)}
      </p>
      <ul>
        {comparison.metrics.map(metric => {
          const view = deltaView(metric.key, metric.delta);
          return (
            <li key={metric.key} data-metric={metric.key}>
              <span className="cf-period-metric">{t.metrics[metric.key] ?? metric.key}</span>
              <strong>{value(metric.current, locale)}</strong>
              <small>
                {t.previous}: {value(metric.previous, locale)}
              </small>
              {view ? (
                <span className={`cf-period-delta cf-period-delta-${view.tone}`} data-direction={view.direction}>
                  <span aria-hidden="true">
                    {view.symbol} {view.text}
                  </span>
                  <span className="cf-sr-only">{deltaSentence(locale, metric.key, metric.delta)}</span>
                </span>
              ) : (
                <span className="cf-period-delta cf-period-delta-neutral">
                  <span aria-hidden="true">—</span>
                  <span className="cf-sr-only">{deltaSentence(locale, metric.key, undefined)}</span>
                </span>
              )}
            </li>
          );
        })}
      </ul>
    </section>
  );
};
