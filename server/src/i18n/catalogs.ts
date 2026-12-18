import type { TranslationDictionary, TranslationPromise } from "fbtee";
import type { SupportedLocale } from "./locales";
import { matchSupportedLocale, SOURCE_LOCALE } from "./locales";

/**
 * Loads the compiled fbtee translation dictionary for a supported locale.
 * Source-locale strings live inline in components and require no catalog.
 */
export async function loadLocaleTranslations(
  locale: SupportedLocale,
): Promise<TranslationDictionary> {
  switch (locale) {
    case SOURCE_LOCALE:
      return {};
    case "de-DE": {
      const catalog = await import("../translations/de-DE.json");
      return catalog.default;
    }
    default:
      return assertNever(locale);
  }
}

/**
 * Loader adapter for fbtee's `createLocaleContext`, returning the flat
 * hash-to-translation table for the requested locale.
 */
export async function loadLocaleCatalog(locale: string): TranslationPromise {
  const matched = matchSupportedLocale(locale);
  if (!matched || matched === SOURCE_LOCALE) {
    return {};
  }

  const dictionary = await loadLocaleTranslations(matched);
  return dictionary[matched] ?? {};
}

function assertNever(value: never): never {
  throw new Error(`Unsupported locale: ${String(value)}`);
}
