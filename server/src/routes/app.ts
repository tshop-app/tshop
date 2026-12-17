import type { Catalog, Entry, Pointer } from "@tshop/shared";
import { isValidSha256 } from "@tshop/shared";
import { renderHeadToString } from "void/pages-head";
import { SITE_NAME, SITE_THEME_COLOR } from "../seo";
import type { StaticAssetsEnv, WaitUntilContext } from "../types";
import { handleStaticRequest, resolveArtContentType } from "./static";

const RESERVED_WEB_APP_SLUGS = new Set(["library", "settings"]);
const HEAD_OPEN_PATTERN = /<head\b[^>]*>/i;
const HEAD_CLOSE_PATTERN = /<\/head>/i;
const REMOVABLE_HEAD_TAG_PATTERN =
  /<title\b[^>]*>[\s\S]*?<\/title>\s*|<meta\b[^>]*\bname=(["'])description\1[^>]*\/?>\s*|<link\b[^>]*\brel=(["'])(?:icon|apple-touch-icon)\2[^>]*\/?>\s*/gi;

export type WebAppEntryLookup =
  | { kind: "slug"; slug: string }
  | { kind: "package"; packageName: string };

export function isReservedWebAppSlug(slug: string): boolean {
  return RESERVED_WEB_APP_SLUGS.has(slug);
}

// Read through the same edge cache as Flutter. Never preview unpublished edits.
export async function loadWebAppHead(
  lookup: WebAppEntryLookup,
  origin: string,
  env: StaticAssetsEnv,
  ctx: WaitUntilContext,
): Promise<string | null> {
  try {
    const pointer = await handleStaticRequest(
      new Request(`${origin}/pointer.json`),
      env,
      ctx,
    );
    if (!pointer.ok) {
      return null;
    }
    const { catalogSha256 } = await pointer.json<Pointer>();
    if (!isValidSha256(catalogSha256)) {
      return null;
    }
    const response = await handleStaticRequest(
      new Request(`${origin}/catalog/catalog-${catalogSha256}.json`),
      env,
      ctx,
    );
    if (!response.ok) {
      return null;
    }
    const catalog = await response.json<Catalog>();
    const entry = findCatalogEntry(catalog.entries, lookup);
    if (!entry) {
      return null;
    }
    const imageType = resolveArtContentType(entry.tile.iconUrl);
    if (!imageType) {
      return null;
    }

    const name = entry.name.en;
    const title = `Install ${name} via ${SITE_NAME}`;
    const description =
      entry.summary.en.trim() ||
      entry.description.en
        .find((paragraph) => paragraph.trim().length > 0)
        ?.trim() ||
      name;
    const image = `${origin}${entry.tile.iconUrl}`;
    const imageAlt = `${name} icon`;
    const canonicalPath = isReservedWebAppSlug(entry.slug)
      ? `/app/app/${entry.packageName}`
      : `/app/${entry.slug}`;
    const url = `${origin}${canonicalPath}`;

    return renderHeadToString({
      title,
      meta: [
        { name: "description", content: description },
        { name: "theme-color", content: SITE_THEME_COLOR },
        { property: "og:type", content: "website" },
        { property: "og:site_name", content: SITE_NAME },
        { property: "og:url", content: url },
        { property: "og:title", content: title },
        { property: "og:description", content: description },
        { property: "og:image", content: image },
        { property: "og:image:type", content: imageType },
        { property: "og:image:alt", content: imageAlt },
        { name: "twitter:card", content: "summary_large_image" },
        { name: "twitter:title", content: title },
        { name: "twitter:description", content: description },
        { name: "twitter:image", content: image },
        { name: "twitter:image:alt", content: imageAlt },
      ],
      link: [
        { rel: "canonical", href: url },
        { rel: "icon", href: image },
        { rel: "apple-touch-icon", href: image },
      ],
    });
  } catch {
    // A catalog outage must not prevent the Flutter shell from loading.
    return null;
  }
}

export function injectWebAppHead(html: string, head: string): string | null {
  const openMatch = HEAD_OPEN_PATTERN.exec(html);
  if (openMatch === null) {
    return null;
  }
  const headStart = openMatch.index + openMatch[0].length;
  const closeMatch = HEAD_CLOSE_PATTERN.exec(html.slice(headStart));
  if (closeMatch === null) {
    return null;
  }
  const headEnd = headStart + closeMatch.index;
  const existingHead = html
    .slice(headStart, headEnd)
    .replaceAll(REMOVABLE_HEAD_TAG_PATTERN, "");
  return `${html.slice(0, headStart)}${existingHead}${head}\n${html.slice(headEnd)}`;
}

export async function applyWebAppHead(
  shell: Response,
  head: string,
): Promise<Response> {
  const contentType = shell.headers.get("Content-Type") ?? "";
  if (!contentType.toLowerCase().includes("text/html")) {
    return shell;
  }
  const html = await shell.text();
  const rewritten = injectWebAppHead(html, head);
  if (rewritten === null) {
    return new Response(html, {
      status: shell.status,
      statusText: shell.statusText,
      headers: shell.headers,
    });
  }
  const headers = new Headers(shell.headers);
  headers.delete("ETag");
  headers.delete("Last-Modified");
  headers.delete("Content-Length");
  headers.delete("Content-Encoding");
  return new Response(rewritten, {
    status: shell.status,
    statusText: shell.statusText,
    headers,
  });
}

function findCatalogEntry(
  entries: ReadonlyArray<Entry>,
  lookup: WebAppEntryLookup,
): Entry | undefined {
  if (lookup.kind === "slug") {
    return entries.find((item) => item.slug === lookup.slug);
  }
  return entries.find((item) => item.packageName === lookup.packageName);
}
