import React from 'react';
import type { CategoryDTO, Locale, MentorRubricAnalyticsDTO, RubricCriterionKey } from 'app/shared/api/campusflow';
import { formatNumber, message, type MessageKey } from '../shared/locale';

type Props = {
  analytics?: MentorRubricAnalyticsDTO;
  categories: CategoryDTO[];
  selectedCategoryId?: number;
  onCategoryChange: (categoryId?: number) => void;
  loading: boolean;
  error: boolean;
  locale: Locale;
};

const localizedCategoryName = (category: Pick<CategoryDTO, 'nameKk' | 'nameRu' | 'nameEn'>, locale: Locale): string => {
  if (locale === 'kk') return category.nameKk;
  if (locale === 'ru') return category.nameRu;
  return category.nameEn;
};

const criterionLabel = (criterion: RubricCriterionKey, locale: Locale): string =>
  message(locale, `rubricCriterion${criterion}` as MessageKey);

/** FEAT-04: Rubric evaluation analytics section with 5-criteria % bars, histogram, and category breakdown. */
export const RubricAnalyticsSection = ({ analytics, categories, selectedCategoryId, onCategoryChange, loading, error, locale }: Props) => {
  const maxBucketCount = analytics?.scoreBuckets.reduce((max, bucket) => Math.max(max, bucket.count), 0) ?? 0;

  return (
    <section className="cf-analytics-card cf-rubric-analytics" aria-labelledby="cf-rubric-analytics-heading">
      <header className="cf-analytics-card-head">
        <div>
          <h2 id="cf-rubric-analytics-heading">{message(locale, 'rubricAnalyticsTitle')}</h2>
          <p className="cf-analytics-muted">{message(locale, 'rubricAnalyticsSubtitle')}</p>
        </div>
        <div className="cf-rubric-filter">
          <label htmlFor="cf-rubric-category-select">{message(locale, 'rubricCategoryFilter')}</label>
          <select
            id="cf-rubric-category-select"
            value={selectedCategoryId ?? ''}
            onChange={event => {
              const raw = event.target.value;
              onCategoryChange(raw ? Number(raw) : undefined);
            }}
          >
            <option value="">{message(locale, 'rubricAllCategories')}</option>
            {categories.map(category => (
              <option key={category.id} value={category.id}>
                {localizedCategoryName(category, locale)}
              </option>
            ))}
          </select>
        </div>
      </header>

      {loading && <p role="status">{message(locale, 'loading')}</p>}
      {!loading && error && <p role="alert">{message(locale, 'rubricError')}</p>}

      {!loading && !error && analytics && analytics.evaluatedCount === 0 && (
        <p className="cf-analytics-empty">{message(locale, 'rubricEmpty')}</p>
      )}

      {!loading && !error && analytics && analytics.evaluatedCount > 0 && (
        <>
          <div className="cf-analytics-kpis cf-rubric-kpis">
            <div className="cf-analytics-kpi">
              <span>{message(locale, 'rubricEvaluatedCount')}</span>
              <strong>{formatNumber(analytics.evaluatedCount, locale)}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{message(locale, 'rubricAverageTotal')}</span>
              <strong>{`${formatNumber(Number(analytics.averageTotalScore.toFixed(1)), locale)} / 100`}</strong>
            </div>
            <div className="cf-analytics-kpi">
              <span>{message(locale, 'rubricMedianTotal')}</span>
              <strong>{`${formatNumber(Number(analytics.medianTotalScore.toFixed(1)), locale)} / 100`}</strong>
            </div>
            {analytics.lowestCriterion && (
              <div className="cf-analytics-kpi cf-analytics-kpi-warn">
                <span>{message(locale, 'rubricLowestCriterionLabel')}</span>
                <strong>{criterionLabel(analytics.lowestCriterion, locale)}</strong>
              </div>
            )}
          </div>

          <div className="cf-rubric-grid">
            <section className="cf-rubric-panel" aria-labelledby="cf-rubric-criteria-heading">
              <h3 id="cf-rubric-criteria-heading">{message(locale, 'rubricCriteriaHeading')}</h3>
              <ul className="cf-rubric-criteria-list">
                {analytics.criteria.map(item => {
                  const isLowest = analytics.lowestCriterion === item.criterion;
                  const pct = Math.min(100, Math.max(0, Math.round(item.avgPercent * 10) / 10));
                  return (
                    <li
                      key={item.criterion}
                      className={`cf-rubric-criterion${isLowest ? ' cf-rubric-criterion-lowest' : ''}`}
                      data-lowest={isLowest ? 'true' : undefined}
                    >
                      <div className="cf-rubric-criterion-head">
                        <span className="cf-rubric-criterion-name">
                          {criterionLabel(item.criterion, locale)}
                          {isLowest && <span className="cf-rubric-lowest-badge">{message(locale, 'rubricLowestBadge')}</span>}
                        </span>
                        <span className="cf-rubric-criterion-stats">
                          <strong>{`${formatNumber(pct, locale)}%`}</strong>
                          <small className="cf-analytics-muted">
                            {`${message(locale, 'rubricAvgScore')} ${formatNumber(Number(item.avgScore.toFixed(1)), locale)}/${item.maxPoints} · ${message(locale, 'rubricRange')} ${item.minScore}–${item.maxScore}`}
                          </small>
                        </span>
                      </div>
                      <div
                        className="cf-rubric-bar-track"
                        role="progressbar"
                        aria-label={criterionLabel(item.criterion, locale)}
                        aria-valuenow={pct}
                        aria-valuemin={0}
                        aria-valuemax={100}
                      >
                        <div className="cf-rubric-bar-fill" style={{ width: `${pct}%` }} />
                      </div>
                    </li>
                  );
                })}
              </ul>
            </section>

            <section className="cf-rubric-panel" aria-labelledby="cf-rubric-dist-heading">
              <h3 id="cf-rubric-dist-heading">{message(locale, 'rubricDistributionHeading')}</h3>
              <div className="cf-analytics-chart-wrap">
                <svg
                  className="cf-analytics-svg"
                  viewBox="0 0 360 190"
                  role="img"
                  aria-label={message(locale, 'rubricDistributionHeading')}
                >
                  {analytics.scoreBuckets.map((bucket, index) => {
                    const barHeight = maxBucketCount > 0 ? Math.round((bucket.count / maxBucketCount) * 110) : 0;
                    const x = 24 + index * 84;
                    const y = 140 - barHeight;
                    return (
                      <g key={bucket.label}>
                        <rect x={x} y={y} width={52} height={Math.max(barHeight, 2)} rx={4} fill="#002fa7" />
                        <text x={x + 26} y={y - 6} textAnchor="middle" className="cf-svg-value">
                          {bucket.count}
                        </text>
                        <text x={x + 26} y={164} textAnchor="middle" className="cf-svg-label">
                          {bucket.label}
                        </text>
                      </g>
                    );
                  })}
                </svg>
              </div>
              <dl className="cf-rubric-bucket-dl">
                {analytics.scoreBuckets.map(bucket => (
                  <div key={bucket.label}>
                    <dt>{bucket.label}</dt>
                    <dd>{`${formatNumber(bucket.count, locale)} ${message(locale, 'rubricBucketProjects')}`}</dd>
                  </div>
                ))}
              </dl>
            </section>
          </div>

          {analytics.categoryBreakdown.length > 0 && (
            <section className="cf-rubric-categories" aria-labelledby="cf-rubric-cat-heading">
              <h3 id="cf-rubric-cat-heading">{message(locale, 'rubricCategoryBreakdownHeading')}</h3>
              <div className="cf-analytics-table-wrap">
                <table className="cf-analytics-table">
                  <thead>
                    <tr>
                      <th scope="col">{message(locale, 'rubricCategoryFilter')}</th>
                      <th scope="col">{message(locale, 'rubricEvaluatedCount')}</th>
                      <th scope="col">{message(locale, 'rubricAverageTotal')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {analytics.categoryBreakdown.map(row => (
                      <tr key={row.categoryId}>
                        <td>{localizedCategoryName(row, locale)}</td>
                        <td>{formatNumber(row.evaluatedCount, locale)}</td>
                        <td>{`${formatNumber(Number(row.averageTotalScore.toFixed(1)), locale)} / 100`}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}
        </>
      )}
    </section>
  );
};
