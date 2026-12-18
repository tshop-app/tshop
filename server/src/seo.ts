import { fbt } from "fbtee";
import type {
  Graph,
  Organization,
  SoftwareApplication,
  WebPage,
  WebSite,
} from "schema-dts";
import type { HeadConfig } from "void";

export const CANONICAL_ORIGIN = "https://tshop.dev";
export const SITE_NAME = "tShop";
export const SITE_THEME_COLOR = "#ff7a1a";
export const OG_IMAGE_PATH = "/og-image.png";
export const OG_IMAGE_WIDTH = 1200;
export const OG_IMAGE_HEIGHT = 630;
export const ICON_512_PATH = "/icon-512.png";
export const OEMBED_ENDPOINT_PATH = "/oembed.json";
export const GITHUB_REPO_URL = "https://github.com/tshop-app/tshop";
export const AGPL_LICENSE_URL = "https://www.gnu.org/licenses/agpl-3.0.en.html";

const ROBOTS_INDEX_CONTENT =
  "index, follow, max-image-preview:large, max-snippet:-1, max-video-preview:-1";
const ROBOTS_NOINDEX_CONTENT = "noindex, nofollow";
const OEMBED_CACHE_AGE_SECONDS = 3600;
const PRODUCTION_ENV_VALUE = "production";
const SITEMAP_XMLNS = "http://www.sitemaps.org/schemas/sitemap/0.9";

const DEFAULT_KEYWORDS = [
  "tShop",
  "Android handheld app store",
  "Android emulator store",
  "AYN Odin",
  "AYN Thor",
  "Retroid Pocket",
  "Anbernic Android",
  "Ayaneo Pocket",
  "controller-first app store",
  "open source APK store",
  "homebrew games",
  "Dolphin",
  "PPSSPP",
  "RetroArch",
  "DuckStation",
  "Winlator",
  "GameNative",
] as const;

export type PublicPagePath =
  | "/"
  | "/faq"
  | "/security-faq"
  | "/suggest"
  | "/stats"
  | "/licenses"
  | "/privacy"
  | "/impressum";

export interface PublicPageSeoDefinition {
  path: PublicPagePath;
  title: string;
  description: string;
  keywords: ReadonlyArray<string>;
}

export interface SeoRequestContext {
  requestUrl: string;
  tshopEnv?: string;
}

export interface OEmbedLinkResponse {
  version: "1.0";
  type: "link";
  title: string;
  author_name: string;
  author_url: string;
  provider_name: string;
  provider_url: string;
  cache_age: number;
  thumbnail_url: string;
  thumbnail_width: number;
  thumbnail_height: number;
}

export interface OEmbedResolution {
  status: 200 | 400 | 404 | 501;
  body: OEmbedLinkResponse | { error: string };
}

interface ThumbnailDimensions {
  width: number;
  height: number;
}

const PUBLIC_PAGE_KEYWORDS: Readonly<
  Record<PublicPagePath, ReadonlyArray<string>>
> = {
  "/": DEFAULT_KEYWORDS,
  "/faq": [
    "tShop FAQ",
    "Android handhelds",
    "APK installation",
    "Android emulators",
  ],
  "/security-faq": [
    "tShop security",
    "APK signature verification",
    "open source app store",
    "Privacy Mode",
  ],
  "/suggest": [
    "suggest Android app",
    "tShop catalog",
    "Android handheld apps",
    "FOSS emulators",
  ],
  "/stats": [
    "tShop stats",
    "open download stats",
    "Android handheld emulators",
  ],
  "/licenses": [
    "tShop licenses",
    "AGPL-3.0",
    "open source software",
    "third-party licenses",
  ],
  "/privacy": [
    "tShop privacy policy",
    "data protection",
    "Cloudflare Observability",
    "Privacy Mode",
  ],
  "/impressum": [
    "tShop Impressum",
    "legal notice",
    "provider identification",
    "Anais Betts",
  ],
};

const PUBLIC_PAGE_PATH_LIST: ReadonlyArray<PublicPagePath> = [
  "/",
  "/faq",
  "/security-faq",
  "/suggest",
  "/stats",
  "/licenses",
  "/privacy",
  "/impressum",
];

