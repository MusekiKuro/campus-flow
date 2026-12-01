import React, { useEffect, useRef, useState } from 'react';
import { useAppSelector } from 'app/config/store';
import type { Locale, MentorBriefResponseDTO, ProjectDTO } from 'app/shared/api/campusflow';
import { useTeamSession } from '../teams/team-session';
import { assistantApi } from './assistant-api';
import { sourcePath } from './assistant-tab';
import './assistant.scss';

type Copy = {
  title: string;
  intro: string;
  disclosure: string;
  generate: string;
  regenerate: string;
  generating: string;
  cancel: string;
  summary: string;
  risks: string;
  balance: string;
  questions: string;
  sources: string;
  project: string;
  task: string;
  milestone: string;
  disabled: string;
  checking: string;
  cachedAt: string;
  contextLimited: string;
  unavailable: string;
  rateLimited: string;
  providerError: string;
  timeout: string;
  forbidden: string;
  genericError: string;
};

const copy: Record<Locale, Copy> = {
  en: {
    title: 'AI pre-review brief',
    intro: 'A short summary of the project before review or defense. Generated only when you click the button.',
    disclosure:
      'Project information (without participant names) may be sent to Inception AI or OpenRouter and its model providers. The brief may contain errors; verify it against the sources.',
    generate: 'Generate brief',
    regenerate: 'Regenerate brief',
    generating: 'Generating the brief…',
    cancel: 'Cancel',
    summary: 'Summary',
    risks: 'Risks and returns',
    balance: 'Team balance',
    questions: 'Suggested questions for the team',
    sources: 'Sources',
    project: 'Project',
    task: 'Task',
    milestone: 'Milestone',
    disabled: 'The assistant is not enabled for this project.',
    checking: 'Checking assistant availability…',
    cachedAt: 'Data as of',
    contextLimited: 'Some project information was omitted because the context limit was reached.',
    unavailable: 'The assistant could not be reached. Try again later.',
    rateLimited: 'Too many requests. Wait a moment before trying again.',
    providerError: 'The assistant could not prepare the brief.',
    timeout: 'The request took too long. You can try again.',
    forbidden: 'The brief is available only to the assigned mentor.',
    genericError: 'Could not generate the brief. You can try again.',
  },
  ru: {
    title: 'ИИ-сводка перед проверкой',
    intro: 'Краткая сводка по проекту перед ревью или защитой. Создаётся только по нажатию кнопки.',
    disclosure:
      'Сведения проекта (без имён участников) могут передаваться Inception AI или OpenRouter и провайдерам моделей OpenRouter. Сводка может содержать ошибки; проверяйте по источникам.',
    generate: 'Создать сводку',
    regenerate: 'Создать заново',
    generating: 'Готовим сводку…',
    cancel: 'Отменить',
    summary: 'Резюме',
    risks: 'Риски и возвраты',
    balance: 'Баланс команды',
    questions: 'Вопросы команде',
    sources: 'Источники',
    project: 'Проект',
    task: 'Задача',
    milestone: 'Этап',
    disabled: 'Помощник для этого проекта выключен.',
    checking: 'Проверяем доступность помощника…',
    cachedAt: 'Данные на',
    contextLimited: 'Часть сведений проекта не вошла в контекст из-за ограничения размера.',
    unavailable: 'Не удалось связаться с помощником. Попробуйте позже.',
    rateLimited: 'Слишком много запросов. Подождите немного и попробуйте снова.',
    providerError: 'Помощник не смог подготовить сводку.',
    timeout: 'Запрос выполнялся слишком долго. Можно попробовать снова.',
    forbidden: 'Сводка доступна только назначенному наставнику.',
    genericError: 'Не удалось создать сводку. Можно попробовать снова.',
  },
  kk: {
    title: 'Тексеру алдындағы AI жиынтығы',
    intro: 'Рецензия немесе қорғау алдындағы жоба бойынша қысқа жиынтық. Тек батырманы басқанда жасалады.',
    disclosure:
      'Жоба мәліметтері (қатысушылардың аттарынсыз) Inception AI немесе OpenRouter және оның модель провайдерлеріне жіберілуі мүмкін. Жиынтықта қателер болуы мүмкін; дереккөздер бойынша тексеріңіз.',
    generate: 'Жиынтық жасау',
    regenerate: 'Қайта жасау',
    generating: 'Жиынтық дайындалуда…',
    cancel: 'Болдырмау',
    summary: 'Қысқаша мазмұны',
    risks: 'Тәуекелдер және қайтарулар',
    balance: 'Команда теңгерімі',
    questions: 'Командаға сұрақтар',
    sources: 'Дереккөздер',
    project: 'Жоба',
    task: 'Тапсырма',
    milestone: 'Кезең',
    disabled: 'Бұл жоба үшін көмекші қосылмаған.',
    checking: 'Көмекшінің қолжетімділігін тексеру…',
    cachedAt: 'Деректер күні',
    contextLimited: 'Көлем шегіне байланысты жоба мәліметтерінің бір бөлігі контекстке кірмеді.',
    unavailable: 'Көмекшіге қосылмады. Кейінірек қайталап көріңіз.',
    rateLimited: 'Сұраулар тым көп. Біраз күтіп, қайталап көріңіз.',
    providerError: 'Көмекші жиынтықты дайындай алмады.',
    timeout: 'Сұрау тым ұзақ орындалды. Қайталап көруге болады.',
    forbidden: 'Жиынтық тек тағайындалған тәлімгерге қолжетімді.',
    genericError: 'Жиынтықты жасау мүмкін болмады. Қайталап көруге болады.',
  },
};

