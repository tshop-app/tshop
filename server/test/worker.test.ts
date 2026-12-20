import { readdirSync, readFileSync } from "node:fs";
import { describe, expect, it, vi } from "vite-plus/test";
import securityHeaders from "../middleware/00.security-headers";
import { jsonResponse } from "../src/http";
import {
  CURRENT_CLIENT_APK_POINTER_KEY,
  writeCurrentClientApkPointer,
} from "../src/routes/apk";
import { createTestHarness } from "./mocks";
import worker from "./void-worker";

const BASE_URL = "https://dev.tshop.local";
const SAMPLE_APK_SHA =
  "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
const SAMPLE_CATALOG_SHA =
  "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";
const SAMPLE_ART_SHA =
  "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
const SAMPLE_APK_BYTES = new TextEncoder().encode(
  "PK\u0003\u0004fake-android-apk-payload-0123456789",
);

interface MockEdgeCacheHandle {
  putCount: number;
}

describe("worker routing and /health", () => {
  it.each([
    ["production", "dev.anais.tshop"],
    ["staging", "dev.anais.tshop.staging"],
  ])(
    "associates %s demo links only with its signed Android package",
    async (TSHOP_ENV, packageName) => {
      const { env, ctx } = createTestHarness({ TSHOP_ENV });
      const res = await worker.fetch(
        new Request(`${BASE_URL}/.well-known/assetlinks.json`),
        env,
        ctx.asExecutionContext(),
      );
      expect(res.status).toBe(200);
      expect(res.headers.get("Content-Type")).toContain("application/json");
      expect(await res.json()).toEqual([
        {
          relation: ["delegate_permission/common.handle_all_urls"],
          target: {
            namespace: "android_app",
            package_name: packageName,
            sha256_cert_fingerprints: [
              expect.stringMatching(/^(?:[A-F0-9]{2}:){31}[A-F0-9]{2}$/),
            ],
          },
        },
      ]);
    },
  );

  it("returns 200 JSON on GET /health with CORS and local provenance defaults", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/health`),
      env,
      ctx.asExecutionContext(),
    );

    expect(res.status).toBe(200);
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(res.headers.get("Content-Type")).toBe(
      "application/json; charset=utf-8",
    );
    expect(await res.json()).toEqual({
      ok: true,
      service: "tshop-dev-server",
      env: "dev",
      commit: "local",
      deployedAt: null,
    });
  });

  it("reports runtime provenance from TSHOP_ENV, TSHOP_COMMIT, and TSHOP_DEPLOYED_AT bindings", async () => {
    const prodSha = "a".repeat(40);
    const deployedAt = "2026-12-08T10:30:00Z";
    const prodHarness = createTestHarness({
      TSHOP_ENV: "production",
      TSHOP_COMMIT: prodSha,
      TSHOP_DEPLOYED_AT: deployedAt,
    });
    const prodRes = await worker.fetch(
      new Request(`${BASE_URL}/health`),
      prodHarness.env,
      prodHarness.ctx.asExecutionContext(),
    );
    expect(prodRes.status).toBe(200);
    expect(await prodRes.json()).toEqual({
      ok: true,
      service: "tshop-prod",
      env: "production",
      commit: prodSha,
      deployedAt,
    });

    const stagingHarness = createTestHarness({
      TSHOP_ENV: "staging",
      TSHOP_COMMIT: "b".repeat(40),
      TSHOP_DEPLOYED_AT: deployedAt,
    });
    const stagingRes = await worker.fetch(
      new Request(`${BASE_URL}/health`),
      stagingHarness.env,
      stagingHarness.ctx.asExecutionContext(),
    );
    expect(stagingRes.status).toBe(200);
    expect(await stagingRes.json()).toEqual({
      ok: true,
      service: "tshop-staging",
      env: "staging",
      commit: "b".repeat(40),
      deployedAt,
    });
  });

  it("uses the same browser defaults for pages and static demo assets", async () => {
    const context = {} as Parameters<typeof securityHeaders>[0];
    await securityHeaders(context, async () => {
      context.res = new Response("page", {
        headers: { "Content-Type": "text/html" },
      });
    });

    const headers = context.res.headers;
    expect(headers.get("X-Content-Type-Options")).toBe("nosniff");
    expect(headers.get("X-Frame-Options")).toBe("SAMEORIGIN");
    expect(headers.get("Content-Security-Policy")).toContain(
      "frame-ancestors 'self'",
    );
    expect(headers.get("Referrer-Policy")).toBe(
      "strict-origin-when-cross-origin",
    );
    expect(headers.get("Permissions-Policy")).toContain("camera=()");
    const rules = readFileSync(
      new URL("../public/_headers", import.meta.url),
      "utf8",
    );
    for (const [name, value] of headers) {
      if (name !== "content-type") {
        expect(rules.toLowerCase()).toContain(
          `${name}: ${value.toLowerCase()}`,
        );
      }
    }
    expect(rules).toContain(
      "/assets/*\n  Cache-Control: public, max-age=31536000, immutable",
    );
    expect(await context.res.text()).toBe("page");
  });

  it("excludes static assets and public files from run_worker_first in staging and prod wrangler configs", () => {
    const publicFiles = readdirSync(new URL("../public", import.meta.url))
      .filter((name) => name !== "_headers")
      .sort();

    for (const configFile of [
      "../wrangler.prod.jsonc",
      "../wrangler.staging.jsonc",
    ]) {
      const raw = readFileSync(new URL(configFile, import.meta.url), "utf8");
      const runWorkerFirst = parseRunWorkerFirst(raw);
      expect(runWorkerFirst).toContain("/*");
      expect(runWorkerFirst).toContain("!/assets/*");
      expect(runWorkerFirst).toContain("!/app");
      expect(runWorkerFirst).toContain("!/app/");
      expect(runWorkerFirst).toContain("!/app/assets/*");
      expect(runWorkerFirst).toContain("!/app/main.dart.js");
      expect(runWorkerFirst).not.toContain("!/app/*");
      for (const file of publicFiles) {
        expect(runWorkerFirst).toContain(`!/${file}`);
      }
    }
  });

  it("serves the Flutter shell for /app routes but not missing assets, and redirects /demo to /app", async () => {
    const { env, ctx } = createTestHarness();
    const bindings = {
      ...env,
      ASSETS: {
        async fetch(request: Request) {
          return new Response(request.url, {
            status: request.url === `${BASE_URL}/app/` ? 200 : 404,
          });
        },
      },
    };
    for (const path of [
      "dolphin",
      "some-app",
      "settings",
      "app/org.example/screenshots/0",
    ]) {
      const res = await worker.fetch(
        new Request(`${BASE_URL}/app/${path}`),
        bindings,
        ctx.asExecutionContext(),
      );
      expect(res.status).toBe(200);
      expect(await res.text()).toBe(`${BASE_URL}/app/`);
    }

    for (const path of ["missing.js", "assets/missing", "icons/missing.png"]) {
      const res = await worker.fetch(
        new Request(`${BASE_URL}/app/${path}`),
        bindings,
        ctx.asExecutionContext(),
      );
      expect(res.status).toBe(404);
      expect(await res.text()).toBe(`${BASE_URL}/app/${path}`);
    }

    const demoRootRedirect = await worker.fetch(
      new Request(`${BASE_URL}/demo`),
      bindings,
      ctx.asExecutionContext(),
    );
    expect(demoRootRedirect.status).toBe(301);
    expect(demoRootRedirect.headers.get("Location")).toBe("/app/");

    const demoLinkRedirect = await worker.fetch(
      new Request(`${BASE_URL}/demo/peanuts-native?from=share`),
      bindings,
      ctx.asExecutionContext(),
    );
    expect(demoLinkRedirect.status).toBe(301);
    expect(demoLinkRedirect.headers.get("Location")).toBe(
      "/app/peanuts-native?from=share",
    );
  });

  it("redirects /discord to the community Discord invite", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/discord`),
      env,
      ctx.asExecutionContext(),
    );
    expect(res.status).toBe(302);
    expect(res.headers.get("Location")).toBe("https://discord.gg/5zk4xuMVkw");
  });

  it("rewrites /app/<slug> and /app/app/<packageName> head metadata for link unfurls", async () => {
    const appIndexHtml = readFileSync(
      new URL("../../client/web/index.html", import.meta.url),
      "utf8",
    ).replace("$FLUTTER_BASE_HREF", "/app/");
    const stagingOrigin = "https://staging.tshop.dev";
    const iconPath = `/art/${SAMPLE_ART_SHA}.webp`;

    const seedAppHarness = (tshopEnv: "staging" | "production") => {
      const { env, ctx, assetsBucket } = createTestHarness({
        TSHOP_ENV: tshopEnv,
      });
      assetsBucket.seed(
        "public/pointer.json",
        JSON.stringify({
          schemaVersion: 1,
          minClientVersionCode: 1,
          generatedAt: "2026-12-15T00:00:00Z",
          keyId: "tshop-dev-01",
          catalogUrl: `/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`,
          catalogSha256: SAMPLE_CATALOG_SHA,
          catalogSize: 512,
          statsUrl: "/stats",
          signature: "c2ln",
        }),
      );
      assetsBucket.seed(
        `public/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`,
        JSON.stringify({
          schemaVersion: 1,
          generatedAt: "2026-12-15T00:00:00Z",
          apkBaseUrl: "/apk",
          client: null,
          capabilityTags: [],
          categories: [],
          entries: [
            {
              packageName: "dev.peanuts.native",
              slug: "peanuts-native",
              rank: 1,
              name: { en: "Peanuts Native" },
              publisher: "igawa6",
              category: "emulators",
              searchTags: [],
              summary: {
                en: "Runs your own Switch game dumps natively on a dual-screen handheld.",
              },
              description: { en: ["Detailed description paragraph."] },
              compatNotes: null,
              homepageUrl: "https://example.com/peanuts",
              rehostMode: "rehost",
              landing: null,
              allowedSigningCerts: [],
              capabilities: [],
              tile: {
                iconUrl: iconPath,
                backdropColors: ["#1E5B3A", "#FFD43B"],
                backdropAngle: 160,
                iconScale: 1,
              },
              featureUrl: null,
              screenshots: [],
              release: null,
              changelogs: [],
            },
            {
              packageName: "org.example.special",
              slug: "settings",
              rank: 2,
              name: { en: 'A & "B" $& <Game>' },
              publisher: "example",
              category: "homebrew",
              searchTags: [],
              summary: { en: "   " },
              description: { en: ["  ", "First real paragraph & $& details."] },
              compatNotes: null,
              homepageUrl: "https://example.com/special",
              rehostMode: "rehost",
              landing: null,
              allowedSigningCerts: [],
              capabilities: [],
              tile: {
                iconUrl: iconPath,
                backdropColors: ["#112233"],
                backdropAngle: 0,
                iconScale: 1,
              },
              featureUrl: null,
              screenshots: [],
              release: null,
              changelogs: [],
            },
          ],
        }),
      );
      const bindings = {
        ...env,
        ASSETS: {
          async fetch(request: Request) {
            const url = new URL(request.url);
            if (url.pathname === "/app/") {
              return new Response(
                request.method === "HEAD" ? null : appIndexHtml,
                {
                  status: 200,
                  headers: {
                    "Content-Type": "text/html; charset=utf-8",
                    ETag: '"shell-v1"',
                    "Last-Modified": "Tue, 15 Dec 2026 00:00:00 GMT",
                  },
                },
              );
            }
            return new Response("not found", { status: 404 });
          },
        },
      };
      return { bindings, ctx };
    };

    const staging = seedAppHarness("staging");
    const slugRes = await worker.fetch(
      new Request(`${stagingOrigin}/app/peanuts-native?ref=slack`),
      staging.bindings,
      staging.ctx.asExecutionContext(),
    );
    expect(slugRes.status).toBe(200);
    expect(slugRes.headers.get("ETag")).toBeNull();
    expect(slugRes.headers.get("Last-Modified")).toBeNull();
    const slugHtml = await slugRes.text();
    expect(slugHtml).toContain(
      "<title>Install Peanuts Native via tShop</title>",
    );
    expect(slugHtml).not.toContain("<title>tShop</title>");
    expect(slugHtml).not.toContain("This web target does not install apps.");
    expect(slugHtml).not.toContain('href="favicon.png"');
    expect(slugHtml).not.toContain('href="icons/Icon-192.png"');
    expect(slugHtml).toContain('<base href="/app/">');
    expect(slugHtml).toContain(
      '<script src="flutter_bootstrap.js" async></script>',
    );
    expect(slugHtml).toContain(
      '<meta property="og:title" content="Install Peanuts Native via tShop">',
    );
    expect(slugHtml).toContain(
      '<meta property="og:description" content="Runs your own Switch game dumps natively on a dual-screen handheld.">',
    );
    expect(slugHtml).toContain(
      `<meta property="og:image" content="${stagingOrigin}${iconPath}">`,
    );
    expect(slugHtml).toContain(
      '<meta property="og:image:type" content="image/webp">',
    );
    expect(slugHtml).toContain(
      `<meta property="og:url" content="${stagingOrigin}/app/peanuts-native">`,
    );
    expect(slugHtml).toContain(
      '<meta property="og:site_name" content="tShop">',
    );
    expect(slugHtml).toContain(
      '<meta name="twitter:card" content="summary_large_image">',
    );
    expect(slugHtml).toContain(
      `<meta name="twitter:image" content="${stagingOrigin}${iconPath}">`,
    );
    expect(slugHtml).toContain(
      `<link rel="canonical" href="${stagingOrigin}/app/peanuts-native">`,
    );
    expect(slugHtml).toContain(
      `<link rel="icon" href="${stagingOrigin}${iconPath}">`,
    );

    // /app/app/<packageName> resolves reserved-slug apps and escapes special characters safely.
    const pkgRes = await worker.fetch(
      new Request(`${stagingOrigin}/app/app/org.example.special`),
      staging.bindings,
      staging.ctx.asExecutionContext(),
    );
    expect(pkgRes.status).toBe(200);
    const pkgHtml = await pkgRes.text();
    expect(pkgHtml).toContain(
      "<title>Install A &amp; &quot;B&quot; $&amp; &lt;Game&gt; via tShop</title>",
    );
    expect(pkgHtml).toContain(
      '<meta property="og:description" content="First real paragraph &amp; $&amp; details.">',
    );
    expect(pkgHtml).toContain(
      `<meta property="og:url" content="${stagingOrigin}/app/app/org.example.special">`,
    );

    // Production canonicalizes og:url and og:image to https://tshop.dev.
    const prod = seedAppHarness("production");
    const prodRes = await worker.fetch(
      new Request("https://tshop.dev/app/app/dev.peanuts.native"),
      prod.bindings,
      prod.ctx.asExecutionContext(),
    );
    expect(prodRes.status).toBe(200);
    const prodHtml = await prodRes.text();
    expect(prodHtml).toContain(
      '<meta property="og:url" content="https://tshop.dev/app/peanuts-native">',
    );
    expect(prodHtml).toContain(
      `<meta property="og:image" content="https://tshop.dev${iconPath}">`,
    );

    // Reserved tabs, unknown slugs, and HEAD requests return the unmodified shell.
    for (const req of [
      new Request(`${stagingOrigin}/app/settings`),
      new Request(`${stagingOrigin}/app/unknown-game`),
      new Request(`${stagingOrigin}/app/peanuts-native`, { method: "HEAD" }),
    ]) {
      const res = await worker.fetch(
        req,
        staging.bindings,
        staging.ctx.asExecutionContext(),
      );
      expect(res.status).toBe(200);
      expect(res.headers.get("ETag")).toBe('"shell-v1"');
      if (req.method === "GET") {
        expect(await res.text()).toContain("<title>tShop</title>");
      }
    }
  });

  it("preserves explicit public caching on JSON responses", () => {
    const response = jsonResponse({}, 200, {
      "Cache-Control": "public, max-age=60",
    });
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=60");
  });

  it("handles OPTIONS CORS preflight", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk`, {
        method: "OPTIONS",
      }),
      env,
      ctx.asExecutionContext(),
    );

    expect(res.status).toBe(204);
    expect(res.headers.get("X-Content-Type-Options")).toBe("nosniff");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(res.headers.get("Access-Control-Allow-Methods")).toContain("GET");
    expect(res.headers.get("Access-Control-Allow-Methods")).toContain("HEAD");
  });

  it("returns 404 JSON for unknown routes", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/does-not-exist`),
      env,
      ctx.asExecutionContext(),
    );

    expect(res.status).toBe(404);
    expect(res.headers.get("Cache-Control")).toBe("no-store");
    expect(res.headers.get("X-Content-Type-Options")).toBe("nosniff");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(await res.json()).toEqual({ error: "not_found" });
  });
});