const PUBLIC_PAGE_PATHS = new Set<string>(PUBLIC_PAGE_PATH_LIST);

/**
 * Public page SEO definitions. Title and description are resolved at call time
 * so they pick up the active fbtee locale during page SSR.
 */
export function getPublicPages(): ReadonlyArray<PublicPageSeoDefinition> {
  return PUBLIC_PAGE_PATH_LIST.map((path) => getPublicPageDefinition(path));
}

/**
 * Builds complete SEO, Open Graph, Twitter Card, oEmbed discovery, canonical,
 * and Schema.org JSON-LD head metadata for a public tShop page.
 */
export function buildPageHead(
  path: PublicPagePath,
  context: SeoRequestContext,
): HeadConfig {
  const page = getPublicPageDefinition(path);
  const origin = resolveSiteOrigin(context);
  const canonicalUrl = buildAbsoluteUrl(origin, page.path);
  const ogImageUrl = buildAbsoluteUrl(origin, OG_IMAGE_PATH);
  const oembedUrl = buildOEmbedDiscoveryUrl(origin, canonicalUrl);
  const isProd = isProductionSite(context);
  const jsonLd =
    page.path === "/"
      ? buildLandingJsonLd(origin, page)
      : buildWebPageJsonLd(origin, page);

  return {
    title: page.title,
    meta: [
      { name: "description", content: page.description },
      { name: "keywords", content: page.keywords.join(", ") },
      { name: "application-name", content: SITE_NAME },
      { name: "author", content: SITE_NAME },
      { name: "theme-color", content: SITE_THEME_COLOR },
      { name: "color-scheme", content: "light dark" },
      {
        name: "robots",
        content: isProd ? ROBOTS_INDEX_CONTENT : ROBOTS_NOINDEX_CONTENT,
      },
      { property: "og:type", content: "website" },
      { property: "og:site_name", content: SITE_NAME },
      { property: "og:locale", content: "en_US" },
      { property: "og:url", content: canonicalUrl },
      { property: "og:title", content: page.title },
      { property: "og:description", content: page.description },
      { property: "og:image", content: ogImageUrl },
      { property: "og:image:type", content: "image/png" },
      { property: "og:image:width", content: String(OG_IMAGE_WIDTH) },
      { property: "og:image:height", content: String(OG_IMAGE_HEIGHT) },
      { property: "og:image:alt", content: ogImageAlt() },
      { name: "twitter:card", content: "summary_large_image" },
      { name: "twitter:title", content: page.title },
      { name: "twitter:description", content: page.description },
      { name: "twitter:image", content: ogImageUrl },
      { name: "twitter:image:alt", content: ogImageAlt() },
    ],
    link: [
      { rel: "canonical", href: canonicalUrl },
      {
        rel: "alternate",
        type: "application/json+oembed",
        href: oembedUrl,
        title: page.title,
      },
    ],
    script: [
      {
        type: "application/ld+json",
        innerHTML: serializeJsonLd(jsonLd),
      },
    ],
  };
}

/**
 * Resolves an oEmbed 1.0 JSON request (`GET /oembed.json?url=...&format=json`).
 */
