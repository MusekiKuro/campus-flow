import React from 'react';
import axios from 'axios';
import type { Locale, TaskDTO, TaskPriority, UserSummaryDTO } from 'app/shared/api/campusflow';
import { taskText, type TaskCopyKey } from './task-copy';

export type TaskFormField = 'title' | 'description' | 'assigneeId' | 'priority' | 'deadline';
export type TaskFormValues = {
  title: string;
  description: string;
  assigneeId: string;
  priority: TaskPriority;
  deadline: string;
};
export type TaskFormErrors = Partial<Record<TaskFormField, TaskCopyKey>>;

export const blankTaskForm = (): TaskFormValues => ({ title: '', description: '', assigneeId: '', priority: 'MEDIUM', deadline: '' });

export const taskFormFrom = (task: TaskDTO): TaskFormValues => ({
  title: task.title,
  description: task.description,
  assigneeId: String(task.assignee.id),
  priority: task.priority,
  deadline: task.deadline,
});

export const validateTaskForm = (values: TaskFormValues, participants: UserSummaryDTO[], projectDeadline: string): TaskFormErrors => {
  const errors: TaskFormErrors = {};
  if (!values.title.trim()) errors.title = 'fieldRequired';
  else if (values.title.trim().length > 200) errors.title = 'fieldTooLong';
  if (values.description.length > 10000) errors.description = 'fieldTooLong';
  const assigneeId = Number(values.assigneeId);
  if (!Number.isSafeInteger(assigneeId) || assigneeId < 1 || !participants.some(item => item.id === assigneeId)) {
    errors.assigneeId = participants.length ? 'fieldRequired' : 'fieldInvalid';
  }
  if (!['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].includes(values.priority)) errors.priority = 'fieldInvalid';
  const deadlineDate = new Date(`${values.deadline}T00:00:00Z`);
  if (
    !/^\d{4}-\d{2}-\d{2}$/.test(values.deadline) ||
    Number.isNaN(deadlineDate.getTime()) ||
    deadlineDate.toISOString().slice(0, 10) !== values.deadline
  ) {
    errors.deadline = 'fieldRequired';
  } else if (values.deadline > projectDeadline) {
    errors.deadline = 'fieldInvalid';
  }
  return errors;
};

export const taskFieldErrors = (error: unknown): TaskFormErrors => {
  if (!axios.isAxiosError(error) || error.response?.status !== 400) return {};
  const data = error.response.data as { fieldErrors?: { field?: string; code?: string }[] } | undefined;
  const errors: TaskFormErrors = {};
  const allowed: TaskFormField[] = ['title', 'description', 'assigneeId', 'priority', 'deadline'];
  for (const item of data?.fieldErrors || []) {
    if (!item.field || !allowed.includes(item.field as TaskFormField)) continue;
    const field = item.field as TaskFormField;
    errors[field] =
      item.code === 'NotBlank' || item.code === 'NotNull' ? 'fieldRequired' : item.code === 'Size' ? 'fieldTooLong' : 'fieldInvalid';
  }
  return errors;
};

const priorities: TaskPriority[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];

export const TaskFormFields = ({
  locale,
  values,
  participants,
  errors,
  disabled = false,
  onChange,
}: {
  locale: Locale;
  values: TaskFormValues;
  participants: UserSummaryDTO[];
  errors: TaskFormErrors;
  disabled?: boolean;
  onChange: (next: TaskFormValues) => void;
}) => {
  const change = <Field extends TaskFormField>(field: Field, value: TaskFormValues[Field]) => onChange({ ...values, [field]: value });
  const problem = (field: TaskFormField) =>
    errors[field] && (
      <span className="cf-task-field-error" role="alert">
        {taskText(locale, errors[field]!)}
      </span>
    );

  return (
    <div className="cf-task-form-fields">
      <label htmlFor="cf-task-title">{taskText(locale, 'taskTitle')}</label>
      <input
        id="cf-task-title"
        value={values.title}
        maxLength={200}
        required
        disabled={disabled}
        aria-invalid={Boolean(errors.title)}
        onChange={event => change('title', event.target.value)}
      />
      {problem('title')}

      <label htmlFor="cf-task-description">{taskText(locale, 'taskDescription')}</label>
      <textarea
        id="cf-task-description"
        value={values.description}
        maxLength={10000}
        rows={4}
        disabled={disabled}
        aria-invalid={Boolean(errors.description)}
        onChange={event => change('description', event.target.value)}
      />
      {problem('description')}

      <label htmlFor="cf-task-assignee">{taskText(locale, 'assignee')}</label>
      <select
        id="cf-task-assignee"
        value={values.assigneeId}
        required
        disabled={disabled || participants.length === 0}
        aria-invalid={Boolean(errors.assigneeId)}
        onChange={event => change('assigneeId', event.target.value)}
      >
        <option value="">{taskText(locale, 'chooseAssignee')}</option>
        {participants.map(person => (
          <option key={person.id} value={person.id}>
            {person.firstName} {person.lastName}
          </option>
        ))}
      </select>
      {participants.length === 0 && <p className="cf-task-form-note">{taskText(locale, 'noParticipants')}</p>}
      {problem('assigneeId')}

      <label htmlFor="cf-task-priority">{taskText(locale, 'priority')}</label>
      <select
        id="cf-task-priority"
        value={values.priority}
        disabled={disabled}
        aria-invalid={Boolean(errors.priority)}
        onChange={event => change('priority', event.target.value as TaskPriority)}
      >
        {priorities.map(priority => (
          <option key={priority} value={priority}>
            {taskText(locale, `priority${priority}`)}
          </option>
        ))}
      </select>
      {problem('priority')}

      <label htmlFor="cf-task-deadline">{taskText(locale, 'dueDate')}</label>
      <input
        id="cf-task-deadline"
        type="date"
        value={values.deadline}
        required
        disabled={disabled}
        aria-invalid={Boolean(errors.deadline)}
        onChange={event => change('deadline', event.target.value)}
      />
      {problem('deadline')}
    </div>
  );
};
