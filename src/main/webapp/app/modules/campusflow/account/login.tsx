import React, { useRef, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router';
import { useAppDispatch, useAppSelector } from 'app/config/store';
import { login, type LoginOutcome } from 'app/shared/reducers/authentication';
import { message, safeReturnUrl, type MessageKey } from '../shared/locale';
import type { Locale } from 'app/shared/api/campusflow';
import { showcaseText } from '../showcase/showcase-copy';

type LoginErrorKey = Exclude<LoginOutcome, 'authenticated'> | 'required' | 'invalidEmail';

export const Login = () => {
  const dispatch = useAppDispatch();
  const navigate = useNavigate();
  const location = useLocation();
  const authenticated = useAppSelector(state => state.authentication.isAuthenticated);
  const sessionExpired = useAppSelector(state => Boolean(state.authentication.redirectMessage));
  const locale = useAppSelector(state => (state.locale.currentLocale || 'kk') as Locale);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<LoginErrorKey | null>(null);
  const [passwordVisible, setPasswordVisible] = useState(false);
  const emailInputRef = useRef<HTMLInputElement>(null);
  const passwordInputRef = useRef<HTMLInputElement>(null);
  const [signedOut] = useState<'loggedOut' | 'logoutUnknown' | undefined>(location.state?.logout);
  const errorMessages: Record<LoginErrorKey, MessageKey> = {
    invalidCredentials: 'invalidCredentials',
    loginDenied: 'loginDenied',
    loginUnavailable: 'loginUnavailable',
    authRateLimited: 'authRateLimited',
    required: 'required',
    invalidEmail: 'invalidEmail',
  };
  const target = safeReturnUrl(
    typeof location.state?.from === 'string'
      ? location.state.from
      : location.state?.from?.pathname
        ? `${location.state.from.pathname}${location.state.from.search || ''}`
        : new URLSearchParams(location.search).get('returnTo'),
  );
  const invalidFields = error === 'required' || error === 'invalidEmail' || error === 'invalidCredentials';
  if (authenticated) return <Navigate to={target} replace />;
  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (emailInputRef.current?.validity.valueMissing) {
      setError('required');
      emailInputRef.current.focus();
      return;
    }
    if (emailInputRef.current?.validity.typeMismatch) {
      setError('invalidEmail');
      emailInputRef.current.focus();
      return;
    }
    if (password.length === 0) {
      setError('required');
      passwordInputRef.current?.focus();
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const outcome = await dispatch(login(email, password));
      if (outcome === 'authenticated') navigate(target, { replace: true });
      else setError(outcome);
    } catch {
      setError('loginUnavailable');
    } finally {
      setBusy(false);
    }
  };
  return (
    <section className="cf-account-panel">
      <p className="cf-eyebrow">CampusFlow</p>
      <h1>{message(locale, 'login')}</h1>
      {signedOut && <p role="status">{message(locale, signedOut)}</p>}
      {sessionExpired && <p role="status">{message(locale, 'expired')}</p>}
      {error && (
        <div id="cf-login-error" role="alert">
          {message(locale, errorMessages[error])}
        </div>
      )}
      <form onSubmit={submit} noValidate>
        <label htmlFor="cf-email">{message(locale, 'email')}</label>
        <input
          id="cf-email"
          ref={emailInputRef}
          type="email"
          autoComplete="username"
          required
          aria-invalid={invalidFields ? true : undefined}
          aria-describedby={error ? 'cf-login-error' : undefined}
          value={email}
          onChange={event => {
            setEmail(event.target.value);
            setError(null);
          }}
        />
        <label htmlFor="cf-password">{message(locale, 'password')}</label>
        <div className="cf-password-control">
          <input
            id="cf-password"
            ref={passwordInputRef}
            type={passwordVisible ? 'text' : 'password'}
            autoComplete="current-password"
            required
            aria-invalid={invalidFields ? true : undefined}
            aria-describedby={error ? 'cf-login-error' : undefined}
            value={password}
            onChange={event => {
              setPassword(event.target.value);
              setError(null);
            }}
          />
          <button
            className="cf-password-toggle"
            type="button"
            aria-pressed={passwordVisible}
            aria-label={message(locale, passwordVisible ? 'hidePassword' : 'showPassword')}
            onClick={() => setPasswordVisible(value => !value)}
          >
            {message(locale, passwordVisible ? 'hidePassword' : 'showPassword')}
          </button>
        </div>
        <button className="cf-primary" type="submit" disabled={busy}>
          {message(locale, busy ? 'signInBusy' : 'login')}
        </button>
      </form>
      <p className="cf-field-help">{message(locale, 'inviteRequiredMessage')}</p>
      <Link to="/showcase">{showcaseText(locale, 'showcaseLink')}</Link>
    </section>
  );
};
export default Login;