export function resolveOEmbedRequest(
  requestUrl: string,
  tshopEnv?: string,
): OEmbedResolution {
  const parsedRequest = new URL(requestUrl);
  const format = parsedRequest.searchParams.get("format");
  if (format !== null && format !== "" && format !== "json") {
    return {
      status: 501,
      body: { error: "unsupported_format" },
    };
  }

  const rawTargetUrl = parsedRequest.searchParams.get("url");
  if (!rawTargetUrl) {
    return {
      status: 400,
      body: { error: "missing_url" },
    };
  }

  let targetUrl: URL;
  try {
    targetUrl = new URL(rawTargetUrl);
  } catch {
    return {
      status: 400,
      body: { error: "invalid_url" },
    };
  }

  const origin = resolveSiteOrigin({ requestUrl, tshopEnv });
  const allowedOrigins = new Set([
    CANONICAL_ORIGIN,
    parsedRequest.origin,
    origin,
  ]);
  if (!allowedOrigins.has(targetUrl.origin)) {
    return {
      status: 404,
      body: { error: "not_found" },
    };
  }

  const normalizedPath = normalizePublicPathname(targetUrl.pathname);
  if (!isPublicPagePath(normalizedPath)) {
    return {
      status: 404,
      body: { error: "not_found" },
    };
  }
  const page = getPublicPageDefinition(normalizedPath);

  const maxWidth = parsePositiveInt(parsedRequest.searchParams.get("maxwidth"));
  const maxHeight = parsePositiveInt(
    parsedRequest.searchParams.get("maxheight"),
  );
  const dimensions = clampThumbnailDimensions(
    OG_IMAGE_WIDTH,
    OG_IMAGE_HEIGHT,
    maxWidth,
    maxHeight,
  );

  return {
    status: 200,
    body: {
      version: "1.0",
      type: "link",
      title: page.title,
      author_name: SITE_NAME,
      author_url: buildAbsoluteUrl(origin, "/"),
      provider_name: SITE_NAME,
      provider_url: buildAbsoluteUrl(origin, "/"),
      cache_age: OEMBED_CACHE_AGE_SECONDS,
      thumbnail_url: buildAbsoluteUrl(origin, OG_IMAGE_PATH),
      thumbnail_width: dimensions.width,
      thumbnail_height: dimensions.height,
    },
  };
}

/**
 * Generates robots.txt tailored to production vs. staging/dev environments.
 */
export function buildRobotsTxt(context: SeoRequestContext): string {
  if (!isProductionSite(context)) {
    if (context.tshopEnv === "staging") {
      // Chat previews can fetch the shared page and its icon, not the rest of staging.
      return [
        "User-agent: Discordbot",
        "User-agent: Slackbot",
        "User-agent: Slack-ImgProxy",
        "User-agent: Twitterbot",
        "User-agent: facebookexternalhit",
        "User-agent: LinkedInBot",
        "User-agent: TelegramBot",
        "User-agent: WhatsApp",
        "Allow: /app/",
        "Allow: /art/",
        "Disallow: /",
        "",
        "User-agent: *",
        "Disallow: /",
        "",
      ].join("\n");
    }
    return "User-agent: *\nDisallow: /\n";
  }

  const origin = resolveSiteOrigin(context);
  return [
    "User-agent: *",
    "Allow: /",
    "Disallow: /api/",
    "Disallow: /auth/",
    "Disallow: /analytics/",
    "Disallow: /admin/",
    "",
    `Sitemap: ${buildAbsoluteUrl(origin, "/sitemap.xml")}`,
    "",
  ].join("\n");
}

/**
 * Generates a UTF-8 XML sitemap listing all canonical public tShop pages.
 */
export function buildSitemapXml(context: SeoRequestContext): string {
  const origin = resolveSiteOrigin(context);
  const urls = PUBLIC_PAGE_PATH_LIST.map(
    (pagePath) =>
      `  <url>\n    <loc>${escapeXml(buildAbsoluteUrl(origin, pagePath))}</loc>\n  </url>`,
  ).join("\n");

  return [
    '<?xml version="1.0" encoding="UTF-8"?>',
    `<urlset xmlns="${SITEMAP_XMLNS}">`,
    urls,
    "</urlset>",
    "",
  ].join("\n");
}

export function isProductionSite(context: SeoRequestContext): boolean {
  if (context.tshopEnv === PRODUCTION_ENV_VALUE) {
    return true;
  }
  try {
    return new URL(context.requestUrl).origin === CANONICAL_ORIGIN;
  } catch {
    return false;
  }
}

export function resolveSiteOrigin(context: SeoRequestContext): string {
  if (context.tshopEnv === PRODUCTION_ENV_VALUE) {
    return CANONICAL_ORIGIN;
  }
  try {
    return new URL(context.requestUrl).origin;
  } catch {
    return CANONICAL_ORIGIN;
  }
}

