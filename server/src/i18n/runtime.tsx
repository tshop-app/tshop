import type { TranslationDictionary } from "fbtee";
import {
  createLocaleContext,
  FbtTranslations,
  setupFbtee,
  useLocaleContext,
} from "fbtee";
import type { ReactNode } from "react";
import { startTransition, useEffect } from "react";
import { deserializePageData } from "void/pages-server";
import { loadLocaleCatalog } from "./catalogs";
import type { SupportedLocale } from "./locales";
import {
  AVAILABLE_LANGUAGES,
  matchSupportedLocale,
  SOURCE_LOCALE,
} from "./locales";

export interface SharedI18nState {
  locale: SupportedLocale;
  translations: TranslationDictionary;
}

const VOID_PAGE_DATA_ELEMENT_ID = "__VOID_PAGE_DATA__";

const DEFAULT_SHARED_I18N: SharedI18nState = {
  locale: SOURCE_LOCALE,
  translations: {},
};

let defaultFbteeInitialized = false;

/**
 * Initializes the default fbtee runtime hooks once for non-request contexts
 * (such as standalone React SSR unit tests). Per-request SSR uses
 * `runWithFbtee` from `fbtee/server`, which creates an isolated AsyncLocalStorage
 * scope independent of this baseline.
 */
export function ensureDefaultFbteeSetup(): void {
  if (defaultFbteeInitialized) {
    return;
  }
  setupFbtee({
    sourceLocale: SOURCE_LOCALE,
    translations: {},
  });
  defaultFbteeInitialized = true;
}

export function parseSerializedPageI18n(raw: string): SharedI18nState {
  try {
    const parsed: unknown = deserializePageData(raw);
    if (!isPlainObject(parsed) || !("shared" in parsed)) {
      return DEFAULT_SHARED_I18N;
    }
    const shared = parsed.shared;
    if (!isPlainObject(shared) || !("i18n" in shared)) {
      return DEFAULT_SHARED_I18N;
    }
    const i18n = shared.i18n;
    if (
      !isPlainObject(i18n) ||
      !("locale" in i18n) ||
      typeof i18n.locale !== "string"
    ) {
      return DEFAULT_SHARED_I18N;
    }
    const locale = matchSupportedLocale(i18n.locale) ?? SOURCE_LOCALE;
    const translations =
      "translations" in i18n && isTranslationDictionary(i18n.translations)
        ? i18n.translations
        : {};
    return { locale, translations };
  } catch {
    return DEFAULT_SHARED_I18N;
  }
}

function readInitialBrowserI18n(): SharedI18nState {
  if (typeof document === "undefined") {
    return DEFAULT_SHARED_I18N;
  }

  const scriptEl = document.getElementById(VOID_PAGE_DATA_ELEMENT_ID);
  const raw = scriptEl?.textContent;
  if (!raw) {
    return DEFAULT_SHARED_I18N;
  }

  return parseSerializedPageI18n(raw);
}

function isPlainObject(value: unknown): value is object {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isTranslationDictionary(
  value: unknown,
): value is TranslationDictionary {
  if (!isPlainObject(value)) {
    return false;
  }
  for (const entry of Object.values(value)) {
    if (!isPlainObject(entry)) {
      return false;
    }
  }
  return true;
}

const initialBrowserI18n =
  typeof window !== "undefined"
    ? readInitialBrowserI18n()
    : DEFAULT_SHARED_I18N;

const BrowserLocaleContext =
  typeof window !== "undefined"
    ? createLocaleContext({
        availableLanguages: AVAILABLE_LANGUAGES,
        clientLocales: [initialBrowserI18n.locale],
        fallbackLocale: SOURCE_LOCALE,
        loadLocale: loadLocaleCatalog,
        sourceLocale: SOURCE_LOCALE,
        translations: initialBrowserI18n.translations,
      })
    : null;

function ClientLocaleSynchronizer({
  initial,
  children,
}: {
  initial: SharedI18nState;
  children: ReactNode;
}) {
  const { locale, setLocale } = useLocaleContext();

  useEffect(() => {
    if (locale === initial.locale) {
      return;
    }
    if (Object.keys(initial.translations).length > 0) {
      FbtTranslations.mergeTranslations(initial.translations);
    }
    startTransition(() => {
      setLocale(initial.locale);
    });
  }, [initial.locale, initial.translations, locale, setLocale]);

  return <>{children}</>;
}

/**
 * Bridges SSR-negotiated locale state from Void's `shared.i18n` payload into
 * fbtee's browser `LocaleContext` synchronously before hydration so client
 * rendering matches SSR HTML without a flash or extra network request.
 */
export function ClientLocaleProvider({
  initial,
  children,
}: {
  initial?: SharedI18nState;
  children: ReactNode;
}) {
  if (!BrowserLocaleContext) {
    return <>{children}</>;
  }

  const state = initial ?? DEFAULT_SHARED_I18N;
  return (
    <BrowserLocaleContext>
      <ClientLocaleSynchronizer initial={state}>
        {children}
      </ClientLocaleSynchronizer>
    </BrowserLocaleContext>
  );
}