describe("static routes (/pointer.json, /catalog/*, /art/*)", () => {
  it("returns 404 when /pointer.json is unseeded", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/pointer.json`),
      env,
      ctx.asExecutionContext(),
    );

    expect(res.status).toBe(404);
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
  });

  it("serves /pointer.json with ETag, short cache, CORS, and 304 on matching If-None-Match", async () => {
    const { env, ctx, assetsBucket } = createTestHarness();
    const payload = JSON.stringify({
      schemaVersion: 1,
      minClientVersionCode: 100,
      generatedAt: "2026-04-01T00:00:00Z",
      keyId: "tshop-dev-01",
      catalogUrl: `/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`,
      catalogSha256: SAMPLE_CATALOG_SHA,
      catalogSize: 42,
      statsUrl: "https://stats.tshop.local/",
      signature: "c2ln",
    });
    const stored = assetsBucket.seed("public/pointer.json", payload, "ptr-v1");

    const first = await worker.fetch(
      new Request(`${BASE_URL}/pointer.json`),
      env,
      ctx.asExecutionContext(),
    );
    expect(first.status).toBe(200);
    expect(first.headers.get("Content-Type")).toBe(
      "application/json; charset=utf-8",
    );
    expect(first.headers.get("Cache-Control")).toBe("public, max-age=60");
    expect(first.headers.get("ETag")).toBe(stored.httpEtag);
    expect(first.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(first.headers.get("Access-Control-Expose-Headers")).toBe("ETag");
    expect(await first.text()).toBe(payload);

    const notModified = await worker.fetch(
      new Request(`${BASE_URL}/pointer.json`, {
        headers: { "If-None-Match": stored.httpEtag },
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(notModified.status).toBe(304);
    expect(notModified.headers.get("ETag")).toBe(stored.httpEtag);
    expect(notModified.headers.get("Cache-Control")).toBe("public, max-age=60");
    expect(notModified.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(notModified.headers.get("Access-Control-Expose-Headers")).toBe(
      "ETag",
    );
    expect(await notModified.text()).toBe("");

    const weakNotModified = await worker.fetch(
      new Request(`${BASE_URL}/pointer.json`, {
        headers: { "If-None-Match": `W/${stored.httpEtag}` },
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(weakNotModified.status).toBe(304);

    const headRes = await worker.fetch(
      new Request(`${BASE_URL}/pointer.json`, { method: "HEAD" }),
      env,
      ctx.asExecutionContext(),
    );
    expect(headRes.status).toBe(200);
    expect(headRes.headers.get("Content-Length")).toBe(String(payload.length));
    expect(await headRes.text()).toBe("");
  });

  it("serves immutable /catalog/catalog-<sha>.json and rejects invalid catalog names", async () => {
    const { env, ctx, assetsBucket } = createTestHarness();
    const catalogJson = JSON.stringify({ schemaVersion: 1, entries: [] });
    assetsBucket.seed(
      `public/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`,
      catalogJson,
    );

    const res = await worker.fetch(
      new Request(`${BASE_URL}/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`),
      env,
      ctx.asExecutionContext(),
    );
    expect(res.status).toBe(200);
    expect(res.headers.get("Content-Type")).toBe(
      "application/json; charset=utf-8",
    );
    expect(res.headers.get("Cache-Control")).toBe(
      "public, max-age=31536000, immutable",
    );
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(await res.text()).toBe(catalogJson);

    const badShort = await worker.fetch(
      new Request(`${BASE_URL}/catalog/catalog-abc.json`),
      env,
      ctx.asExecutionContext(),
    );
    expect(badShort.status).toBe(404);

    const badUpper = await worker.fetch(
      new Request(
        `${BASE_URL}/catalog/catalog-${SAMPLE_CATALOG_SHA.toUpperCase()}.json`,
      ),
      env,
      ctx.asExecutionContext(),
    );
    expect(badUpper.status).toBe(404);
  });

  it("serves immutable /art/<sha>.<ext> with exact Content-Type and rejects unsafe filenames", async () => {
    const { env, ctx, assetsBucket } = createTestHarness();
    const webpBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46]);
    const pngBytes = new Uint8Array([0x89, 0x50, 0x4e, 0x47]);
    const jpgBytes = new Uint8Array([0xff, 0xd8, 0xff, 0xe0]);

    assetsBucket.seed(`public/art/${SAMPLE_ART_SHA}.webp`, webpBytes);
    assetsBucket.seed(`public/art/${SAMPLE_ART_SHA}.png`, pngBytes);
    assetsBucket.seed(`public/art/${SAMPLE_ART_SHA}.jpg`, jpgBytes);

    const webpRes = await worker.fetch(
      new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp`),
      env,
      ctx.asExecutionContext(),
    );
    expect(webpRes.status).toBe(200);
    expect(webpRes.headers.get("Content-Type")).toBe("image/webp");
    expect(webpRes.headers.get("Cache-Control")).toBe(
      "public, max-age=31536000, immutable",
    );
    expect(webpRes.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(new Uint8Array(await webpRes.arrayBuffer())).toEqual(webpBytes);

    const pngRes = await worker.fetch(
      new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.png`),
      env,
      ctx.asExecutionContext(),
    );
    expect(pngRes.status).toBe(200);
    expect(pngRes.headers.get("Content-Type")).toBe("image/png");

    const jpgRes = await worker.fetch(
      new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.jpg`),
      env,
      ctx.asExecutionContext(),
    );
    expect(jpgRes.status).toBe(200);
    expect(jpgRes.headers.get("Content-Type")).toBe("image/jpeg");

    for (const badPath of [
      `/art/${SAMPLE_ART_SHA}.svg`,
      `/art/${SAMPLE_ART_SHA.toUpperCase()}.webp`,
      "/art/short.webp",
      `/art/../${SAMPLE_ART_SHA}.webp`,
      `/art/${SAMPLE_ART_SHA}.webp.exe`,
    ]) {
      const badRes = await worker.fetch(
        new Request(`${BASE_URL}${badPath}`),
        env,
        ctx.asExecutionContext(),
      );
      expect(badRes.status).toBe(404);
    }
  });

  it("edge-caches /art/*, /catalog/*, and /pointer.json in caches.default without hitting R2 on hits", async () => {
    const { env, ctx, assetsBucket } = createTestHarness();
    const webpBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46, 0x01, 0x02]);
    const storedArt = assetsBucket.seed(
      `public/art/${SAMPLE_ART_SHA}.webp`,
      webpBytes,
      "art-v1",
    );
    const catalogJson = JSON.stringify({ schemaVersion: 1, entries: [] });
    assetsBucket.seed(
      `public/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`,
      catalogJson,
      "cat-v1",
    );
    const pointerJson = JSON.stringify({ schemaVersion: 1 });
    assetsBucket.seed("public/pointer.json", pointerJson, "ptr-v1");

    const getSpy = vi.spyOn(assetsBucket, "get");
    const headSpy = vi.spyOn(assetsBucket, "head");

    await withMockEdgeCache(async (edgeCache) => {
      const firstArt = await worker.fetch(
        new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp`),
        env,
        ctx.asExecutionContext(),
      );
      await ctx.flush();

      expect(firstArt.status).toBe(200);
      expect(new Uint8Array(await firstArt.arrayBuffer())).toEqual(webpBytes);
      expect(getSpy).toHaveBeenCalledTimes(1);
      expect(headSpy).toHaveBeenCalledTimes(0);
      expect(edgeCache.putCount).toBe(1);

      const cachedArt = await worker.fetch(
        new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp?ignored=1`),
        env,
        ctx.asExecutionContext(),
      );
      expect(cachedArt.status).toBe(200);
      expect(cachedArt.headers.get("Content-Type")).toBe("image/webp");
      expect(cachedArt.headers.get("ETag")).toBe(storedArt.httpEtag);
      expect(cachedArt.headers.get("X-Content-Type-Options")).toBe("nosniff");
      expect(new Uint8Array(await cachedArt.arrayBuffer())).toEqual(webpBytes);
      expect(getSpy).toHaveBeenCalledTimes(1);
      expect(headSpy).toHaveBeenCalledTimes(0);

      const cached304 = await worker.fetch(
        new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp`, {
          headers: { "If-None-Match": storedArt.httpEtag },
        }),
        env,
        ctx.asExecutionContext(),
      );
      expect(cached304.status).toBe(304);
      expect(cached304.headers.get("ETag")).toBe(storedArt.httpEtag);
      expect(cached304.headers.get("Cache-Control")).toBe(
        "public, max-age=31536000, immutable",
      );
      expect(await cached304.text()).toBe("");
      expect(getSpy).toHaveBeenCalledTimes(1);
      expect(headSpy).toHaveBeenCalledTimes(0);

      const cachedHead = await worker.fetch(
        new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp`, {
          method: "HEAD",
        }),
        env,
        ctx.asExecutionContext(),
      );
      expect(cachedHead.status).toBe(200);
      expect(cachedHead.headers.get("Content-Length")).toBe(
        String(webpBytes.byteLength),
      );
      expect(await cachedHead.text()).toBe("");
      expect(getSpy).toHaveBeenCalledTimes(1);
      expect(headSpy).toHaveBeenCalledTimes(0);

      const missingRes = await worker.fetch(
        new Request(`${BASE_URL}/art/${"b".repeat(64)}.webp`),
        env,
        ctx.asExecutionContext(),
      );
      await ctx.flush();
      expect(missingRes.status).toBe(404);
      expect(edgeCache.putCount).toBe(1);

      const firstCatalog = await worker.fetch(
        new Request(`${BASE_URL}/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`),
        env,
        ctx.asExecutionContext(),
      );
      await ctx.flush();
      expect(await firstCatalog.text()).toBe(catalogJson);

      const secondCatalog = await worker.fetch(
        new Request(`${BASE_URL}/catalog/catalog-${SAMPLE_CATALOG_SHA}.json`),
        env,
        ctx.asExecutionContext(),
      );
      expect(await secondCatalog.text()).toBe(catalogJson);

      const firstPointer = await worker.fetch(
        new Request(`${BASE_URL}/pointer.json`),
        env,
        ctx.asExecutionContext(),
      );
      await ctx.flush();
      expect(await firstPointer.text()).toBe(pointerJson);

      const secondPointer = await worker.fetch(
        new Request(`${BASE_URL}/pointer.json`),
        env,
        ctx.asExecutionContext(),
      );
      expect(await secondPointer.text()).toBe(pointerJson);
      expect(getSpy).toHaveBeenCalledTimes(4);
      expect(edgeCache.putCount).toBe(3);
    });
  });

  it("falls back to R2 when caches.default rejects", async () => {
    const { env, ctx, assetsBucket } = createTestHarness();
    const webpBytes = new Uint8Array([0x52, 0x49, 0x46, 0x46]);
    assetsBucket.seed(`public/art/${SAMPLE_ART_SHA}.webp`, webpBytes);

    await withMockEdgeCache(
      async () => {
        const res = await worker.fetch(
          new Request(`${BASE_URL}/art/${SAMPLE_ART_SHA}.webp`),
          env,
          ctx.asExecutionContext(),
        );
        await ctx.flush();

        expect(res.status).toBe(200);
        expect(new Uint8Array(await res.arrayBuffer())).toEqual(webpBytes);
      },
      { failAll: true },
    );
  });
});

