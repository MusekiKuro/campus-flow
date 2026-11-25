import React, { useRef, useState } from 'react';
import axios from 'axios';
import { Link } from 'react-router';
import type { Locale } from 'app/shared/api/campusflow';
import { useAppSelector } from 'app/config/store';
import { campusApi, requestState, validPassword, type RequestState as State } from '../shared/api-client';
import { message } from '../shared/locale';
import { RequestState } from '../shell/request-state';

type RegistrationField = 'firstName' | 'lastName' | 'email' | 'password' | 'confirmPassword';
type RegistrationValidation = { key: 'required' | 'invalidEmail' | 'passwordLength' | 'passwordMismatch'; field: RegistrationField };

export const Register = () => {
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [form, setForm] = useState({ firstName: '', lastName: '', email: '', password: '' });
  const [confirmPassword, setConfirmPassword] = useState('');
  const [status, setStatus] = useState<State>('ready');
  const [rateLimited, setRateLimited] = useState(false);
  const [done, setDone] = useState(false);
  const [validation, setValidation] = useState<RegistrationValidation | null>(null);
  const emailInputRef = useRef<HTMLInputElement>(null);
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
        : !form.email
          ? 'email'
          : !form.password
            ? 'password'
            : !confirmPassword
              ? 'confirmPassword'
              : undefined;
    if (missing) {
      validateField('required', missing);
      return;
    }
    if (emailInputRef.current?.validity.typeMismatch) {
      validateField('invalidEmail', 'email');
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
      await campusApi.register({ ...form, preferredLocale: locale });
      setDone(true);
      setStatus('ready');
    } catch (error) {
      if (axios.isAxiosError(error) && error.response?.status === 429) {
        setRateLimited(true);
        setStatus('ready');
      } else setStatus(requestState(error, true));
    }
  };
  const field = (key: keyof typeof form, type = 'text', autocomplete?: string) => (
    <React.Fragment key={key}>
      <label htmlFor={`cf-${key}`}>{message(locale, key)}</label>
      <input
        id={`cf-${key}`}
        ref={key === 'email' ? emailInputRef : undefined}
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
      {done ? (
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
            {field('email', 'email', 'email')}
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
