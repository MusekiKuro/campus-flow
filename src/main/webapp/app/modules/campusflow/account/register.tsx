import React, { useEffect, useState } from 'react';
import axios from 'axios';
import { Link, useLocation, useNavigate } from 'react-router';
import type { InvitationPreviewDTO, Locale } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { campusApi, requestState, validPassword, type RequestState as State } from '../shared/api-client';
import { invitationApi } from '../admin/invitation-api';
import { message } from '../shared/locale';
import { RequestState } from '../shell/request-state';

type RegistrationField = 'firstName' | 'lastName' | 'password' | 'confirmPassword';
type RegistrationValidation = { key: 'required' | 'passwordLength' | 'passwordMismatch'; field: RegistrationField };
type InviteState = 'none' | 'checking' | 'valid' | 'invalid';

export const Register = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const location = useLocation();
  const navigate = useNavigate();
  // The token is read once and removed from the address bar so it does not linger in history or referrers.
  const [token] = useState(() => new URLSearchParams(location.search).get('invite') || '');
  const [inviteState, setInviteState] = useState<InviteState>(token ? 'checking' : 'none');
  const [invitation, setInvitation] = useState<InvitationPreviewDTO>();
  const [form, setForm] = useState({ firstName: '', lastName: '', password: '' });
  const [confirmPassword, setConfirmPassword] = useState('');
  const [status, setStatus] = useState<State>('ready');
  const [rateLimited, setRateLimited] = useState(false);
  const [done, setDone] = useState(false);
  const [validation, setValidation] = useState<RegistrationValidation | null>(null);
  useEffect(() => {
    if (!token) return undefined;
    let active = true;
    navigate(location.pathname, { replace: true });
    invitationApi
      .preview(token)
      .then(result => {
        if (!active) return;
        setInvitation(result);
        setInviteState('valid');
      })
      .catch(() => {
        if (active) setInviteState('invalid');
      });
    return () => {
      active = false;
    };
  }, [token]);
  const validateField = (key: RegistrationValidation['key'], field: RegistrationField) => {
    setValidation({ key, field });
    const id = field === 'confirmPassword' ? 'cf-confirm-password' : `cf-${field}`;
    document.getElementById(id)?.focus();
  };
  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    const missing: RegistrationField | undefined = !form.firstName
      ? 'firstName'
      : !form.lastName
        ? 'lastName'
        : !form.password
          ? 'password'
          : !confirmPassword
            ? 'confirmPassword'
            : undefined;
    if (missing) {
      validateField('required', missing);
      return;
    }
    if (!validPassword(form.password)) {
      validateField('passwordLength', 'password');
      return;
    }
    if (form.password !== confirmPassword) {
      validateField('passwordMismatch', 'confirmPassword');
      return;
    }
    setValidation(null);
    setRateLimited(false);
    setStatus('loading');
    try {
      await campusApi.register({ ...form, inviteToken: token, preferredLocale: locale });
      setDone(true);
      setStatus('ready');
    } catch (error) {
      if (axios.isAxiosError(error) && error.response?.status === 429) {
        setRateLimited(true);
        setStatus('ready');
      } else if (axios.isAxiosError(error) && error.response?.status === 403) {
        setInviteState('invalid');
        setStatus('ready');
      } else setStatus(requestState(error, true));
    }
  };
  const field = (key: keyof typeof form, type = 'text', autocomplete?: string) => (
    <React.Fragment key={key}>
      <label htmlFor={`cf-${key}`}>{message(locale, key)}</label>
      <input
        id={`cf-${key}`}
        type={type}
        autoComplete={autocomplete}
        required
        aria-invalid={validation?.field === key ? true : undefined}
        aria-describedby={
          key === 'password'
            ? `cf-password-requirements${validation?.field === 'password' ? ' cf-registration-error' : ''}`
            : validation?.field === key
              ? 'cf-registration-error'
              : undefined
        }
        value={form[key]}
        onChange={event => {
          setForm(previous => ({ ...previous, [key]: event.target.value }));
          setValidation(null);
        }}
      />
    </React.Fragment>
  );
  return (
    <section className="cf-account-panel">
      <p className="cf-eyebrow">CampusFlow</p>
      <h1>{message(locale, 'register')}</h1>
      {!done && inviteState === 'none' ? (
        <p role="status">
          {message(locale, 'inviteRequiredMessage')} <Link to="/login">{message(locale, 'login')}</Link>
        </p>
      ) : !done && inviteState === 'checking' ? (
        <p role="status">{message(locale, 'inviteChecking')}</p>
      ) : !done && inviteState === 'invalid' ? (
        <p role="alert">
          {message(locale, 'inviteInvalid')} <Link to="/login">{message(locale, 'login')}</Link>
        </p>
      ) : done ? (
        <p role="status">
          {message(locale, 'registrationDone')} <Link to="/login">{message(locale, 'login')}</Link>
        </p>
      ) : (
        <>
          <RequestState state={status} />
          {rateLimited && <p role="alert">{message(locale, 'authRateLimited')}</p>}
          {validation && (
            <p id="cf-registration-error" role="alert">
              {message(locale, validation.key)}
            </p>
          )}
          <form onSubmit={submit} noValidate>
            {field('firstName', 'text', 'given-name')}
            {field('lastName', 'text', 'family-name')}
            <label htmlFor="cf-invited-email">{message(locale, 'inviteEmailFixed')}</label>
            <input id="cf-invited-email" type="email" readOnly autoComplete="email" value={invitation?.email || ''} />
            {field('password', 'password', 'new-password')}
            <p className="cf-field-help" id="cf-password-requirements">
              {message(locale, 'passwordLength')}
            </p>
            <label htmlFor="cf-confirm-password">{message(locale, 'confirmPassword')}</label>
            <input
              id="cf-confirm-password"
              type="password"
              autoComplete="new-password"
              required
              aria-invalid={validation?.field === 'confirmPassword' ? true : undefined}
              aria-describedby={
                validation?.field === 'confirmPassword' ? 'cf-password-requirements cf-registration-error' : 'cf-password-requirements'
              }
              value={confirmPassword}
              onChange={event => {
                setConfirmPassword(event.target.value);
                setValidation(null);
              }}
            />
            <button className="cf-primary" type="submit" disabled={status === 'loading'}>
              {message(locale, status === 'loading' ? 'createBusy' : 'register')}
            </button>
          </form>
        </>
      )}
    </section>
  );
};
export default Register;
