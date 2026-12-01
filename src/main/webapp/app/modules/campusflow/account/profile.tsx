import React, { useEffect, useState } from 'react';
import type { AccountDTO, Locale, ProfileRequest } from 'app/shared/api/campusflow';
import { useAppDispatch, useAppSelector } from 'app/config/store';
import { accountUpdated, getAuthSessionEpoch, isAuthSessionCurrent } from 'app/shared/reducers/authentication';
import { setLocale } from 'app/shared/reducers/locale';
import { campusApi, requestState, type RequestState as State } from '../shared/api-client';
import { draftState } from '../shared/draft-state';
import { localeNames, message, supportedLocales } from '../shared/locale';
import { RequestState } from '../shell/request-state';

export const Profile = () => {
  const dispatch = useAppDispatch();
  const account = useAppSelector(state => state.authentication.account as AccountDTO);
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [form, setForm] = useState<ProfileRequest>({
    firstName: account.firstName || '',
    lastName: account.lastName || '',
    email: account.email || '',
    preferredLocale: account.preferredLocale || locale,
    expectedVersion: account.version || 0,
  });
  const [status, setStatus] = useState<State>('ready');
  const [saved, setSaved] = useState(false);
  const [current, setCurrent] = useState<AccountDTO | undefined>();
  const [unknownWritePending, setUnknownWritePending] = useState(false);
  const [validation, setValidation] = useState<{ key: 'required' | 'invalidEmail'; field: 'firstName' | 'lastName' | 'email' } | null>(
    null,
  );
  useEffect(() => {
    if (account.id) {
      const draft = draftState.get(account.id, 'profile', 'self') as ProfileRequest | undefined;
      if (draft) setForm(draft);
      else
        setForm({
          firstName: account.firstName,
          lastName: account.lastName,
          email: account.email,
          preferredLocale: account.preferredLocale,
          expectedVersion: account.version,
        });
    }
  }, [account.id]);
  const change = <K extends keyof ProfileRequest>(key: K, value: ProfileRequest[K]) => {
    const next = { ...form, [key]: value };
    setForm(next);
    setValidation(null);
    setSaved(false);
    draftState.set(account.id, 'profile', 'self', next);
  };
  const reconcile = async (writeWasUnknown: boolean, sessionEpoch: number) => {
    setStatus('loading');
    setCurrent(undefined);
    try {
      const latest = await campusApi.account();
      if (!isAuthSessionCurrent(sessionEpoch)) return;
      dispatch(accountUpdated({ account: latest, sessionEpoch }));
      if (
        writeWasUnknown &&
        latest.firstName === form.firstName &&
        latest.lastName === form.lastName &&
        latest.email === form.email &&
        latest.preferredLocale === form.preferredLocale
      ) {
        draftState.delete(account.id, 'profile', 'self');
        setForm({
          firstName: latest.firstName,
          lastName: latest.lastName,
          email: latest.email,
          preferredLocale: latest.preferredLocale,
          expectedVersion: latest.version,
        });
        await dispatch(setLocale(latest.preferredLocale));
        setUnknownWritePending(false);
        setSaved(true);
        setStatus('ready');
        return;
      }
      setCurrent(latest);
      setUnknownWritePending(false);
      setSaved(false);
      setStatus('conflict');
    } catch (error) {
      if (!isAuthSessionCurrent(sessionEpoch)) return;
      setStatus(writeWasUnknown ? 'unknown' : requestState(error));
    }
  };
  const reload = () => reconcile(unknownWritePending, getAuthSessionEpoch());
  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    const missing = (['firstName', 'lastName', 'email'] as const).find(key => !form[key]);
    if (missing) {
      setValidation({ key: 'required', field: missing });
      document.getElementById(`cf-${missing}`)?.focus();
      return;
    }
    const emailInput = document.getElementById('cf-email') as HTMLInputElement | null;
    if (emailInput?.validity.typeMismatch) {
      setValidation({ key: 'invalidEmail', field: 'email' });
      emailInput.focus();
      return;
    }
    setValidation(null);
    setStatus('loading');
    setSaved(false);
    const sessionEpoch = getAuthSessionEpoch();
    try {
      const updated = await campusApi.updateAccount(form);
      if (!isAuthSessionCurrent(sessionEpoch)) return;
      dispatch(accountUpdated({ account: updated, sessionEpoch }));
      draftState.delete(account.id, 'profile', 'self');
      await dispatch(setLocale(updated.preferredLocale));
      setForm({
        firstName: updated.firstName,
        lastName: updated.lastName,
        email: updated.email,
        preferredLocale: updated.preferredLocale,
        expectedVersion: updated.version,
      });
      setCurrent(undefined);
      setUnknownWritePending(false);
      setStatus('ready');
      setSaved(true);
    } catch (error) {
      if (!isAuthSessionCurrent(sessionEpoch)) return;
      const next = requestState(error, true);
      if (next === 'unknown' || next === 'conflict') {
        setUnknownWritePending(next === 'unknown');
        await reconcile(next === 'unknown', sessionEpoch);
      } else setStatus(next);
    }
  };
  return (
    <section className="cf-page cf-profile">
      <h1>{message(locale, 'profile')}</h1>
      <p>
        {message(locale, 'role')}:{' '}
        {message(
          locale,
          account.role === 'ADMIN' ? 'admin' : account.role === 'HEAD' ? 'head' : account.role === 'MENTOR' ? 'mentor' : 'student',
        )}
      </p>
      {saved && <p role="status">{message(locale, 'profileSaved')}</p>}
      <RequestState state={status} retry={reload} />
      {current && (
        <div className="cf-current">
          <p>{message(locale, 'currentProfile')}</p>
          <dl>
            <dt>{message(locale, 'firstName')}</dt>
            <dd>{current.firstName}</dd>
            <dt>{message(locale, 'lastName')}</dt>
            <dd>{current.lastName}</dd>
            <dt>{message(locale, 'email')}</dt>
            <dd>{current.email}</dd>
            <dt>{message(locale, 'preferredLocale')}</dt>
            <dd>{localeNames[current.preferredLocale]}</dd>
          </dl>
          <button
            type="button"
            onClick={() => {
              draftState.delete(account.id, 'profile', 'self');
              setForm({
                firstName: current.firstName,
                lastName: current.lastName,
                email: current.email,
                preferredLocale: current.preferredLocale,
                expectedVersion: current.version,
              });
              setCurrent(undefined);
              setUnknownWritePending(false);
              setStatus('ready');
            }}
          >
            {message(locale, 'useCurrentProfile')}
          </button>
          <button
            type="button"
            onClick={() => {
              const rebased = { ...form, expectedVersion: current.version };
              setForm(rebased);
              draftState.set(account.id, 'profile', 'self', rebased);
              setCurrent(undefined);
              setUnknownWritePending(false);
              setStatus('ready');
            }}
          >
            {message(locale, 'keepProfileDraft')}
          </button>
        </div>
      )}
      {validation && (
        <p id="cf-profile-error" role="alert">
          {message(locale, validation.key)}
        </p>
      )}
      <form onSubmit={submit} noValidate>
        {(['firstName', 'lastName', 'email'] as const).map(key => (
          <React.Fragment key={key}>
            <label htmlFor={`cf-${key}`}>{message(locale, key)}</label>
            <input
              id={`cf-${key}`}
              type={key === 'email' ? 'email' : 'text'}
              required
              disabled={status === 'loading'}
              aria-invalid={validation?.field === key ? true : undefined}
              aria-describedby={validation?.field === key ? 'cf-profile-error' : undefined}
              value={form[key]}
              onChange={event => change(key, event.target.value)}
            />
          </React.Fragment>
        ))}
        <label htmlFor="cf-profile-locale">{message(locale, 'preferredLocale')}</label>
        <select
          id="cf-profile-locale"
          value={form.preferredLocale}
          disabled={status === 'loading'}
          onChange={event => change('preferredLocale', event.target.value as Locale)}
        >
          {supportedLocales.map(key => (
            <option key={key} value={key}>
              {localeNames[key]}
            </option>
          ))}
        </select>
        <button className="cf-primary" type="submit" disabled={status === 'loading' || unknownWritePending}>
          {message(locale, status === 'loading' ? 'saveBusy' : 'save')}
        </button>
      </form>
    </section>
  );
};
export default Profile;
