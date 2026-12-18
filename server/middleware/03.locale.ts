import { runWithFbtee } from "fbtee/server";
import { defineMiddleware } from "void";
import { loadLocaleTranslations } from "../src/i18n/catalogs";
import { resolveRequestLocale, SOURCE_LOCALE } from "../src/i18n/locales";
import type { SharedI18nState } from "../src/i18n/runtime";

declare module "void" {
  interface CloudContextVariables {
    shared: {
      i18n?: SharedI18nState;
    };
  }
}

const NON_PAGE_EXACT_PATHS = new Set([
  "/.well-known/assetlinks.json",
  "/app",
  "/demo",
  "/health",
  "/oembed.json",
  "/pointer.json",
  "/robots.txt",
  "/sitemap.xml",
  "/tshop.apk",
]);

const NON_PAGE_PREFIXES = [
  "/@",
  "/.well-known/",
  "/admin/",
  "/analytics/",
  "/api/",
  "/apk/",
  "/app/",
  "/art/",
  "/assets/",
  "/auth/",
  "/catalog/",
  "/demo/",
  "/stats/",
] as const;

const VARY_HEADERS = ["Accept-Language", "Cookie"] as const;

export function shouldApplyLocaleMiddleware(pathname: string): boolean {
  if (NON_PAGE_EXACT_PATHS.has(pathname)) {
    return false;
  }
  for (const prefix of NON_PAGE_PREFIXES) {
    if (pathname.startsWith(prefix)) {
      return false;
    }
  }
  const lastSegment = pathname.slice(pathname.lastIndexOf("/") + 1);
  if (lastSegment.includes(".")) {
    return false;
  }
  return true;
}

export default defineMiddleware(async (c, next) => {
  const pathname = new URL(c.req.raw.url).pathname;
  if (!shouldApplyLocaleMiddleware(pathname)) {
    await next();
    return;
  }

  const locale = resolveRequestLocale(c.req.raw);
  const translations = await loadLocaleTranslations(locale);

  const existingShared = c.get("shared");
  c.set("shared", {
    ...existingShared,
    i18n: {
      locale,
      translations,
    },
  });

  const existingHeadDefaults = c.get("headDefaults");
  c.set("headDefaults", {
    ...existingHeadDefaults,
    htmlAttrs: {
      ...existingHeadDefaults?.htmlAttrs,
      lang: locale,
    },
  });

  for (const headerName of VARY_HEADERS) {
    c.header("Vary", headerName, { append: true });
  }

  await runWithFbtee(
    {
      locale,
      sourceLocale: SOURCE_LOCALE,
      translations,
    },
    () => next(),
  );
});