describe("APK download route (/apk/<sha256>.apk)", () => {
  it("streams full 200 APK and increments D1 completions for install, update, and unknown intents", async () => {
    const { env, ctx, apksBucket, analyticsDb } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES, "apk-etag-1");

    const installRes = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`),
      env,
      ctx.asExecutionContext(),
    );
    expect(installRes.status).toBe(200);
    expect(installRes.headers.get("Content-Type")).toBe(
      "application/vnd.android.package-archive",
    );
    expect(installRes.headers.get("Content-Disposition")).toBe(
      `attachment; filename="${SAMPLE_APK_SHA}.apk"`,
    );
    expect(installRes.headers.get("Cache-Control")).toBe(
      "public, max-age=31536000, immutable",
    );
    expect(installRes.headers.get("Accept-Ranges")).toBe("bytes");
    expect(installRes.headers.get("Content-Length")).toBe(
      String(SAMPLE_APK_BYTES.byteLength),
    );
    expect(installRes.headers.get("ETag")).toBe('"apk-etag-1"');
    expect(installRes.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(new Uint8Array(await installRes.arrayBuffer())).toEqual(
      SAMPLE_APK_BYTES,
    );
    await ctx.flush();

    const installAgain = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`),
      env,
      ctx.asExecutionContext(),
    );
    expect(installAgain.status).toBe(200);
    await installAgain.arrayBuffer();
    await ctx.flush();

    const updateRes = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=update`),
      env,
      ctx.asExecutionContext(),
    );
    expect(updateRes.status).toBe(200);
    await updateRes.arrayBuffer();
    await ctx.flush();

    const unknownMissingRes = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(unknownMissingRes.status).toBe(200);
    await unknownMissingRes.arrayBuffer();
    await ctx.flush();

    const unknownBogusRes = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=other`),
      env,
      ctx.asExecutionContext(),
    );
    expect(unknownBogusRes.status).toBe(200);
    await unknownBogusRes.arrayBuffer();
    await ctx.flush();

    const today = new Date().toISOString().slice(0, 10);
    expect(analyticsDb.queryCompletions()).toEqual([
      { sha256: SAMPLE_APK_SHA, utc_day: today, intent: "install", n: 2 },
      { sha256: SAMPLE_APK_SHA, utc_day: today, intent: "unknown", n: 2 },
      { sha256: SAMPLE_APK_SHA, utc_day: today, intent: "update", n: 1 },
    ]);
  });

  it("serves HEAD uncounted with Content-Length, ETag, and Accept-Ranges", async () => {
    const { env, ctx, apksBucket, analyticsDb } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES, "apk-etag-head");

    const res = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`, {
        method: "HEAD",
      }),
      env,
      ctx.asExecutionContext(),
    );
    await ctx.flush();

    expect(res.status).toBe(200);
    expect(res.headers.get("Content-Length")).toBe(
      String(SAMPLE_APK_BYTES.byteLength),
    );
    expect(res.headers.get("ETag")).toBe('"apk-etag-head"');
    expect(res.headers.get("Accept-Ranges")).toBe("bytes");
    expect(res.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(await res.text()).toBe("");
    expect(analyticsDb.queryCompletions()).toEqual([]);
  });

  it("serves single Range as 206 Partial Content uncounted", async () => {
    const { env, ctx, apksBucket, analyticsDb } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES, "apk-etag-r");

    const res = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`, {
        headers: { Range: "bytes=0-9" },
      }),
      env,
      ctx.asExecutionContext(),
    );
    const body = new Uint8Array(await res.arrayBuffer());
    await ctx.flush();

    expect(res.status).toBe(206);
    expect(res.headers.get("Content-Range")).toBe(
      `bytes 0-9/${SAMPLE_APK_BYTES.byteLength}`,
    );
    expect(res.headers.get("Accept-Ranges")).toBe("bytes");
    expect(res.headers.get("Content-Length")).toBe("10");
    expect(body).toEqual(SAMPLE_APK_BYTES.subarray(0, 10));
    expect(analyticsDb.queryCompletions()).toEqual([]);
  });

  it("rejects multi-range Range headers with 400 and does not count", async () => {
    const { env, ctx, apksBucket, analyticsDb } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES);

    const res = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`, {
        headers: { Range: "bytes=0-3, 5-8" },
      }),
      env,
      ctx.asExecutionContext(),
    );
    await ctx.flush();

    expect(res.status).toBe(400);
    expect(analyticsDb.queryCompletions()).toEqual([]);
  });

  it("returns 404 for missing APK objects and invalid sha256 paths", async () => {
    const { env, ctx, analyticsDb } = createTestHarness();

    const missing = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk?r=install`),
      env,
      ctx.asExecutionContext(),
    );
    expect(missing.status).toBe(404);

    const invalidUpper = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA.toUpperCase()}.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(invalidUpper.status).toBe(404);

    const invalidShort = await worker.fetch(
      new Request(`${BASE_URL}/apk/not-a-sha.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(invalidShort.status).toBe(404);

    await ctx.flush();
    expect(analyticsDb.queryCompletions()).toEqual([]);
  });

  it("returns 405 for unsupported HTTP methods on /apk/*", async () => {
    const { env, ctx } = createTestHarness();
    const res = await worker.fetch(
      new Request(`${BASE_URL}/apk/${SAMPLE_APK_SHA}.apk`, { method: "POST" }),
      env,
      ctx.asExecutionContext(),
    );
    expect(res.status).toBe(405);
    expect(res.headers.get("Allow")).toContain("GET");
  });
});

describe("public current client APK route (/tshop.apk)", () => {
  it("returns 404 when no current client release has been registered", async () => {
    const { env, ctx } = createTestHarness();

    const res = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(res.status).toBe(404);
    expect(await res.json()).toEqual({ error: "not_found" });
  });

  it("serves the current client APK on /tshop.apk with short cache and friendly filename and rejects /apk/tshop.apk", async () => {
    const { env, ctx, apksBucket, analyticsDb } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES);
    await writeCurrentClientApkPointer(env.APKS_BUCKET, {
      sha256: SAMPLE_APK_SHA,
      versionCode: 42,
      versionName: "0.1.0+42-staging",
    });

    const getRes = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk?r=install`),
      env,
      ctx.asExecutionContext(),
    );
    const body = new Uint8Array(await getRes.arrayBuffer());
    await ctx.flush();

    expect(getRes.status).toBe(200);
    expect(getRes.headers.get("Content-Type")).toBe(
      "application/vnd.android.package-archive",
    );
    expect(getRes.headers.get("Content-Disposition")).toBe(
      'attachment; filename="tshop-0.1.0+42-staging.apk"',
    );
    expect(getRes.headers.get("Cache-Control")).toBe("public, max-age=60");
    expect(getRes.headers.get("X-Tshop-Client-Sha256")).toBe(SAMPLE_APK_SHA);
    expect(getRes.headers.get("X-Tshop-Client-Version-Code")).toBe("42");
    expect(getRes.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(body).toEqual(SAMPLE_APK_BYTES);

    const completions = analyticsDb.queryCompletions();
    expect(completions).toHaveLength(1);
    expect(completions[0]?.sha256).toBe(SAMPLE_APK_SHA);
    expect(completions[0]?.intent).toBe("install");

    const headRes = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk`, { method: "HEAD" }),
      env,
      ctx.asExecutionContext(),
    );
    expect(headRes.status).toBe(200);
    expect(headRes.headers.get("Content-Length")).toBe(
      String(SAMPLE_APK_BYTES.byteLength),
    );
    expect(headRes.headers.get("X-Tshop-Client-Sha256")).toBe(SAMPLE_APK_SHA);

    const legacyAliasRes = await worker.fetch(
      new Request(`${BASE_URL}/apk/tshop.apk`, { method: "HEAD" }),
      env,
      ctx.asExecutionContext(),
    );
    expect(legacyAliasRes.status).toBe(404);
  });

  it("updates /tshop.apk automatically when admin registers or promotes a client release", async () => {
    const { env, ctx, apksBucket } = createTestHarness({
      CI_CLIENT_RELEASE_TOKEN: "ci-secret-token",
    });
    const authHeaders = {
      "Content-Type": "application/json",
      Authorization: "Bearer ci-secret-token",
    };
    const secondSha = "b".repeat(64);
    const secondBytes = new TextEncoder().encode("PK\u0003\u0004newer-client");
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES);
    apksBucket.seed(`${secondSha}.apk`, secondBytes);

    const createFirst = await worker.fetch(
      new Request(`${BASE_URL}/api/admin/client-releases`, {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({
          versionCode: 10,
          versionName: "0.1.0+10-staging",
          releasedAt: "2026-11-30T10:00:00Z",
          changelog: { en: ["Initial staging build"] },
          sha256: SAMPLE_APK_SHA,
          sizeBytes: SAMPLE_APK_BYTES.byteLength,
          minSdk: 26,
          upstreamUrl: `https://staging.tshop.dev/apk/${SAMPLE_APK_SHA}.apk`,
          minSupportedVersionCode: 1,
          setCurrent: true,
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(createFirst.status).toBe(201);
    expect(
      await apksBucket.head(CURRENT_CLIENT_APK_POINTER_KEY),
    ).not.toBeNull();

    const firstDownload = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(firstDownload.status).toBe(200);
    expect(firstDownload.headers.get("X-Tshop-Client-Version-Code")).toBe("10");

    // Register a second non-current release, then promote via set-current.
    const createSecond = await worker.fetch(
      new Request(`${BASE_URL}/api/admin/client-releases`, {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({
          versionCode: 11,
          versionName: "0.1.0+11-staging",
          releasedAt: "2026-11-30T11:00:00Z",
          changelog: { en: ["Second staging build"] },
          sha256: secondSha,
          sizeBytes: secondBytes.byteLength,
          minSdk: 26,
          upstreamUrl: `https://staging.tshop.dev/apk/${secondSha}.apk`,
          minSupportedVersionCode: 1,
          setCurrent: false,
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(createSecond.status).toBe(201);

    const promoteRes = await worker.fetch(
      new Request(`${BASE_URL}/api/admin/client-releases/11/set-current`, {
        method: "POST",
        headers: { Authorization: "Bearer ci-secret-token" },
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(promoteRes.status).toBe(200);

    const secondDownload = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(secondDownload.status).toBe(200);
    expect(secondDownload.headers.get("X-Tshop-Client-Version-Code")).toBe(
      "11",
    );
    expect(secondDownload.headers.get("X-Tshop-Client-Sha256")).toBe(secondSha);
    expect(new Uint8Array(await secondDownload.arrayBuffer())).toEqual(
      secondBytes,
    );
  });

  it("falls back to CATALOG_DB on combined worker if R2 pointer is absent", async () => {
    const { env, ctx, apksBucket } = createTestHarness();
    apksBucket.seed(`${SAMPLE_APK_SHA}.apk`, SAMPLE_APK_BYTES);
    await env.CATALOG_DB.prepare(
      `INSERT INTO client_releases (
        version_code, version_name, released_at, changelog_i18n,
        sha256, size_bytes, min_sdk, upstream_url, r2_key,
        is_current, min_supported_version_code
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)`,
    )
      .bind(
        7,
        "0.1.0+7-staging",
        "2026-11-30T09:00:00Z",
        '{"en":["Legacy row"]}',
        SAMPLE_APK_SHA,
        SAMPLE_APK_BYTES.byteLength,
        26,
        `https://staging.tshop.dev/apk/${SAMPLE_APK_SHA}.apk`,
        `${SAMPLE_APK_SHA}.apk`,
        1,
      )
      .run();

    const res = await worker.fetch(
      new Request(`${BASE_URL}/tshop.apk`),
      env,
      ctx.asExecutionContext(),
    );
    expect(res.status).toBe(200);
    expect(res.headers.get("X-Tshop-Client-Version-Code")).toBe("7");
    expect(new Uint8Array(await res.arrayBuffer())).toEqual(SAMPLE_APK_BYTES);
  });
});

describe("install failure analytics (/analytics/install-failure)", () => {
  it("records install failures with reason, Android OS version, and build info and increments daily counters", async () => {
    const { env, ctx, analyticsDb } = createTestHarness();
    const payload = {
      packageName: "org.ppsspp.ppsspp",
      sha256: SAMPLE_APK_SHA,
      intent: "install",
      reason: "other_source",
      androidRelease: "13",
      sdkInt: 33,
      buildInfo: "AYN Thor (Thor_V1.0.3)",
      tshopVersion: "0.5.7",
    };

    const first = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(first.status).toBe(202);
    expect(first.headers.get("Cache-Control")).toBe("no-store");
    expect(first.headers.get("Access-Control-Allow-Origin")).toBe("*");
    expect(await first.json()).toEqual({ ok: true });

    // Second identical report increments n -> 2 on the same UTC day.
    const second = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(second.status).toBe(202);

    // Different tShop version on the same package/reason/device creates a distinct row.
    const newerVersion = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          ...payload,
          tshopVersion: "  0.5.8\n ",
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(newerVersion.status).toBe(202);

    // Different reason or build info (and omitted tshopVersion for legacy clients) creates a separate aggregated row, sanitizing whitespace/control chars.
    const third = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageName: "org.ppsspp.ppsspp",
          intent: "update",
          reason: "storage",
          androidRelease: "14\n",
          sdkInt: 34,
          buildInfo: "  Retroid\tPocket 5\r\n(RP5_1.0)  ",
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(third.status).toBe(202);

    const today = new Date().toISOString().slice(0, 10);
    expect(analyticsDb.queryInstallFailures()).toEqual([
      {
        package_name: "org.ppsspp.ppsspp",
        sha256: SAMPLE_APK_SHA,
        utc_day: today,
        intent: "install",
        reason: "other_source",
        android_release: "13",
        sdk_int: 33,
        build_info: "AYN Thor (Thor_V1.0.3)",
        tshop_version: "0.5.7",
        n: 2,
      },
      {
        package_name: "org.ppsspp.ppsspp",
        sha256: SAMPLE_APK_SHA,
        utc_day: today,
        intent: "install",
        reason: "other_source",
        android_release: "13",
        sdk_int: 33,
        build_info: "AYN Thor (Thor_V1.0.3)",
        tshop_version: "0.5.8",
        n: 1,
      },
      {
        package_name: "org.ppsspp.ppsspp",
        sha256: "",
        utc_day: today,
        intent: "update",
        reason: "storage",
        android_release: "14",
        sdk_int: 34,
        build_info: "Retroid Pocket 5 (RP5_1.0)",
        tshop_version: "",
        n: 1,
      },
    ]);
  });

  it("handles OPTIONS CORS preflight and rejects non-POST methods or invalid payloads", async () => {
    const { env, ctx, analyticsDb } = createTestHarness();

    const preflight = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "OPTIONS",
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(preflight.status).toBe(204);
    expect(preflight.headers.get("Access-Control-Allow-Methods")).toContain(
      "POST",
    );
    expect(preflight.headers.get("Access-Control-Allow-Headers")).toContain(
      "Content-Type",
    );

    const getRes = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, { method: "GET" }),
      env,
      ctx.asExecutionContext(),
    );
    expect(getRes.status).toBe(405);

    const badReason = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageName: "org.ppsspp.ppsspp",
          reason: "not_a_real_reason",
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(badReason.status).toBe(400);

    const badPkg = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageName: "not a package",
          reason: "storage",
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(badPkg.status).toBe(400);

    const badSha = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageName: "org.ppsspp.ppsspp",
          sha256: "not-hex",
          reason: "storage",
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(badSha.status).toBe(400);

    const badTshopVersion = await worker.fetch(
      new Request(`${BASE_URL}/analytics/install-failure`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageName: "org.ppsspp.ppsspp",
          reason: "storage",
          tshopVersion: 507,
        }),
      }),
      env,
      ctx.asExecutionContext(),
    );
    expect(badTshopVersion.status).toBe(400);

    expect(analyticsDb.queryInstallFailures()).toEqual([]);
  });
});

