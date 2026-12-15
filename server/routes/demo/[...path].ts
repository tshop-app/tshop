import { isValidSlug } from "@tshop/shared";
import { defineHandler } from "void";
import { jsonResponse } from "../../src/http";
import type { DemoEntryLookup } from "../../src/routes/demo";
import {
  applyDemoHead,
  isReservedDemoSlug,
  loadDemoHead,
} from "../../src/routes/demo";
import { resolveSiteOrigin } from "../../src/seo";

const APP_DETAIL_PATH_PATTERN = /^app\/([\w.]+)$/;
const APP_SCREENSHOTS_PATH_PATTERN = /^app\/[\w.]+\/screenshots\/\d+$/;

// Only rewrite Flutter routes. Other requests go to the original static
// asset path, so a missing script or image never returns HTML.
export const GET = defineHandler(async (c) => {
  const url = URL.parse(c.req.url);
  if (!url) {
    return jsonResponse({ error: "invalid_url" }, 400);
  }
  const path = url.pathname.slice("/demo/".length);
  const lookup = resolveDemoEntryLookup(path);
  const isFlutterRoute =
    lookup !== null ||
    isReservedDemoSlug(path) ||
    APP_SCREENSHOTS_PATH_PATTERN.test(path);
  if (!isFlutterRoute) {
    return c.env.ASSETS.fetch(c.req.raw);
  }

  const shellUrl = new URL("/demo/", url.origin);
  if (lookup === null || c.req.method === "HEAD") {
    return c.env.ASSETS.fetch(new Request(shellUrl, c.req.raw));
  }

  const siteOrigin = resolveSiteOrigin({
    requestUrl: c.req.url,
    tshopEnv: c.env.TSHOP_ENV,
  });

  // The static shell's validators don't cover changes to catalog metadata.
  const [shell, head] = await Promise.all([
    c.env.ASSETS.fetch(new Request(shellUrl)),
    loadDemoHead(lookup, siteOrigin, c.env, c.executionCtx),
  ]);
  if (!head || shell.status !== 200) {
    return shell;
  }

  return applyDemoHead(shell, head);
});

function resolveDemoEntryLookup(path: string): DemoEntryLookup | null {
  if (isValidSlug(path) && !isReservedDemoSlug(path)) {
    return { kind: "slug", slug: path };
  }
  const appMatch = APP_DETAIL_PATH_PATTERN.exec(path);
  if (appMatch !== null) {
    return { kind: "package", packageName: appMatch[1] };
  }
  return null;
}
