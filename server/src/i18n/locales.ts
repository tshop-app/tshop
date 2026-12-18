export const SOURCE_LOCALE = "en-US" as const;

export const SUPPORTED_LOCALES = [SOURCE_LOCALE, "de-DE"] as const;

export type SupportedLocale = (typeof SUPPORTED_LOCALES)[number];

export const AVAILABLE_LANGUAGES: ReadonlyMap<SupportedLocale, string> =
  new Map([
    ["en-US", "English"],
    ["de-DE", "Deutsch"],
  ]);

export const LOCALE_COOKIE_NAME = "tshop_locale";
export const LOCALE_QUERY_PARAM = "lang";

const EXACT_LOCALE_LOOKUP = new Map<string, SupportedLocale>(
  SUPPORTED_LOCALES.map((locale) => [locale.toLowerCase(), locale]),
);

const LANGUAGE_FALLBACK_LOOKUP = new Map<string, SupportedLocale>();
for (const locale of SUPPORTED_LOCALES) {
  const language = locale.split("-")[0]?.toLowerCase();
  if (language && !LANGUAGE_FALLBACK_LOOKUP.has(language)) {
    LANGUAGE_FALLBACK_LOOKUP.set(language, locale);
  }
}

/**
 * Matches a BCP 47 or underscore-delimited locale tag (e.g. `de-DE`, `de_DE`,
 * `de-AT`, `de`) against the server's supported locales.
 */
export function matchSupportedLocale(
  candidate: string | null | undefined,
): SupportedLocale | null {
  if (!candidate) {
    return null;
  }

  const normalized = candidate.trim().replaceAll("_", "-").toLowerCase();
  if (!normalized || normalized === "*") {
    return null;
  }

  const exact = EXACT_LOCALE_LOOKUP.get(normalized);
  if (exact) {
    return exact;
  }

  const primaryLanguage = normalized.split("-")[0];
  if (!primaryLanguage) {
    return null;
  }

  return LANGUAGE_FALLBACK_LOOKUP.get(primaryLanguage) ?? null;
}

/**
 * Parses an HTTP `Accept-Language` header into an ordered list of language
 * tags sorted by quality weight (`q`), preserving original order on ties.
 */
export function parseAcceptLanguage(
  header: string | null | undefined,
): ReadonlyArray<string> {
  if (!header) {
    return [];
  }

  const weighted: Array<{ tag: string; q: number; index: number }> = [];
  const entries = header.split(",");

  for (let index = 0; index < entries.length; index++) {
    const rawEntry = entries[index]?.trim();
    if (!rawEntry) {
      continue;
    }

    const parts = rawEntry.split(";");
    const tag = parts[0]?.trim();
    if (!tag) {
      continue;
    }

    let q = 1;
    for (let i = 1; i < parts.length; i++) {
      const param = parts[i]?.trim().toLowerCase();
      if (param?.startsWith("q=")) {
        const parsed = Number.parseFloat(param.slice(2));
        if (Number.isFinite(parsed)) {
          q = parsed;
        }
      }
    }

    if (q > 0) {
      weighted.push({ tag, q, index });
    }
  }

  weighted.sort((a, b) => b.q - a.q || a.index - b.index);
  return weighted.map((entry) => entry.tag);
}

/** Extracts a single named cookie value from an HTTP `Cookie` header. */
export function readCookieValue(
  cookieHeader: string | null | undefined,
  name: string,
): string | null {
  if (!cookieHeader) {
    return null;
  }

  for (const part of cookieHeader.split(";")) {
    const separator = part.indexOf("=");
    if (separator === -1) {
      continue;
    }
    const key = part.slice(0, separator).trim();
    if (key === name) {
      const rawValue = part.slice(separator + 1).trim();
      try {
        return decodeURIComponent(rawValue);
      } catch {
        return rawValue;
      }
    }
  }

  return null;
}

function extractQueryLang(requestUrl: string): string | null {
  try {
    return new URL(requestUrl).searchParams.get(LOCALE_QUERY_PARAM);
  } catch {
    return null;
  }
}

/**
 * Resolves the active locale for an incoming request in priority order:
 * 1. `?lang=` query parameter
 * 2. `tshop_locale` cookie
 * 3. `Accept-Language` header
 * 4. `SOURCE_LOCALE` (`en-US`)
 */
export function resolveRequestLocale(request: Request): SupportedLocale {
  const fromQuery = matchSupportedLocale(extractQueryLang(request.url));
  if (fromQuery) {
    return fromQuery;
  }

  const cookieLocale = readCookieValue(
    request.headers.get("Cookie"),
    LOCALE_COOKIE_NAME,
  );
  const fromCookie = matchSupportedLocale(cookieLocale);
  if (fromCookie) {
    return fromCookie;
  }

  for (const tag of parseAcceptLanguage(
    request.headers.get("Accept-Language"),
  )) {
    const matched = matchSupportedLocale(tag);
    if (matched) {
      return matched;
    }
  }

  return SOURCE_LOCALE;
}