async function withMockEdgeCache(
  run: (handle: MockEdgeCacheHandle) => Promise<void>,
  options: { failAll?: boolean } = {},
): Promise<void> {
  const entries = new Map<
    string,
    { status: number; headers: Array<[string, string]>; body: Uint8Array }
  >();
  const handle: MockEdgeCacheHandle = { putCount: 0 };

  const defaultCache = {
    async match(request: Request): Promise<Response | undefined> {
      if (options.failAll) {
        throw new Error("cache match unavailable");
      }
      const stored = entries.get(request.url);
      if (!stored) {
        return undefined;
      }
      const copy = new Uint8Array(stored.body.byteLength);
      copy.set(stored.body);
      return new Response(copy, {
        status: stored.status,
        headers: stored.headers,
      });
    },
    async put(request: Request, response: Response): Promise<void> {
      if (options.failAll) {
        throw new Error("cache put unavailable");
      }
      handle.putCount += 1;
      const body = new Uint8Array(await response.arrayBuffer());
      entries.set(request.url, {
        status: response.status,
        headers: [...response.headers.entries()],
        body,
      });
    },
  };

  const previousDescriptor = Object.getOwnPropertyDescriptor(
    globalThis,
    "caches",
  );
  Object.defineProperty(globalThis, "caches", {
    value: { default: defaultCache },
    configurable: true,
    writable: true,
  });

  try {
    await run(handle);
  } finally {
    if (previousDescriptor) {
      Object.defineProperty(globalThis, "caches", previousDescriptor);
    } else {
      Reflect.deleteProperty(globalThis, "caches");
    }
  }
}

function parseRunWorkerFirst(jsonc: string): Array<string> {
  const match = /"run_worker_first"\s*:\s*\[([\s\S]*?)\]/.exec(jsonc);
  if (match === null) {
    return [];
  }
  return [...match[1].matchAll(/"([^"]+)"/g)].map((entry) => entry[1]);
}