function buildLandingJsonLd(
  origin: string,
  page: PublicPageSeoDefinition,
): Graph {
  const siteUrl = buildAbsoluteUrl(origin, "/");
  const logoUrl = buildAbsoluteUrl(origin, ICON_512_PATH);
  const ogImageUrl = buildAbsoluteUrl(origin, OG_IMAGE_PATH);
  const downloadUrl = buildAbsoluteUrl(origin, "/tshop.apk");
  const websiteId = `${siteUrl}#website`;
  const organizationId = `${siteUrl}#organization`;

  const organization: Organization = {
    "@type": "Organization",
    "@id": organizationId,
    name: SITE_NAME,
    url: siteUrl,
    logo: {
      "@type": "ImageObject",
      url: logoUrl,
      width: "512",
      height: "512",
    },
    sameAs: [GITHUB_REPO_URL],
  };

  const website: WebSite = {
    "@type": "WebSite",
    "@id": websiteId,
    name: SITE_NAME,
    url: siteUrl,
    description: page.description,
    inLanguage: "en",
    publisher: { "@id": organizationId },
  };

  const softwareApp: SoftwareApplication = {
    "@type": "SoftwareApplication",
    "@id": `${siteUrl}#app`,
    name: SITE_NAME,
    description: page.description,
    url: siteUrl,
    downloadUrl,
    applicationCategory: "UtilitiesApplication",
    operatingSystem: "Android",
    isAccessibleForFree: true,
    license: AGPL_LICENSE_URL,
    image: ogImageUrl,
    screenshot: ogImageUrl,
    publisher: { "@id": organizationId },
    offers: {
      "@type": "Offer",
      price: "0",
      priceCurrency: "USD",
    },
  };

  return {
    "@context": "https://schema.org",
    "@graph": [organization, website, softwareApp],
  };
}

function buildWebPageJsonLd(
  origin: string,
  page: PublicPageSeoDefinition,
): Graph {
  const siteUrl = buildAbsoluteUrl(origin, "/");
  const pageUrl = buildAbsoluteUrl(origin, page.path);

  const webPage: WebPage = {
    "@type": "WebPage",
    "@id": `${pageUrl}#webpage`,
    url: pageUrl,
    name: page.title,
    description: page.description,
    inLanguage: "en",
    isPartOf: { "@id": `${siteUrl}#website` },
  };

  return {
    "@context": "https://schema.org",
    "@graph": [webPage],
  };
}

function ogImageAlt(): string {
  return String(
    fbt(
      "tShop storefront showing curated Android handheld emulators, launchers, and homebrew games",
      "Open Graph and Twitter image alt text for public tShop pages. Keep 'tShop' unchanged. Describes the orange storefront screenshot of emulator and companion app tiles.",
    ),
  );
}

function isPublicPagePath(path: string): path is PublicPagePath {
  return PUBLIC_PAGE_PATHS.has(path);
}

