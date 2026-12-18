import { runWithFbtee } from "fbtee/server";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vite-plus/test";
import { serializePageData } from "void/pages-server";
import localeMiddleware, {
  shouldApplyLocaleMiddleware,
} from "../middleware/03.locale";
import {
  loadLocaleCatalog,
  loadLocaleTranslations,
} from "../src/i18n/catalogs";
import {
  LOCALE_COOKIE_NAME,
  matchSupportedLocale,
  parseAcceptLanguage,
  readCookieValue,
  resolveRequestLocale,
  SOURCE_LOCALE,
} from "../src/i18n/locales";
import type { SharedI18nState } from "../src/i18n/runtime";
import { parseSerializedPageI18n } from "../src/i18n/runtime";
import { LandingPageView } from "../src/landing-ui/LandingPageView";

describe("locale matching and request negotiation", () => {
  it("matches exact, underscore, and regional fallback locale tags", () => {
    expect(matchSupportedLocale("en-US")).toBe("en-US");
    expect(matchSupportedLocale("de-DE")).toBe("de-DE");
    expect(matchSupportedLocale("de_DE")).toBe("de-DE");
    expect(matchSupportedLocale("de-AT")).toBe("de-DE");
    expect(matchSupportedLocale("de")).toBe("de-DE");
    expect(matchSupportedLocale("en-GB")).toBe("en-US");
    expect(matchSupportedLocale("fr-FR")).toBeNull();
    expect(matchSupportedLocale("*")).toBeNull();
    expect(matchSupportedLocale("")).toBeNull();
    expect(matchSupportedLocale(null)).toBeNull();
  });

  it("parses Accept-Language headers sorted by quality weight", () => {
    expect(
      parseAcceptLanguage("en-US;q=0.7, de-DE;q=0.9, fr-FR;q=0.8, ja;q=0"),
    ).toEqual(["de-DE", "fr-FR", "en-US"]);
    expect(parseAcceptLanguage("de, en-US;q=0.9")).toEqual(["de", "en-US"]);
    expect(parseAcceptLanguage(null)).toEqual([]);
  });

  it("reads cookies cleanly", () => {
    expect(
      readCookieValue(
        `foo=bar; ${LOCALE_COOKIE_NAME}=de-DE; other=1`,
        LOCALE_COOKIE_NAME,
      ),
    ).toBe("de-DE");
    expect(readCookieValue("foo=bar", LOCALE_COOKIE_NAME)).toBeNull();
  });

  it("resolves locale in priority order: ?lang > cookie > Accept-Language > default", () => {
    const fromQuery = new Request("https://tshop.dev/?lang=de", {
      headers: {
        "Accept-Language": "en-US",
        Cookie: `${LOCALE_COOKIE_NAME}=en-US`,
      },
    });
    expect(resolveRequestLocale(fromQuery)).toBe("de-DE");

    const fromCookie = new Request("https://tshop.dev/?lang=fr-FR", {
      headers: {
        "Accept-Language": "en-US",
        Cookie: `${LOCALE_COOKIE_NAME}=de-DE`,
      },
    });
    expect(resolveRequestLocale(fromCookie)).toBe("de-DE");

    const fromHeader = new Request("https://tshop.dev/", {
      headers: {
        "Accept-Language": "fr-FR, de-AT;q=0.9, en-US;q=0.8",
      },
    });
    expect(resolveRequestLocale(fromHeader)).toBe("de-DE");

    const fallback = new Request("https://tshop.dev/", {
      headers: {
        "Accept-Language": "ja-JP, fr-FR;q=0.8",
      },
    });
    expect(resolveRequestLocale(fallback)).toBe(SOURCE_LOCALE);
  });
});