const cacheKey = (accountId: number | undefined, projectId: number, locale: Locale) => `cf.mentorBrief:${accountId}:${projectId}:${locale}`;

const isBrief = (value: unknown): value is MentorBriefResponseDTO => {
  if (typeof value !== 'object' || value === null) return false;
  const brief = value as Partial<MentorBriefResponseDTO>;
  return (
    typeof brief.summary === 'string' &&
    typeof brief.risksAndReturns === 'string' &&
    typeof brief.teamBalance === 'string' &&
    typeof brief.provider === 'string' &&
    typeof brief.model === 'string' &&
    typeof brief.asOf === 'string' &&
    Array.isArray(brief.suggestedQuestions) &&
    brief.suggestedQuestions.every(item => typeof item?.question === 'string' && Array.isArray(item.sources))
  );
};

const readCache = (key: string): MentorBriefResponseDTO | undefined => {
  try {
    const raw = window.sessionStorage.getItem(key);
    if (!raw) return undefined;
    const parsed: unknown = JSON.parse(raw);
    return isBrief(parsed) ? parsed : undefined;
  } catch {
    return undefined;
  }
};

const writeCache = (key: string, brief: MentorBriefResponseDTO) => {
  try {
    window.sessionStorage.setItem(key, JSON.stringify(brief));
  } catch {
    // The cache is a convenience only.
  }
};

const errorCode = (reason: unknown): string | undefined =>
  typeof reason === 'object' && reason !== null && 'response' in reason
    ? (reason as { response?: { data?: { code?: string } } }).response?.data?.code
    : undefined;

const errorStatus = (reason: unknown): number | undefined =>
  typeof reason === 'object' && reason !== null && 'response' in reason
    ? (reason as { response?: { status?: number } }).response?.status
    : undefined;