function getPublicPageDefinition(
  path: PublicPagePath,
): PublicPageSeoDefinition {
  const keywords = PUBLIC_PAGE_KEYWORDS[path];
  switch (path) {
    case "/":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop - The app store for Android handhelds",
            "Document title and Open Graph title for the landing page. Keep 'tShop' unchanged. Android handhelds are gaming devices that run Android.",
          ),
        ),
        description: String(
          fbt(
            "A 3DS-inspired storefront for Android handhelds. Emulators, launchers, homebrew games, and console utilities - verified releases, proper artwork, and controller-first browsing.",
            "Meta description for the landing page. '3DS-inspired' refers to the Nintendo 3DS eShop visual language. Keep tShop product categories recognizable.",
          ),
        ),
      };
    case "/faq":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop FAQ - Android handheld app store",
            "Document title for the general FAQ page. Keep 'tShop' unchanged. FAQ may stay abbreviated.",
          ),
        ),
        description: String(
          fbt(
            "Frequently asked questions about tShop, the curated open-source app store for Android gaming handhelds like AYN Odin, Retroid Pocket, and Anbernic.",
            "Meta description for the FAQ page. AYN Odin, Retroid Pocket, and Anbernic are device brand names and must not be translated. Keep 'tShop' unchanged.",
          ),
        ),
      };
    case "/security-faq":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop Security FAQ - APK verification and privacy",
            "Document title for the Security FAQ page. Keep 'tShop' and APK unchanged.",
          ),
        ),
        description: String(
          fbt(
            "How tShop verifies upstream APK signatures, tracks releases, signs its catalog, and protects your privacy with zero accounts and Privacy Mode.",
            "Meta description for the Security FAQ. Privacy Mode is an in-app setting name. Keep 'tShop' and APK unchanged.",
          ),
        ),
      };
    case "/suggest":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "Suggest an app - tShop",
            "Document title for the public Suggest an app page. Keep 'tShop' unchanged.",
          ),
        ),
        description: String(
          fbt(
            "Suggest a free and open-source Android emulator, launcher, homebrew game, or handheld utility for the tShop catalog.",
            "Meta description for the Suggest an app page. Keep 'tShop' unchanged.",
          ),
        ),
      };
    case "/stats":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop public stats - Download totals and install telemetry",
            "Document title for the public stats dashboard. Keep 'tShop' unchanged.",
          ),
        ),
        description: String(
          fbt(
            "Public, anonymized APK download totals and install failure telemetry across every published app in the tShop catalog.",
            "Meta description for the stats dashboard. Keep 'tShop' and APK unchanged.",
          ),
        ),
      };
    case "/licenses":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop open-source licenses",
            "Document title for the open-source licenses page. Keep 'tShop' unchanged.",
          ),
        ),
        description: String(
          fbt(
            "AGPL-3.0 and third-party open-source licenses for the tShop client and Cloudflare Worker server.",
            "Meta description for the licenses page. AGPL-3.0 is the SPDX license identifier. Cloudflare Worker is a product name. Keep 'tShop' unchanged.",
          ),
        ),
      };
    case "/privacy":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop Privacy Policy - Data collection and Cloudflare Observability",
            "Document title for the privacy policy. Cloudflare Observability is a product name. Keep 'tShop' unchanged.",
          ),
        ),
        description: String(
          fbt(
            "How tShop handles anonymized download and install-failure telemetry, opt-in crash reports, app suggestions, and sampled Cloudflare Workers Observability logs.",
            "Meta description for the privacy policy. Cloudflare Workers Observability is a product name. Keep 'tShop' unchanged.",
          ),
        ),
      };
    case "/impressum":
      return {
        path,
        keywords,
        title: String(
          fbt(
            "tShop Impressum - Legal notice",
            "Document title for the German legal notice page. Keep 'Impressum' untranslated and 'tShop' unchanged.",
          ),
        ),
        description: String(
          fbt(
            "Legal notice identifying the operator of tShop, the curated open-source app store for Android gaming handhelds.",
            "Meta description for the Impressum page. Keep 'tShop' unchanged.",
          ),
        ),
      };
    default:
      return assertNever(path);
  }
}

function assertNever(value: never): never {
  throw new Error(`Unknown public SEO page path: ${String(value)}`);
}

function buildAbsoluteUrl(origin: string, path: string): string {
  return new URL(path, origin).toString();
}

function buildOEmbedDiscoveryUrl(origin: string, canonicalUrl: string): string {
  const url = new URL(OEMBED_ENDPOINT_PATH, origin);
  url.searchParams.set("url", canonicalUrl);
  url.searchParams.set("format", "json");
  return url.toString();
}

function normalizePublicPathname(pathname: string): string {
  if (pathname === "/" || pathname === "") {
    return "/";
  }
  return pathname.endsWith("/") ? pathname.slice(0, -1) : pathname;
}

function parsePositiveInt(raw: string | null): number | null {
  if (raw === null || raw === "") {
    return null;
  }
  if (!/^\d+$/.test(raw)) {
    return null;
  }
  const value = Number.parseInt(raw, 10);
  return Number.isFinite(value) && value > 0 ? value : null;
}

function clampThumbnailDimensions(
  width: number,
  height: number,
  maxWidth: number | null,
  maxHeight: number | null,
): ThumbnailDimensions {
  let scale = 1;
  if (maxWidth !== null && width > maxWidth) {
    scale = Math.min(scale, maxWidth / width);
  }
  if (maxHeight !== null && height > maxHeight) {
    scale = Math.min(scale, maxHeight / height);
  }
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

function serializeJsonLd(data: Graph): string {
  return JSON.stringify(data)
    .replaceAll("<", String.raw`\u003c`)
    .replaceAll(">", String.raw`\u003e`)
    .replaceAll("&", String.raw`\u0026`)
    .replaceAll("\u2028", String.raw`\u2028`)
    .replaceAll("\u2029", String.raw`\u2029`);
}

function escapeXml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&apos;");
}
