import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { AssistantMessageDTO, AssistantSourceDTO, Locale, ProjectDTO } from 'app/shared/api/campusflow';
import { useTeamSession } from '../teams/team-session';
import { assistantApi } from './assistant-api';
import './assistant.scss';

type Copy = {
  title: string;
  intro: string;
  disclosure: string;
  question: string;
  send: string;
  cancel: string;
  clear: string;
  source: string;
  project: string;
  task: string;
  milestone: string;
  disabled: string;
  loading: string;
  unavailable: string;
  rateLimited: string;
  providerError: string;
  timeout: string;
  genericError: string;
  contextLimited: string;
  empty: string;
  suggestions: string[];
};

const copy: Record<Locale, Copy> = {
  en: {
    title: 'AI assistant',
    intro: 'Ask about this project’s status, tasks, milestones, or deadlines.',
    disclosure:
      'Your question and project information may be sent to Inception AI or OpenRouter and its model providers. The answer may contain errors.',
    question: 'Your question',
    send: 'Send',
    cancel: 'Cancel',
    clear: 'Clear conversation',
    source: 'Sources',
    project: 'Project',
    task: 'Task',
    milestone: 'Milestone',
    disabled: 'The assistant is not enabled for this project.',
    loading: 'Checking assistant availability…',
    unavailable: 'The assistant could not be reached. Try again later.',
    rateLimited: 'Too many requests. Wait a moment before trying again.',
    providerError: 'The assistant could not complete this request.',
    timeout: 'The request took too long. Your question is still here; you can try again.',
    genericError: 'Could not send the question. Your text is still here; you can try again.',
    contextLimited: 'Some project information was omitted because the context limit was reached.',
    empty: 'Your conversation appears here.',
    suggestions: ['What is the current project status?', 'Which tasks should we focus on next?', 'What deadlines are coming up?'],
  },
  ru: {
    title: 'ИИ-помощник',
    intro: 'Спросите о статусе проекта, задачах, этапах или сроках.',
    disclosure:
      'Ваш вопрос и сведения проекта могут передаваться Inception AI или OpenRouter и провайдерам моделей OpenRouter. Ответ может содержать ошибки.',
    question: 'Ваш вопрос',
    send: 'Отправить',
    cancel: 'Отменить',
    clear: 'Очистить переписку',
    source: 'Источники',
    project: 'Проект',
    task: 'Задача',
    milestone: 'Этап',
    disabled: 'Помощник для этого проекта выключен.',
    loading: 'Проверяем доступность помощника…',
    unavailable: 'Не удалось связаться с помощником. Попробуйте позже.',
    rateLimited: 'Слишком много запросов. Подождите немного и попробуйте снова.',
    providerError: 'Помощник не смог обработать запрос.',
    timeout: 'Запрос выполнялся слишком долго. Ваш вопрос сохранён — можно попробовать снова.',
    genericError: 'Не удалось отправить вопрос. Текст сохранён — можно попробовать снова.',
    contextLimited: 'Часть сведений проекта не вошла в контекст из-за ограничения размера.',
    empty: 'Здесь появится переписка.',
    suggestions: ['Каков текущий статус проекта?', 'Какие задачи стоит выполнить следующими?', 'Какие сроки приближаются?'],
  },
  kk: {
    title: 'AI көмекші',
    intro: 'Жобаның күйі, тапсырмалары, кезеңдері немесе мерзімдері туралы сұраңыз.',
    disclosure:
      'Сұрағыңыз бен жоба мәліметтері Inception AI немесе OpenRouter және оның модель провайдерлеріне жіберілуі мүмкін. Жауапта қателер болуы мүмкін.',
    question: 'Сұрағыңыз',
    send: 'Жіберу',
    cancel: 'Болдырмау',
    clear: 'Әңгімені тазарту',
    source: 'Дереккөздер',
    project: 'Жоба',
    task: 'Тапсырма',
    milestone: 'Кезең',
    disabled: 'Бұл жоба үшін көмекші қосылмаған.',
    loading: 'Көмекшінің қолжетімділігін тексеру…',
    unavailable: 'Көмекшіге қосылмады. Кейінірек қайталап көріңіз.',
    rateLimited: 'Сұраулар тым көп. Біраз күтіп, қайталап көріңіз.',
    providerError: 'Көмекші сұрауды орындай алмады.',
    timeout: 'Сұрау тым ұзақ орындалды. Сұрағыңыз сақталды, қайта жіберіп көріңіз.',
    genericError: 'Сұрақ жіберілмеді. Мәтін сақталды, қайта жіберіп көріңіз.',
    contextLimited: 'Көлем шегіне байланысты жоба мәліметтерінің бір бөлігі контекстке кірмеді.',
    empty: 'Әңгіме осы жерде көрсетіледі.',
    suggestions: ['Жобаның қазіргі күйі қандай?', 'Келесі кезекте қандай тапсырмаларға назар аудару керек?', 'Жақын мерзімдер қандай?'],
  },
};