export const MentorAiBriefCard = ({ project, collapsible = false }: { project: ProjectDTO; collapsible?: boolean }) => {
  const accountId = useAppSelector(state => state.authentication.account.id);
  const locale = (useAppSelector(state => state.locale.currentLocale) || 'kk') as Locale;
  const text = copy[locale];
  const session = useTeamSession(accountId, project.id);
  const key = cacheKey(accountId, project.id, locale);
  const [status, setStatus] = useState<'loading' | 'enabled' | 'disabled' | 'error'>('loading');
  const [brief, setBrief] = useState<MentorBriefResponseDTO | undefined>(() => readCache(key));
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const controllerRef = useRef<AbortController | undefined>(undefined);

  useEffect(() => {
    setBrief(readCache(key));
    setError('');
  }, [key]);

  useEffect(() => {
    const current = session.current();
    const controller = new AbortController();
    setStatus('loading');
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

  const generate = async () => {
    if (busy || status !== 'enabled') return;
    const isCurrent = session.capture();
    const controller = new AbortController();
    controllerRef.current = controller;
    setBusy(true);
    setError('');
    try {
      const response = await assistantApi.mentorBrief(project.id, { locale }, controller.signal);
      if (!isCurrent() || controller.signal.aborted) return;
      setBrief(response);
      writeCache(key, response);
    } catch (reason) {
      if (!isCurrent() || controller.signal.aborted) return;
      const code = errorCode(reason);
      setError(
        errorStatus(reason) === 403
          ? text.forbidden
          : code === 'assistant.rateLimited'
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
        if (isCurrent()) setBusy(false);
      }
    }
  };

  const sourceLabel = (type: string, title: string) =>
    `${type === 'PROJECT' ? text.project : type === 'TASK' ? text.task : text.milestone}: ${title}`;

  const body = (
    <>
      <p className="cf-assistant-disclosure">{text.disclosure}</p>
      {status === 'loading' && <p role="status">{text.checking}</p>}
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
      <div className="cf-assistant-actions">
        <button className="cf-primary" type="button" onClick={() => void generate()} disabled={busy || status !== 'enabled'}>
          {brief ? text.regenerate : text.generate}
        </button>
        {busy && (
          <button type="button" onClick={() => controllerRef.current?.abort()}>
            {text.cancel}
          </button>
        )}
      </div>
      {busy && <p role="status">{text.generating}</p>}
      {error && (
        <p className="cf-assistant-error" role="alert">
          {error}
        </p>
      )}
      {brief && (
        <div className="cf-brief-result">
          <p className="cf-brief-badge" data-testid="mentor-brief-badge">
            <span>{brief.provider}</span> · <span>{brief.model}</span> · {text.cachedAt}{' '}
            <time dateTime={brief.asOf}>{new Date(brief.asOf).toLocaleString(locale)}</time>
          </p>
          {brief.contextLimited && <p className="cf-assistant-limited">{text.contextLimited}</p>}
          <h3>{text.summary}</h3>
          <p className="cf-brief-text">{brief.summary}</p>
          <h3>{text.risks}</h3>
          <p className="cf-brief-text">{brief.risksAndReturns}</p>
          <h3>{text.balance}</h3>
          <p className="cf-brief-text">{brief.teamBalance}</p>
          <h3>{text.questions}</h3>
          <ol className="cf-brief-questions">
            {brief.suggestedQuestions.map((item, index) => (
              <li key={`${index}-${item.question}`}>
                <p className="cf-brief-text">{item.question}</p>
                <ul className="cf-assistant-sources" aria-label={text.sources}>
                  {item.sources.map(source => {
                    const href = sourcePath(source, project.id);
                    return href ? (
                      <li key={source.id}>
                        <a href={href}>{sourceLabel(source.type, source.title)}</a>
                      </li>
                    ) : null;
                  })}
                </ul>
              </li>
            ))}
          </ol>
        </div>
      )}
    </>
  );

  if (collapsible)
    return (
      <details className="cf-assistant cf-brief-card cf-brief-collapsible">
        <summary>{text.title}</summary>
        <p className="cf-brief-intro">{text.intro}</p>
        {body}
      </details>
    );
  return (
    <section className="cf-assistant cf-brief-card" aria-labelledby={`cf-brief-title-${project.id}`}>
      <header className="cf-assistant-heading">
        <h2 id={`cf-brief-title-${project.id}`}>{text.title}</h2>
        <p>{text.intro}</p>
      </header>
      {body}
    </section>
  );
};
