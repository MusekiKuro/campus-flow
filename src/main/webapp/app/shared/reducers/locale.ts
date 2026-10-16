import { TranslatorContext } from 'react-jhipster';

import { createAsyncThunk, createSlice } from '@reduxjs/toolkit';
import dayjs from 'dayjs';
import { getAuthSessionIdentity, isAuthSessionIdentityCurrent } from './auth-session';

const initialState = {
  currentLocale: '',
  lastChange: TranslatorContext.context.lastChange,
  loadedKeys: [] as string[],
};

export type LocaleState = Readonly<typeof initialState>;

let localeRequestSequence = 0;

export const setLocale = createAsyncThunk('locale/setLocale', async (locale: string, thunkAPI: any) => {
  const requestSequence = ++localeRequestSequence;
  const sessionIdentity = getAuthSessionIdentity();
  const isCurrentRequest = () => requestSequence === localeRequestSequence && isAuthSessionIdentityCurrent(sessionIdentity);
  const { loadedKeys } = thunkAPI.getState().locale;
  if (!loadedKeys.includes(locale)) {
    const translations = await import(`../../../i18n/${locale}/${locale}.js`);
    if (!isCurrentRequest()) return locale;
    TranslatorContext.registerTranslations(locale, translations.default);
    thunkAPI.dispatch(loaded({ keys: [locale] }));
  }
  if (isCurrentRequest()) {
    thunkAPI.dispatch(updateLocale(locale));
    if (typeof document !== 'undefined') document.documentElement.lang = locale;
  }
  return locale;
});

export const LocaleSlice = createSlice({
  name: 'locale',
  initialState,
  reducers: {
    updateLocale(state, action) {
      const currentLocale = action.payload;
      if (state.currentLocale !== currentLocale) {
        dayjs.locale(currentLocale);
        TranslatorContext.setLocale(currentLocale);
      }
      state.currentLocale = currentLocale;
      if (typeof document !== 'undefined') document.documentElement.lang = currentLocale;
    },
    loaded(state, action) {
      const { keys } = action.payload;
      if (keys) {
        state.loadedKeys = state.loadedKeys.concat(keys);
      }
      state.lastChange = TranslatorContext.context.lastChange;
    },
  },
});

export const { updateLocale, loaded } = LocaleSlice.actions;

// Reducer
export default LocaleSlice.reducer;
