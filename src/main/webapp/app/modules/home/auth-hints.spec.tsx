import React from 'react';
import { configureStore } from '@reduxjs/toolkit';
import { cleanup, render, screen } from '@testing-library/react';
import { TranslatorContext } from 'react-jhipster';
import { Provider } from 'react-redux';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeAll, describe, expect, it } from 'vitest';

import en from '../../../i18n/en/global.json';
import kk from '../../../i18n/kk/global.json';
import ru from '../../../i18n/ru/global.json';
import authentication, { initialState as authenticationInitialState } from 'app/shared/reducers/authentication';
import locale from 'app/shared/reducers/locale';
import { RegisterPage } from '../account/register/register';
import { Home } from './home';
import register from '../account/register/register.reducer';

const translations = { en, ru, kk };
const languages = Object.keys(translations) as (keyof typeof translations)[];

const renderPage = (component: React.ReactNode, language: keyof typeof translations) => {
  TranslatorContext.setLocale(language);
  const store = configureStore({
    reducer: { authentication, locale, register },
    preloadedState: {
      authentication: authenticationInitialState,
      locale: { currentLocale: language, loadedKeys: [], lastChange: TranslatorContext.context.lastChange },
    },
  });
  return render(
    <Provider store={store}>
      <MemoryRouter>{component}</MemoryRouter>
    </Provider>,
  );
};

beforeAll(() => {
  languages.forEach(language => TranslatorContext.registerTranslations(language, translations[language]));
});

afterEach(() => {
  cleanup();
  TranslatorContext.setLocale('en');
});

describe('sign-in hints', () => {
  it.each(languages)('shows only a neutral sign-in hint on the home page in %s', language => {
    renderPage(<Home />, language);

    const authHint = translations[language].global.messages.info.authenticated;
    const signInLink = screen.getByRole('link', { name: authHint.link });
    const hintText = signInLink.closest('.alert')?.textContent?.replace(/\s+/g, ' ').trim();

    expect(signInLink.getAttribute('href')).toBe('/login');
    expect(hintText).toBe(`${authHint.prefix} ${authHint.link}${authHint.suffix}`.replace(/\s+/g, ' ').trim());
    expect(hintText).not.toMatch(
      /default accounts|login\s*=\s*["']admin|password\s*=\s*["']admin|login\s*=\s*["']user|password\s*=\s*["']user/i,
    );
  });

  it.each(languages)('shows only a neutral sign-in hint on registration in %s', language => {
    renderPage(<RegisterPage />, language);

    const authHint = translations[language].global.messages.info.authenticated;
    const signInLink = screen.getByRole('link', { name: authHint.link });
    const hintText = signInLink.closest('.alert')?.textContent?.replace(/\s+/g, ' ').trim();

    expect(signInLink.getAttribute('href')).toBe('/login');
    expect(hintText).toBe(`${authHint.prefix} ${authHint.link}${authHint.suffix}`.replace(/\s+/g, ' ').trim());
    expect(hintText).not.toMatch(
      /default accounts|login\s*=\s*["']admin|password\s*=\s*["']admin|login\s*=\s*["']user|password\s*=\s*["']user/i,
    );
  });
});