type ChatLine = { role: 'user' | 'assistant'; content: string; sources?: AssistantSourceDTO[]; contextLimited?: boolean };
const maxHistoryMessages = 6;
const maxHistoryCharacters = 12000;

export const sourcePath = (source: AssistantSourceDTO, projectId: number): string | undefined => {
  const prefix = `/projects/${projectId}`;
  if (source.type === 'PROJECT' && source.id === `project:${projectId}` && source.url === `${prefix}/overview`) return source.url;
  if (source.type === 'TASK' && /^task:[1-9]\d*$/.test(source.id) && source.url === `${prefix}/tasks?task=${source.id.slice(5)}`)
    return source.url;
  if (
    source.type === 'MILESTONE' &&
    /^milestone:[1-9]\d*$/.test(source.id) &&
    source.url === `${prefix}/milestones?milestoneId=${source.id.slice(10)}`
  )
    return source.url;
  return undefined;
};

const sourceLabel = (source: AssistantSourceDTO, text: Copy) =>
  `${source.type === 'PROJECT' ? text.project : source.type === 'TASK' ? text.task : text.milestone}: ${source.title}`;

const historyForRequest = (lines: ChatLine[]): AssistantMessageDTO[] => {
  const completed = lines.slice(-maxHistoryMessages).map(({ role, content }) => ({ role, content }));
  while (completed.length && completed.reduce((total, item) => total + item.content.length, 0) > maxHistoryCharacters) completed.shift();
  return completed;
};

