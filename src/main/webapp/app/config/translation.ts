import { Storage, TranslatorContext } from 'react-jhipster';

import { setLocale } from 'app/shared/reducers/locale';
import { resolveLocale, supportedLocales } from 'app/modules/campusflow/shared/locale';

TranslatorContext.setDefaultLocale('kk');
TranslatorContext.setRenderInnerTextForMissingKeys(false);

export const languages: any = {
  kk: { name: 'Қазақша' },
  en: { name: 'English' },
  ru: { name: 'Русский' },
  // jhipster-needle-i18n-language-key-pipe - JHipster will add/remove languages in this object
};

export const locales = Object.keys(languages).sort();

export const registerLocale = (store): Promise<unknown> => {
  const browserLanguages = typeof navigator === 'undefined' ? [] : [...navigator.languages, navigator.language];
  const manual = Storage.session.get('locale');
  const preferred = manual && supportedLocales.includes(manual) ? manual : resolveLocale(browserLanguages);
  return store.dispatch(setLocale(preferred));
};