describe("fbtee catalog loading and per-request SSR", () => {
  it("loads empty translations for en-US and compiled catalog for de-DE", async () => {
    expect(await loadLocaleTranslations("en-US")).toEqual({});

    const german = await loadLocaleTranslations("de-DE");
    expect(Object.values(german["de-DE"] ?? {})).toContain("App herunterladen");

    const flatGerman = await loadLocaleCatalog("de-DE");
    expect(Object.values(flatGerman)).toContain("App herunterladen");
    expect(await loadLocaleCatalog("en-US")).toEqual({});
    expect(await loadLocaleCatalog("fr-FR")).toEqual({});
  });

  it("renders localized hero CTA under runWithFbtee without leaking across requests", async () => {
    const german = await loadLocaleTranslations("de-DE");

    const [deHtml, enHtml] = await Promise.all([
      runWithFbtee(
        {
          locale: "de-DE",
          sourceLocale: SOURCE_LOCALE,
          translations: german,
        },
        async () => {
          await Promise.resolve();
          return renderToStaticMarkup(createElement(LandingPageView));
        },
      ),
      runWithFbtee(
        {
          locale: "en-US",
          sourceLocale: SOURCE_LOCALE,
          translations: {},
        },
        async () => {
          await Promise.resolve();
          return renderToStaticMarkup(createElement(LandingPageView));
        },
      ),
    ]);

    expect(deHtml).toContain("<span>App herunterladen</span>");
    expect(enHtml).toContain("<span>Download the App</span>");
  });

  it("deserializes Void devalue page data for synchronous browser hydration", async () => {
    const german = await loadLocaleTranslations("de-DE");
    const serialized = serializePageData({
      component: "index",
      props: {},
      shared: {
        i18n: {
          locale: "de-DE",
          translations: german,
        },
      },
    });

    const parsed = parseSerializedPageI18n(serialized);
    expect(parsed.locale).toBe("de-DE");
    expect(Object.values(parsed.translations["de-DE"] ?? {})).toContain(
      "App herunterladen",
    );
  });
});

describe("locale middleware filtering and request context wiring", () => {
  it("applies to public pages and skips API, binary, and asset routes", () => {
    expect(shouldApplyLocaleMiddleware("/")).toBe(true);
    expect(shouldApplyLocaleMiddleware("/faq")).toBe(true);
    expect(shouldApplyLocaleMiddleware("/stats")).toBe(true);
    expect(shouldApplyLocaleMiddleware("/suggest")).toBe(true);

    expect(shouldApplyLocaleMiddleware("/api/admin/apps")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/stats/summary.json")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/apk/app.apk")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/art/icon.png")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/app")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/app/index.html")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/health")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/robots.txt")).toBe(false);
    expect(shouldApplyLocaleMiddleware("/assets/main.js")).toBe(false);
  });

  it("populates shared i18n, headDefaults.htmlAttrs.lang, fbtee scope, and Vary", async () => {
    const store = new Map<string, unknown>();
    const responseHeaders = new Headers();
    let renderedHtml = "";

    const context = {
      req: {
        raw: new Request("https://tshop.dev/", {
          headers: { "Accept-Language": "de-DE,de;q=0.9" },
        }),
      },
      res: new Response("", { status: 200 }),
      get: (key: string) => store.get(key),
      set: (key: string, value: unknown) => {
        store.set(key, value);
      },
      header: (name: string, value: string, options?: { append?: boolean }) => {
        if (options?.append) {
          responseHeaders.append(name, value);
        } else {
          responseHeaders.set(name, value);
        }
      },
    };

    await localeMiddleware(
      context as unknown as Parameters<typeof localeMiddleware>[0],
      async () => {
        renderedHtml = renderToStaticMarkup(createElement(LandingPageView));
      },
    );

    expect(renderedHtml).toContain("<span>App herunterladen</span>");
    expect(responseHeaders.get("Vary")).toBe("Accept-Language, Cookie");

    const shared = store.get("shared") as {
      i18n?: SharedI18nState;
    };
    expect(shared?.i18n?.locale).toBe("de-DE");
    expect(shared?.i18n?.translations).toHaveProperty("de-DE");

    const headDefaults = store.get("headDefaults") as {
      htmlAttrs?: { lang?: string };
    };
    expect(headDefaults?.htmlAttrs?.lang).toBe("de-DE");
  });
});
