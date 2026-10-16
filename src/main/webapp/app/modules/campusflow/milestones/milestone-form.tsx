import React from 'react';
import { milestoneText, type MilestoneCopyKey } from './milestone-copy';
import type { Locale } from 'app/shared/api/campusflow';

export type MilestoneValues = { title: string; description: string; deadline: string; reason: string };
export type MilestoneField = keyof MilestoneValues;
export type MilestoneFormErrors = Partial<Record<MilestoneField, MilestoneCopyKey>>;

export const emptyMilestoneValues = (): MilestoneValues => ({ title: '', description: '', deadline: '', reason: '' });

export const milestoneValuesFrom = (milestone: { title: string; description: string; deadline: string }): MilestoneValues => ({
  title: milestone.title,
  description: milestone.description,
  deadline: milestone.deadline,
  reason: '',
});

const isCalendarDate = (value: string): boolean => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [year, month, day] = value.split('-').map(Number);
  const parsed = new Date(Date.UTC(year, month - 1, day));
  return parsed.getUTCFullYear() === year && parsed.getUTCMonth() === month - 1 && parsed.getUTCDate() === day;
};

export const validateMilestoneValues = (values: MilestoneValues, projectDeadline: string, requireReason: boolean): MilestoneFormErrors => {
  const errors: MilestoneFormErrors = {};
  if (!values.title.trim()) errors.title = 'required';
  else if (values.title.trim().length > 200) errors.title = 'tooLong';
  if (!values.description.trim()) errors.description = 'required';
  else if (values.description.trim().length > 10000) errors.description = 'tooLong';
  if (!values.deadline) errors.deadline = 'required';
  else if (!isCalendarDate(values.deadline)) errors.deadline = 'invalidDate';
  else if (values.deadline > projectDeadline) errors.deadline = 'deadlineAfterProject';
  if (requireReason && !values.reason.trim()) errors.reason = 'reasonRequired';
  else if (values.reason.trim().length > 10000) errors.reason = 'tooLong';
  return errors;
};

export const MilestoneFormFields = ({
  locale,
  values,
  errors,
  onChange,
  reasonRequired,
  projectDeadline,
}: {
  locale: Locale;
  values: MilestoneValues;
  errors: MilestoneFormErrors;
  onChange: (field: MilestoneField, value: string) => void;
  reasonRequired: boolean;
  projectDeadline: string;
}) => {
  const errorFor = (field: MilestoneField) => {
    const key = errors[field];
    return key ? (
      <span className="cf-milestone-field-error" id={`cf-milestone-${field}-error`}>
        {milestoneText(locale, key)}
      </span>
    ) : null;
  };
  const inputProps = (field: MilestoneField) => ({
    'aria-invalid': Boolean(errors[field]),
    'aria-describedby': errors[field] ? `cf-milestone-${field}-error` : undefined,
    onChange: (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => onChange(field, event.target.value),
    value: values[field],
  });

  return (
    <div className="cf-milestone-form-fields">
      <label htmlFor="cf-milestone-title">{milestoneText(locale, 'titleField')}</label>
      <input id="cf-milestone-title" maxLength={200} {...inputProps('title')} />
      {errorFor('title')}

      <label htmlFor="cf-milestone-description">{milestoneText(locale, 'description')}</label>
      <textarea id="cf-milestone-description" rows={4} maxLength={10000} {...inputProps('description')} />
      {errorFor('description')}

      <label htmlFor="cf-milestone-deadline">{milestoneText(locale, 'deadline')}</label>
      <input id="cf-milestone-deadline" type="date" max={projectDeadline} {...inputProps('deadline')} />
      {errorFor('deadline')}

      {reasonRequired && (
        <>
          <label htmlFor="cf-milestone-reason">{milestoneText(locale, 'reason')}</label>
          <textarea id="cf-milestone-reason" rows={3} maxLength={10000} {...inputProps('reason')} />
          {errorFor('reason')}
        </>
      )}
    </div>
  );
};
