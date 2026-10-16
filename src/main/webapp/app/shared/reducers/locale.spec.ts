import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Storage, TranslatorContext } from 'react-jhipster';
import { configureStore } from '@reduxjs/toolkit';
import dayjs from 'dayjs';
import axios from 'axios';
import 'app/config/dayjs';

import locale, { loaded, setLocale, updateLocale } from 'app/shared/reducers/locale';
import authentication, { clearAuthToken, initialState, login, logout } from 'app/shared/reducers/authentication';
import { campusApi } from 'app/modules/campusflow/shared/api-client';
import { AUTHENTICATION_TOKEN_KEY } from 'app/shared/jhipster/constants';

const ruImportGate = vi.hoisted(() => {
  let releaseImport!: () => void;
  let signalImportStarted!: () => void;
  const started = new Promise<void>(resolve => {
    signalImportStarted = resolve;
  });
  const gate = new Promise<void>(resolve => {
    releaseImport = resolve;
  });
  return {
    started,
    gate,
    markStarted: () => signalImportStarted(),
    release: () => releaseImport(),
  };
});

vi.mock('../../../i18n/ru/ru.js', async () => {
  ruImportGate.markStarted();
  await ruImportGate.gate;
  return { default: {} };
});

vi.mock('../../../i18n/en/en.js', () => ({ default: { key: 'value' } }));

const defaultLocale = 'en';
const dispatch = vi.fn();
const extra = {};

describe('Locale reducer tests', () => {
  it('should return the initial state', () => {
    const localeState = locale(undefined, { type: '' });
    expect(localeState).toMatchObject({
      currentLocale: '',
    });
  });

  it('should correctly set the first time locale', () => {
    const localeState = locale(undefined, updateLocale(defaultLocale));
    expect(localeState).toMatchObject({
      currentLocale: defaultLocale,
    });
    expect(TranslatorContext.context.locale).toEqual(defaultLocale);
  });

  it('should correctly detect update in current locale state', () => {
    TranslatorContext.setLocale(defaultLocale);
    expect(TranslatorContext.context.locale).toEqual(defaultLocale);
    const localeState = locale(
      {
        currentLocale: defaultLocale,
        lastChange: Date.now(),
        loadedKeys: [],
      },
      updateLocale('es'),
    );
    expect(localeState).toMatchObject({
      currentLocale: 'es',
    });
    expect(TranslatorContext.context.locale).toEqual('es');
  });

  describe('setLocale reducer', () => {
    beforeEach(() => {
      dispatch.mockClear();
    });

    describe('with default language loaded', () => {
      it('dispatches updateLocale action for default locale', async () => {
        TranslatorContext.setDefaultLocale(defaultLocale);
        const getState = vi.fn(() => ({ locale: { loadedKeys: [defaultLocale] } }));
        const result = await setLocale(defaultLocale)(dispatch, getState, extra);
        expect(dispatch).toHaveBeenCalledWith(
          expect.objectContaining({
            type: setLocale.pending.type,
            meta: expect.objectContaining({ requestStatus: 'pending' }),
          }),
        );
        expect(dispatch).not.toHaveBeenCalledWith(expect.objectContaining({ type: loaded.type }));
        expect(dispatch).toHaveBeenCalledWith(updateLocale(defaultLocale));
        expect(setLocale.fulfilled.match(result)).toBe(true);
      });
    });

    describe('with no language loaded', () => {
      it('dispatches loaded and updateLocale action for default locale', async () => {
        TranslatorContext.setDefaultLocale(defaultLocale);
        const getState = vi.fn(() => ({ locale: { loadedKeys: [] } }));
        const result = await setLocale(defaultLocale)(dispatch, getState, extra);
        expect(dispatch).toHaveBeenCalledWith(loaded({ keys: [defaultLocale] }));
        expect(dispatch).toHaveBeenCalledWith(updateLocale(defaultLocale));
        expect(setLocale.fulfilled.match(result)).toBe(true);
      });
    });
  });

  it('does not apply a delayed translation choice from account A after account B selects its preference', async () => {
    clearAuthToken();
    const accountA = {
      id: 11,
      firstName: 'Әлия',
      lastName: 'А',
      email: 'a@example.test',
      role: 'STUDENT',
      preferredLocale: 'kk',
      enabled: true,
      version: 1,
    } as const;
    const accountB = { ...accountA, id: 22, firstName: 'Бек', email: 'b@example.test', version: 2 };
    const state = configureStore({
      reducer: { authentication, locale },
      preloadedState: {
        authentication: { ...initialState, account: accountA, isAuthenticated: true, sessionHasBeenFetched: true },
        locale: { currentLocale: 'kk', loadedKeys: ['kk'], lastChange: 0 },
      },
    });
    TranslatorContext.registerTranslations('kk', {});
    TranslatorContext.setLocale('kk');
    dayjs.locale('kk');
    document.documentElement.lang = 'kk';
    Storage.session.set(AUTHENTICATION_TOKEN_KEY, 'jwt-A');

    const oldChoice = state.dispatch(setLocale('ru'));
    await ruImportGate.started;

    vi.spyOn(campusApi, 'logout').mockResolvedValue(undefined);
    expect(await state.dispatch(logout())).toBe(true);
    vi.spyOn(campusApi, 'login').mockResolvedValue({ token: 'jwt-B', expiresAt: '2026-10-10T08:00:00Z' });
    vi.spyOn(axios, 'get').mockResolvedValue({ data: accountB } as any);
    expect(await state.dispatch(login('b@example.test', 'password'))).toBe('authenticated');
    expect(state.getState().locale.currentLocale).toBe('kk');

    ruImportGate.release();
    await oldChoice;

    expect(state.getState().locale.currentLocale).toBe('kk');
    expect(TranslatorContext.context.locale).toBe('kk');
    expect(dayjs.locale()).toBe('kk');
    expect(document.documentElement.lang).toBe('kk');
  });

  describe('loaded reducer', () => {
    let localeInitialState;

    beforeEach(() => {
      localeInitialState = { currentLocale: defaultLocale, lastChange: 0, loadedKeys: [] };
    });

    it("and empty parameter, doesn't add anything", () => {
      const localeState = locale(localeInitialState, loaded({}));
      expect(localeState).toMatchObject({ currentLocale: defaultLocale, loadedKeys: [] });
    });

    it('and keys parameter, adds to loadedKeys', () => {
      const localeState = locale(localeInitialState, loaded({ keys: ['foo'] }));
      expect(localeState).toMatchObject({ currentLocale: defaultLocale, loadedKeys: ['foo'] });
    });
  });
});