export const AssistantTab = ({ project }: { project: ProjectDTO }) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = (useAppSelector(state => state.locale.currentLocale) || 'kk') as Locale;
  const text = copy[locale];
  const session = useTeamSession(accountId, project.id);
  const [status, setStatus] = useState<'loading' | 'enabled' | 'disabled' | 'error'>('loading');
  const [lines, setLines] = useState<ChatLine[]>([]);
  const [question, setQuestion] = useState('');
  const [error, setError] = useState('');
  const [sending, setSending] = useState(false);
  const controllerRef = useRef<AbortController | undefined>(undefined);
  const history = useMemo(() => historyForRequest(lines), [lines]);

  useEffect(() => {
    const current = session.capture();
    const controller = new AbortController();
    void assistantApi
      .status(project.id, controller.signal)
      .then(result => {
        if (!current() || controller.signal.aborted) return;
        setStatus(result.enabled ? 'enabled' : 'disabled');
      })
      .catch(() => {
        if (!current() || controller.signal.aborted) return;
        setStatus('error');
      });
    return () => {
      controller.abort();
      controllerRef.current?.abort();
    };
  }, [project.id, accountId]);

  const send = async (value = question) => {
    const trimmed = value.trim();
    if (!trimmed || trimmed.length > 2000 || status !== 'enabled' || sending) return;
    const isCurrent = session.capture();
    const controller = new AbortController();
    controllerRef.current = controller;
    setSending(true);
    setError('');
    setQuestion(trimmed);
    try {
      const response = await assistantApi.chat(project.id, { question: trimmed, locale, history }, controller.signal);
      if (!isCurrent() || controller.signal.aborted) return;
      setLines(current => {
        const updated: ChatLine[] = [
          ...current,
          { role: 'user', content: trimmed },
          {
            role: 'assistant',
            content: response.answer,
            sources: response.sources,
            contextLimited: response.contextLimited,
          },
        ];
        return updated.slice(-20);
      });
      setQuestion('');
    } catch (reason) {
      if (!isCurrent() || controller.signal.aborted) return;
      const code =
        typeof reason === 'object' && reason !== null && 'response' in reason
          ? (reason as { response?: { data?: { code?: string } } }).response?.data?.code
          : undefined;
      setError(
        code === 'assistant.rateLimited'
          ? text.rateLimited
          : code === 'assistant.timeout'
            ? text.timeout
            : code === 'assistant.providerError'
              ? text.providerError
              : code === 'assistant.unavailable'
                ? text.unavailable
                : text.genericError,
      );
    } finally {
      if (controllerRef.current === controller) {
        controllerRef.current = undefined;
        if (isCurrent()) setSending(false);
      }
    }
  };

  const cancel = () => controllerRef.current?.abort();
  const clear = () => {
    controllerRef.current?.abort();
    controllerRef.current = undefined;
    setSending(false);
    setLines([]);
    setQuestion('');
    setError('');
  };
  return (
    <section className="cf-assistant" aria-labelledby="cf-assistant-title">
      <header className="cf-assistant-heading">
        <h2 id="cf-assistant-title">{text.title}</h2>
        <p>{text.intro}</p>
      </header>
      {status === 'loading' && <p role="status">{text.loading}</p>}
      {status === 'disabled' && (
        <p className="cf-assistant-notice" role="status">
          {text.disabled}
        </p>
      )}
      {status === 'error' && (
        <p className="cf-assistant-notice" role="status">
          {text.unavailable}
        </p>
      )}
      {status === 'enabled' && (
        <>
          <p className="cf-assistant-disclosure">{text.disclosure}</p>
          <div className="cf-assistant-chat" aria-live="polite" aria-relevant="additions text">
            {!lines.length && <p className="cf-assistant-empty">{text.empty}</p>}
            {lines.map((line, index) => (
              <article key={`${index}-${line.role}`} className={`cf-assistant-message cf-assistant-message-${line.role}`}>
                <p>{line.content}</p>
                {line.contextLimited && <p className="cf-assistant-limited">{text.contextLimited}</p>}
                {line.sources?.length ? (
                  <div className="cf-assistant-sources">
                    <h3>{text.source}</h3>
                    <ul>
                      {line.sources.map(source => {
                        const href = sourcePath(source, project.id);
                        return href ? (
                          <li key={source.id}>
                            <a href={href}>{sourceLabel(source, text)}</a>
                          </li>
                        ) : null;
                      })}
                    </ul>
                  </div>
                ) : null}
              </article>
            ))}
            {sending && <p role="status">{text.loading}</p>}
          </div>
          {lines.length === 0 && !question && (
            <div className="cf-assistant-suggestions" aria-label={text.title}>
              {text.suggestions.map(suggestion => (
                <button type="button" key={suggestion} onClick={() => void send(suggestion)} disabled={sending}>
                  {suggestion}
                </button>
              ))}
            </div>
          )}
          {error && (
            <p className="cf-assistant-error" role="alert">
              {error}
            </p>
          )}
          <form
            className="cf-assistant-composer"
            onSubmit={event => {
              event.preventDefault();
              void send();
            }}
          >
            <label htmlFor="cf-assistant-question">{text.question}</label>
            <textarea
              id="cf-assistant-question"
              value={question}
              maxLength={2000}
              rows={3}
              disabled={status !== 'enabled'}
              onChange={event => setQuestion(event.target.value)}
              onKeyDown={event => {
                if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
                  event.preventDefault();
                  void send();
                }
              }}
            />
            <div className="cf-assistant-actions">
              <button className="cf-primary" type="submit" disabled={sending || !question.trim()}>
                {text.send}
              </button>
              {sending && (
                <button type="button" onClick={cancel}>
                  {text.cancel}
                </button>
              )}
              <button type="button" onClick={clear}>
                {text.clear}
              </button>
            </div>
          </form>
        </>
      )}
    </section>
  );
};
