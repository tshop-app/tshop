#!/usr/bin/env bun
/**
 * Check every rehosted listing in a tShop store against upstream GitHub and
 * GitLab releases.
 *
 * Landing-page entries (`rehostMode === "landing"`) and deprecated entries
 * (`capabilities` containing `"deprecated"`) are excluded.
 *
 * Uses the tShop Admin API (with the same `--url` / credentials resolution as
 * `./tshop`) to list rehosted apps and their approved releases, queries each
 * GitHub repository via `gh api` and each GitLab project via the GitLab v4
 * Releases API, and reports:
 *
 *   1. GitHub/GitLab-backed listings that appear out-of-date
 *   2. Listings that are not backed by GitHub/GitLab (for manual checks)
 *   3. Any lookup errors or repos without releases
 *
 * Usage:
 *   bun worker-skills/tshop-update-apps/scripts/check-updates.ts --url https://staging.tshop.dev
 *   bun worker-skills/tshop-update-apps/scripts/check-updates.ts --url https://staging.tshop.dev --json
 *   bun worker-skills/tshop-update-apps/scripts/check-updates.ts --url https://staging.tshop.dev --all
 */

import {
  AdminApiError,
  AdminClient,
  type AdminApp,
  type AdminReleaseVariant,
  type AdminReleaseWithVariants,
  type AppStatus,
  type JsonObject,
  type SourceType,
} from "../../../shared/src/index";
import {
  resolveConfigDir,
  resolveConnection,
  type GlobalCliOptions,
} from "../../../cli/src/config";

const DEFAULT_CONCURRENCY = 8;
const RELEASES_PER_PAGE = 15;
const TIMESTAMP_DRIFT_MS = 60 * 60 * 1000; // 1 hour
const GITLAB_USER_AGENT = "tshop-check-updates/0.1.0";

const GITHUB_RESERVED_OWNERS = new Set([
  "about",
  "account",
  "collections",
  "enterprise",
  "events",
  "explore",
  "features",
  "issues",
  "login",
  "marketplace",
  "new",
  "notifications",
  "orgs",
  "pricing",
  "pulls",
  "search",
  "security",
  "settings",
  "signup",
  "sponsors",
  "topics",
  "trending",
]);

const GITLAB_RESERVED_ROOTS = new Set([
  "-",
  "admin",
  "api",
  "dashboard",
  "explore",
  "groups",
  "help",
  "import",
  "oauth",
  "profile",
  "projects",
  "search",
  "snippets",
  "users",
]);

const GITLAB_LEGACY_NON_SUBGROUP_SEGMENTS = new Set([
  "blob",
  "commits",
  "issues",
  "merge_requests",
  "packages",
  "pipelines",
  "raw",
  "releases",
  "snippets",
  "tags",
  "tree",
  "uploads",
  "wikis",
]);

type StatusFilter = AppStatus | "all";
export type ReleaseProvider = "github" | "gitlab";

interface CliOptions {
  url?: string;
  token?: string;
  status: StatusFilter;
  json: boolean;
  showAll: boolean;
  concurrency: number;
  help: boolean;
}

interface GithubAsset {
  name: string;
  size: number;
  digest?: string | null;
  updated_at: string;
  browser_download_url: string;
}

interface GithubRelease {
  tag_name: string;
  name: string | null;
  draft: boolean;
  prerelease: boolean;
  published_at: string | null;
  created_at: string;
  html_url: string;
  assets: Array<GithubAsset>;
}

export interface GitlabAssetLink {
  name: string;
  url: string;
  direct_asset_url?: string | null;
  link_type?: string | null;
}

export interface GitlabRelease {
  tag_name: string;
  name?: string | null;
  created_at: string;
  released_at?: string | null;
  upcoming_release?: boolean;
  assets?: {
    links?: Array<GitlabAssetLink>;
  };
  _links?: {
    self?: string;
  };
}

export interface UpstreamAsset {
  name: string;
  size: number | null;
  digest: string | null;
  updatedAt: string | null;
  downloadUrl: string;
}

export interface UpstreamRelease {
  tagName: string;
  name: string | null;
  draft: boolean;
  prerelease: boolean;
  publishedAt: string | null;
  createdAt: string;
  htmlUrl: string;
  assets: Array<UpstreamAsset>;
}

export type RepoFetchResult =
  | {
      ok: true;
      provider: ReleaseProvider;
      host: string;
      repo: string;
      releases: Array<UpstreamRelease>;
    }
  | {
      ok: false;
      provider: ReleaseProvider;
      host: string;
      repo: string;
      error: string;
    };

export interface ResolvedReleaseSource {
  provider: ReleaseProvider;
  host: string;
  repo: string;
  origin: "sourceConfig" | "variantUpstreamUrl" | "homepageUrl";
  includePrereleases: boolean;
  assetRegex: string | null;
}

export interface InstalledReleaseAsset {
  provider: ReleaseProvider;
  host: string;
  repo: string | null;
  tag: string;
  assetName: string;
  sha256: string;
  sizeBytes: number;
  upstreamUrl: string;
}

export interface StoreReleaseSummary {
  id: number;
  versionName: string;
  versionCode: number | null;
  releasedAt: string;
  createdAt: string;
  installedTag: string | null;
  installedAssets: Array<InstalledReleaseAsset>;
}

export interface UpstreamReleaseSummary {
  tagName: string;
  name: string | null;
  publishedAt: string | null;
  prerelease: boolean;
  htmlUrl: string;
  matchingAssets: Array<string>;
  allAssets: Array<string>;
}

type OutOfDateReason =
  | "no_approved_release"
  | "newer_tag"
  | "newer_release"
  | "rolling_asset_updated";

type UpToDateReason =
  | "tag_match"
  | "version_match"
  | "store_ahead_of_stable"
  | "timestamp_current";

export interface BaseAppReport {
  packageName: string;
  slug: string;
  name: string;
  status: AppStatus;
  sourceType: SourceType;
  homepageUrl: string;
  currentRelease: StoreReleaseSummary | null;
}

export interface OutOfDateReport extends BaseAppReport {
  provider: ReleaseProvider;
  host: string;
  repo: string;
  repoOrigin: ResolvedReleaseSource["origin"];
  reason: OutOfDateReason;
  latestRelease: UpstreamReleaseSummary;
  notes: Array<string>;
}

export interface UpToDateReport extends BaseAppReport {
  provider: ReleaseProvider;
  host: string;
  repo: string;
  repoOrigin: ResolvedReleaseSource["origin"];
  reason: UpToDateReason;
  latestRelease: UpstreamReleaseSummary;
  notes: Array<string>;
}

export interface OtherSourceReport extends BaseAppReport {
  sourceConfig: JsonObject;
  reason: string;
}

export interface CheckErrorReport extends BaseAppReport {
  provider: ReleaseProvider;
  host: string;
  repo: string;
  repoOrigin: ResolvedReleaseSource["origin"];
  error: string;
}

interface CheckReport {
  storeUrl: string;
  statusFilter: StatusFilter;
  checkedAt: string;
  totals: {
    apps: number;
    githubBacked: number;
    gitlabBacked: number;
    outOfDate: number;
    upToDate: number;
    other: number;
    errors: number;
  };
  outOfDate: Array<OutOfDateReport>;
  other: Array<OtherSourceReport>;
  errors: Array<CheckErrorReport>;
  upToDate: Array<UpToDateReport>;
}

function assertNever(value: never): never {
  throw new Error(`Unhandled variant: ${String(value)}`);
}

function printHelp(): void {
  console.log(`Check tShop store listings against upstream GitHub and GitLab releases.

Usage:
  bun worker-skills/tshop-update-apps/scripts/check-updates.ts [options]

Options:
  --url <URL>          tShop admin origin (same as ./tshop --url)
  --token <TOKEN>      Admin bearer token (same as ./tshop --token)
  --status <STATUS>    Filter apps: published (default), draft, delisted, all
  --concurrency <N>    Max parallel requests (default: ${DEFAULT_CONCURRENCY})
  --all                Include up-to-date listings in text output
  --json               Emit machine-readable JSON
  -h, --help           Show this help text

Environment:
  GITLAB_TOKEN / GL_TOKEN   Optional GitLab personal access token (public repos need none)`);
}

function parseCliArgs(argv: ReadonlyArray<string>): CliOptions {
  const opts: CliOptions = {
    status: "published",
    json: false,
    showAll: false,
    concurrency: DEFAULT_CONCURRENCY,
    help: false,
  };

  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "-h" || arg === "--help") {
      opts.help = true;
      continue;
    }
    if (arg === "--json") {
      opts.json = true;
      continue;
    }
    if (arg === "--all") {
      opts.showAll = true;
      continue;
    }
    if (arg === "--url" || arg.startsWith("--url=")) {
      opts.url = readFlagValue(argv, i, arg);
      if (!arg.includes("=")) i++;
      continue;
    }
    if (arg === "--token" || arg.startsWith("--token=")) {
      opts.token = readFlagValue(argv, i, arg);
      if (!arg.includes("=")) i++;
      continue;
    }
    if (arg === "--status" || arg.startsWith("--status=")) {
      const value = readFlagValue(argv, i, arg);
      if (!arg.includes("=")) i++;
      if (
        value !== "published" &&
        value !== "draft" &&
        value !== "delisted" &&
        value !== "all"
      ) {
        throw new Error(
          `Invalid --status "${value}". Expected one of: published, draft, delisted, all.`,
        );
      }
      opts.status = value;
      continue;
    }
    if (arg === "--concurrency" || arg.startsWith("--concurrency=")) {
      const raw = readFlagValue(argv, i, arg);
      if (!arg.includes("=")) i++;
      const parsed = Number.parseInt(raw, 10);
      if (!Number.isFinite(parsed) || parsed < 1 || parsed > 32) {
        throw new Error(
          `Invalid --concurrency "${raw}". Expected an integer between 1 and 32.`,
        );
      }
      opts.concurrency = parsed;
      continue;
    }
    throw new Error(`Unknown argument "${arg}". Run with --help for usage.`);
  }

  return opts;
}

function readFlagValue(
  argv: ReadonlyArray<string>,
  index: number,
  arg: string,
): string {
  const eqIndex = arg.indexOf("=");
  if (eqIndex !== -1) {
    return arg.slice(eqIndex + 1);
  }
  const next = argv[index + 1];
  if (next === undefined || next.startsWith("-")) {
    throw new Error(`Missing value for ${arg}.`);
  }
  return next;
}

async function mapConcurrent<T, R>(
  items: ReadonlyArray<T>,
  concurrency: number,
  worker: (item: T, index: number) => Promise<R>,
): Promise<Array<R>> {
  const results: Array<R> = Array.from({ length: items.length });
  let cursor = 0;

  async function runWorker(): Promise<void> {
    while (true) {
      const index = cursor++;
      if (index >= items.length) {
        return;
      }
      results[index] = await worker(items[index] as T, index);
    }
  }

  const workerCount = Math.min(concurrency, items.length);
  await Promise.all(Array.from({ length: workerCount }, () => runWorker()));
  return results;
}

function safeDecodeURIComponent(value: string): string {
  try {
    return decodeURIComponent(value);
  } catch {
    return value;
  }
}

function basenameFromUrl(rawUrl: string): string {
  try {
    const parsed = new URL(rawUrl);
    const segments = parsed.pathname.split("/").filter(Boolean);
    const last = segments[segments.length - 1] ?? "";
    return safeDecodeURIComponent(last);
  } catch {
    const parts = rawUrl.split("/").filter(Boolean);
    return parts[parts.length - 1] ?? rawUrl;
  }
}

export function parseGithubRepoFromUrl(
  rawUrl: string | null | undefined,
): string | null {
  if (!rawUrl) {
    return null;
  }
  let parsed: URL;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  if (host !== "github.com" && host !== "www.github.com") {
    return null;
  }
  const segments = parsed.pathname.split("/").filter(Boolean);
  if (segments.length < 2) {
    return null;
  }
  const owner = segments[0] ?? "";
  const repo = (segments[1] ?? "").replace(/\.git$/i, "");
  if (!owner || !repo || GITHUB_RESERVED_OWNERS.has(owner.toLowerCase())) {
    return null;
  }
  return `${owner}/${repo}`;
}

export function parseGithubRepoValue(raw: unknown): string | null {
  if (typeof raw !== "string") {
    return null;
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return null;
  }
  if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
    return parseGithubRepoFromUrl(trimmed);
  }
  const parts = trimmed.replace(/^\/+|\/+$/g, "").split("/");
  if (parts.length !== 2 || !parts[0] || !parts[1]) {
    return null;
  }
  return `${parts[0]}/${parts[1].replace(/\.git$/i, "")}`;
}

function normalizeGitlabHost(rawHost: unknown): string | null {
  if (typeof rawHost !== "string") {
    return null;
  }
  const trimmed = rawHost.trim();
  if (!trimmed) {
    return null;
  }
  if (trimmed.includes("://")) {
    try {
      const parsed = new URL(trimmed);
      if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
        return null;
      }
      const host = parsed.hostname.toLowerCase();
      return host === "www.gitlab.com" ? "gitlab.com" : host;
    } catch {
      return null;
    }
  }
  const cleaned = trimmed.replace(/^\/+|\/+$/g, "").toLowerCase();
  if (!cleaned || cleaned.includes("/") || /\s/.test(cleaned)) {
    return null;
  }
  return cleaned === "www.gitlab.com" ? "gitlab.com" : cleaned;
}

function normalizeGitlabProjectSegments(
  segments: ReadonlyArray<string>,
): string | null {
  if (segments.length < 2) {
    return null;
  }
  const first = segments[0] ?? "";
  if (!first || GITLAB_RESERVED_ROOTS.has(first.toLowerCase())) {
    return null;
  }
  const normalized = segments.map((seg, idx) =>
    idx === segments.length - 1 ? seg.replace(/\.git$/i, "") : seg,
  );
  if (normalized.some((seg) => !seg)) {
    return null;
  }
  return normalized.join("/");
}

export function parseGitlabRepoFromUrl(
  rawUrl: string | null | undefined,
  options?: { allowCustomHost?: boolean },
): { host: string; repo: string } | null {
  if (!rawUrl) {
    return null;
  }
  let parsed: URL;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return null;
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
    return null;
  }
  const rawHost = parsed.hostname.toLowerCase();
  const host = rawHost === "www.gitlab.com" ? "gitlab.com" : rawHost;
  if (!options?.allowCustomHost && host !== "gitlab.com") {
    return null;
  }

  const segments = parsed.pathname.split("/").filter(Boolean);
  const dashIdx = segments.indexOf("-");
  let projectSegments: Array<string>;
  if (dashIdx !== -1) {
    projectSegments = segments.slice(0, dashIdx);
  } else {
    let cutoff = segments.length;
    for (let i = 2; i < segments.length; i++) {
      if (GITLAB_LEGACY_NON_SUBGROUP_SEGMENTS.has(segments[i]!.toLowerCase())) {
        cutoff = i;
        break;
      }
    }
    projectSegments = segments.slice(0, cutoff);
  }

  const repo = normalizeGitlabProjectSegments(projectSegments);
  return repo ? { host, repo } : null;
}

export function parseGitlabRepoValue(
  raw: unknown,
  rawHost?: unknown,
): { host: string; repo: string } | null {
  if (typeof raw !== "string") {
    return null;
  }
  const trimmed = raw.trim();
  if (!trimmed) {
    return null;
  }
  if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
    return parseGitlabRepoFromUrl(trimmed, { allowCustomHost: true });
  }
  const withoutDash = trimmed.split("/-/")[0] ?? trimmed;
  const parts = withoutDash.replace(/^\/+|\/+$/g, "").split("/").filter(Boolean);
  const repo = normalizeGitlabProjectSegments(parts);
  if (!repo) {
    return null;
  }
  const host = normalizeGitlabHost(rawHost) ?? "gitlab.com";
  return { host, repo };
}

export function parseGithubDownloadAsset(
  variant: AdminReleaseVariant,
): InstalledReleaseAsset | null {
  let parsed: URL;
  try {
    parsed = new URL(variant.upstreamUrl.trim());
  } catch {
    return null;
  }
  const host = parsed.hostname.toLowerCase();
  if (host !== "github.com" && host !== "www.github.com") {
    return null;
  }
  const segments = parsed.pathname.split("/").filter(Boolean);
  // /<owner>/<repo>/releases/download/<tag>/<asset>
  if (
    segments.length < 6 ||
    segments[2] !== "releases" ||
    segments[3] !== "download"
  ) {
    return null;
  }
  const owner = segments[0] ?? "";
  const repo = (segments[1] ?? "").replace(/\.git$/i, "");
  const rawTag = segments[4] ?? "";
  const rawAsset = segments.slice(5).join("/");
  if (!owner || !repo || !rawTag || !rawAsset) {
    return null;
  }
  return {
    provider: "github",
    host: "github.com",
    repo: `${owner}/${repo}`,
    tag: safeDecodeURIComponent(rawTag),
    assetName: safeDecodeURIComponent(rawAsset),
    sha256: variant.sha256,
    sizeBytes: variant.sizeBytes,
    upstreamUrl: variant.upstreamUrl,
  };
}

export function parseGitlabDownloadAsset(
  variant: AdminReleaseVariant,
  options?: { allowCustomHost?: boolean },
): InstalledReleaseAsset | null {
  let parsed: URL;
  try {
    parsed = new URL(variant.upstreamUrl.trim());
  } catch {
    return null;
  }
  if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
    return null;
  }
  const rawHost = parsed.hostname.toLowerCase();
  const host = rawHost === "www.gitlab.com" ? "gitlab.com" : rawHost;
  if (!options?.allowCustomHost && host !== "gitlab.com") {
    return null;
  }

  const segments = parsed.pathname.split("/").filter(Boolean);

  // Pattern 1: /<project...>/-/releases/<tag>/downloads/<asset...>
  const dashIdx = segments.indexOf("-");
  if (
    dashIdx >= 2 &&
    segments[dashIdx + 1] === "releases" &&
    segments[dashIdx + 3] === "downloads" &&
    segments.length > dashIdx + 4
  ) {
    const repo = normalizeGitlabProjectSegments(segments.slice(0, dashIdx));
    const rawTag = segments[dashIdx + 2] ?? "";
    const rawAsset = segments.slice(dashIdx + 4).join("/");
    if (repo && rawTag && rawAsset) {
      return {
        provider: "gitlab",
        host,
        repo,
        tag: safeDecodeURIComponent(rawTag),
        assetName: safeDecodeURIComponent(rawAsset),
        sha256: variant.sha256,
        sizeBytes: variant.sizeBytes,
        upstreamUrl: variant.upstreamUrl,
      };
    }
  }

  // Pattern 2: /api/v4/projects/<id>/packages/generic/<pkg>/<version>/<file...>
  if (
    segments.length >= 9 &&
    segments[0] === "api" &&
    segments[1] === "v4" &&
    segments[2] === "projects" &&
    segments[4] === "packages" &&
    segments[5] === "generic"
  ) {
    const rawProjectId = segments[3] ?? "";
    const rawTag = segments[7] ?? "";
    const rawAsset = segments.slice(8).join("/");
    if (rawTag && rawAsset) {
      const repo = /^\d+$/.test(rawProjectId)
        ? null
        : normalizeGitlabProjectSegments(
            safeDecodeURIComponent(rawProjectId).split("/").filter(Boolean),
          );
      return {
        provider: "gitlab",
        host,
        repo,
        tag: safeDecodeURIComponent(rawTag),
        assetName: safeDecodeURIComponent(rawAsset),
        sha256: variant.sha256,
        sizeBytes: variant.sizeBytes,
        upstreamUrl: variant.upstreamUrl,
      };
    }
  }

  return null;
}

export function summarizeApprovedRelease(
  app: Pick<AdminApp, "approvedReleaseId" | "sourceType">,
  releases: ReadonlyArray<AdminReleaseWithVariants>,
): StoreReleaseSummary | null {
  let approved: AdminReleaseWithVariants | undefined;
  if (app.approvedReleaseId !== null) {
    approved = releases.find((r) => r.id === app.approvedReleaseId);
  }
  if (!approved) {
    approved = releases.find((r) => r.state === "approved");
  }
  if (!approved) {
    return null;
  }

  const allowCustomGitlabHost = app.sourceType === "gitlab_release";
  const installedAssets: Array<InstalledReleaseAsset> = [];
  for (const variant of approved.variants) {
    const parsed =
      parseGithubDownloadAsset(variant) ??
      parseGitlabDownloadAsset(variant, {
        allowCustomHost: allowCustomGitlabHost,
      });
    if (parsed) {
      installedAssets.push(parsed);
    }
  }

  const tags = new Set(installedAssets.map((a) => a.tag));
  const installedTag = tags.size === 1 ? (installedAssets[0]?.tag ?? null) : null;

  return {
    id: approved.id,
    versionName: approved.versionName,
    versionCode: approved.versionCode,
    releasedAt: approved.releasedAt,
    createdAt: approved.createdAt,
    installedTag,
    installedAssets,
  };
}

function readIncludePrereleases(sourceConfig: JsonObject): boolean {
  const value = sourceConfig.includePrereleases;
  return value === true;
}

function readAssetRegex(sourceConfig: JsonObject): string | null {
  const value = sourceConfig.assetRegex;
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

export function resolveReleaseSource(
  app: Pick<AdminApp, "sourceType" | "sourceConfig" | "homepageUrl">,
  currentRelease: StoreReleaseSummary | null,
): { source: ResolvedReleaseSource | null; otherReason?: string } {
  const includePrereleases = readIncludePrereleases(app.sourceConfig);
  const assetRegex = readAssetRegex(app.sourceConfig);
  const installedAssets = currentRelease?.installedAssets ?? [];
  const githubVariant = installedAssets.find(
    (a) => a.provider === "github" && a.repo !== null,
  );
  const gitlabVariant = installedAssets.find(
    (a) => a.provider === "gitlab" && a.repo !== null,
  );

  switch (app.sourceType) {
    case "github_release": {
      const fromConfig = parseGithubRepoValue(app.sourceConfig.repo);
      if (fromConfig) {
        return {
          source: {
            provider: "github",
            host: "github.com",
            repo: fromConfig,
            origin: "sourceConfig",
            includePrereleases,
            assetRegex,
          },
        };
      }
      if (githubVariant?.repo) {
        return {
          source: {
            provider: "github",
            host: "github.com",
            repo: githubVariant.repo,
            origin: "variantUpstreamUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      const fromHome = parseGithubRepoFromUrl(app.homepageUrl);
      if (fromHome) {
        return {
          source: {
            provider: "github",
            host: "github.com",
            repo: fromHome,
            origin: "homepageUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      return {
        source: null,
        otherReason: "sourceType=github_release but no valid GitHub repo found",
      };
    }

    case "gitlab_release": {
      const fromConfig = parseGitlabRepoValue(
        app.sourceConfig.repo,
        app.sourceConfig.host,
      );
      if (fromConfig) {
        return {
          source: {
            provider: "gitlab",
            host: fromConfig.host,
            repo: fromConfig.repo,
            origin: "sourceConfig",
            includePrereleases,
            assetRegex,
          },
        };
      }
      if (gitlabVariant?.repo) {
        return {
          source: {
            provider: "gitlab",
            host: gitlabVariant.host,
            repo: gitlabVariant.repo,
            origin: "variantUpstreamUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      const fromHome = parseGitlabRepoFromUrl(app.homepageUrl, {
        allowCustomHost: true,
      });
      if (fromHome) {
        return {
          source: {
            provider: "gitlab",
            host: fromHome.host,
            repo: fromHome.repo,
            origin: "homepageUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      return {
        source: null,
        otherReason: "sourceType=gitlab_release but no valid GitLab project found",
      };
    }

    case "json_feed":
    case "html_links":
    case "direct_url":
    case "custom":
      return {
        source: null,
        otherReason: `sourceType=${app.sourceType}`,
      };

    case "none": {
      const firstVariantWithRepo = installedAssets.find((a) => a.repo !== null);
      if (firstVariantWithRepo?.repo) {
        return {
          source: {
            provider: firstVariantWithRepo.provider,
            host: firstVariantWithRepo.host,
            repo: firstVariantWithRepo.repo,
            origin: "variantUpstreamUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      const fromGithubHome = parseGithubRepoFromUrl(app.homepageUrl);
      if (fromGithubHome) {
        return {
          source: {
            provider: "github",
            host: "github.com",
            repo: fromGithubHome,
            origin: "homepageUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      const fromGitlabHome = parseGitlabRepoFromUrl(app.homepageUrl);
      if (fromGitlabHome) {
        return {
          source: {
            provider: "gitlab",
            host: fromGitlabHome.host,
            repo: fromGitlabHome.repo,
            origin: "homepageUrl",
            includePrereleases,
            assetRegex,
          },
        };
      }
      return {
        source: null,
        otherReason: "sourceType=none and no GitHub/GitLab URL",
      };
    }

    default:
      return assertNever(app.sourceType);
  }
}

export function normalizeGithubReleases(
  raw: ReadonlyArray<GithubRelease>,
): Array<UpstreamRelease> {
  return raw.map((rel) => ({
    tagName: rel.tag_name,
    name: rel.name,
    draft: rel.draft,
    prerelease: rel.prerelease,
    publishedAt: rel.published_at,
    createdAt: rel.created_at,
    htmlUrl: rel.html_url,
    assets: rel.assets.map((asset) => ({
      name: asset.name,
      size: asset.size,
      digest: asset.digest ?? null,
      updatedAt: asset.updated_at,
      downloadUrl: asset.browser_download_url,
    })),
  }));
}

export function normalizeGitlabReleases(
  raw: ReadonlyArray<GitlabRelease>,
  host: string,
  repo: string,
): Array<UpstreamRelease> {
  return raw.map((rel) => {
    const links = rel.assets?.links ?? [];
    return {
      tagName: rel.tag_name,
      name: rel.name ?? null,
      draft: rel.upcoming_release === true,
      prerelease: false,
      publishedAt: rel.released_at ?? rel.created_at,
      createdAt: rel.created_at,
      htmlUrl:
        rel._links?.self ??
        `https://${host}/${repo}/-/releases/${encodeURIComponent(rel.tag_name)}`,
      assets: links.map((link) => {
        const downloadUrl = link.direct_asset_url || link.url;
        return {
          name: link.name.trim() || basenameFromUrl(downloadUrl),
          size: null,
          digest: null,
          updatedAt: null,
          downloadUrl,
        };
      }),
    };
  });
}

async function fetchGithubReleases(repo: string): Promise<RepoFetchResult> {
  const proc = Bun.spawn(
    ["gh", "api", `repos/${repo}/releases?per_page=${RELEASES_PER_PAGE}`],
    {
      stdin: "ignore",
      stdout: "pipe",
      stderr: "pipe",
    },
  );

  const [stdout, stderr, exitCode] = await Promise.all([
    new Response(proc.stdout).text(),
    new Response(proc.stderr).text(),
    proc.exited,
  ]);

  if (exitCode !== 0) {
    const detail = stderr.trim() || stdout.trim() || `gh exited with code ${exitCode}`;
    return { ok: false, provider: "github", host: "github.com", repo, error: detail };
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(stdout);
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    return {
      ok: false,
      provider: "github",
      host: "github.com",
      repo,
      error: `Invalid JSON from gh api: ${message}`,
    };
  }

  if (!Array.isArray(parsed)) {
    return {
      ok: false,
      provider: "github",
      host: "github.com",
      repo,
      error: "Unexpected non-array response from GitHub releases API",
    };
  }

  return {
    ok: true,
    provider: "github",
    host: "github.com",
    repo,
    releases: normalizeGithubReleases(parsed as Array<GithubRelease>),
  };
}

export async function fetchGitlabReleases(
  host: string,
  repo: string,
  fetchFn: typeof fetch = fetch,
  token?: string,
): Promise<RepoFetchResult> {
  const url = `https://${host}/api/v4/projects/${encodeURIComponent(repo)}/releases?per_page=${RELEASES_PER_PAGE}`;
  const headers = new Headers({
    Accept: "application/json",
    "User-Agent": GITLAB_USER_AGENT,
  });
  const authToken =
    token?.trim() ||
    process.env.GITLAB_TOKEN?.trim() ||
    process.env.GL_TOKEN?.trim() ||
    "";
  if (authToken) {
    headers.set("PRIVATE-TOKEN", authToken);
  }

  let response: Response;
  try {
    response = await fetchFn(url, { method: "GET", headers });
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    return { ok: false, provider: "gitlab", host, repo, error: message };
  }

  if (!response.ok) {
    let detail = "";
    try {
      const body = (await response.json()) as {
        message?: unknown;
        error?: unknown;
      };
      if (typeof body.message === "string" && body.message.trim()) {
        detail = `: ${body.message.trim()}`;
      } else if (typeof body.error === "string" && body.error.trim()) {
        detail = `: ${body.error.trim()}`;
      }
    } catch {
      // Ignore non-JSON error bodies.
    }
    return {
      ok: false,
      provider: "gitlab",
      host,
      repo,
      error: `HTTP ${response.status}${detail}`,
    };
  }

  let parsed: unknown;
  try {
    parsed = await response.json();
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    return {
      ok: false,
      provider: "gitlab",
      host,
      repo,
      error: `Invalid JSON from GitLab releases API: ${message}`,
    };
  }

  if (!Array.isArray(parsed)) {
    return {
      ok: false,
      provider: "gitlab",
      host,
      repo,
      error: "Unexpected non-array response from GitLab releases API",
    };
  }

  return {
    ok: true,
    provider: "gitlab",
    host,
    repo,
    releases: normalizeGitlabReleases(parsed as Array<GitlabRelease>, host, repo),
  };
}

function normalizeVersion(raw: string): string {
  return raw
    .trim()
    .toLowerCase()
    .replace(/^(?:release[-_]?|android[-_]?|version[-_]?|v(?=\d))/i, "")
    .trim();
}

function versionsMatch(
  storeVersionName: string,
  upstreamTagName: string,
  upstreamReleaseName: string | null,
): boolean {
  const normStore = normalizeVersion(storeVersionName);
  if (!normStore) {
    return false;
  }

  const candidates = [upstreamTagName, upstreamReleaseName ?? ""].filter(Boolean);
  for (const candidate of candidates) {
    const normCandidate = normalizeVersion(candidate);
    if (normCandidate === normStore) {
      return true;
    }
    // Check if the store version appears as a bounded token inside the tag or
    // release title (e.g. versionName "20260405" in tag "Citra_MMJ_20260405" or
    // versionName "1.2.3" in title "App Name v1.2.3").
    if (normStore.length >= 2) {
      const escaped = normStore.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
      const tokenPattern = new RegExp(
        `(?:^|[^a-z0-9.])v?${escaped}(?:$|[^a-z0-9.])`,
        "i",
      );
      if (tokenPattern.test(candidate)) {
        return true;
      }
    }
  }

  return false;
}

function parseEpochMs(iso: string | null | undefined): number | null {
  if (!iso) {
    return null;
  }
  const ms = Date.parse(iso);
  return Number.isNaN(ms) ? null : ms;
}

export function selectCandidateRelease(
  releases: ReadonlyArray<UpstreamRelease>,
  source: ResolvedReleaseSource,
): {
  candidate: UpstreamRelease | null;
  matchingAssets: Array<string>;
  nonDrafts: Array<UpstreamRelease>;
  notes: Array<string>;
} {
  const notes: Array<string> = [];
  // Sort by publishedAt (falling back to createdAt) newest-first.
  const nonDrafts = releases
    .filter((r) => !r.draft)
    .sort((a, b) => {
      const aMs = parseEpochMs(a.publishedAt ?? a.createdAt) ?? 0;
      const bMs = parseEpochMs(b.publishedAt ?? b.createdAt) ?? 0;
      return bMs - aMs;
    });
  if (nonDrafts.length === 0) {
    return { candidate: null, matchingAssets: [], nonDrafts, notes };
  }

  let pool = source.includePrereleases
    ? nonDrafts
    : nonDrafts.filter((r) => !r.prerelease);

  if (pool.length === 0) {
    pool = nonDrafts;
    notes.push("Repo only has prereleases; comparing against latest prerelease");
  }

  let regex: RegExp | null = null;
  if (source.assetRegex) {
    try {
      regex = new RegExp(source.assetRegex);
    } catch (error) {
      const msg = error instanceof Error ? error.message : String(error);
      notes.push(`Invalid sourceConfig.assetRegex (${msg}); ignoring regex`);
    }
  }

  if (!regex) {
    const candidate = pool[0] ?? null;
    const matchingAssets = candidate
      ? candidate.assets
          .map((a) => a.name)
          .filter((name) => /\.(apk|zip|7z|tar\.gz|tgz)$/i.test(name))
      : [];
    return { candidate, matchingAssets, nonDrafts, notes };
  }

  const newest = pool[0] as UpstreamRelease;
  const newestMatches = newest.assets
    .map((a) => a.name)
    .filter((name) => regex.test(name));

  if (newestMatches.length > 0) {
    return { candidate: newest, matchingAssets: newestMatches, nonDrafts, notes };
  }

  // Newest release has no asset matching assetRegex. If it still contains an
  // APK, upstream may have renamed the file, so surface it instead of skipping.
  const newestApks = newest.assets
    .map((a) => a.name)
    .filter((name) => name.toLowerCase().endsWith(".apk"));
  if (newestApks.length > 0) {
    notes.push(
      `Latest release ${newest.tagName} has APK asset(s) that do not match assetRegex "${source.assetRegex}"`,
    );
    return { candidate: newest, matchingAssets: [], nonDrafts, notes };
  }

  // Otherwise check whether an earlier release matches assetRegex (e.g. latest
  // release was PC-only / non-Android).
  for (let i = 1; i < pool.length; i++) {
    const rel = pool[i] as UpstreamRelease;
    const matches = rel.assets
      .map((a) => a.name)
      .filter((name) => regex.test(name));
    if (matches.length > 0) {
      notes.push(
        `Skipped newer release ${newest.tagName} (no asset matching assetRegex and no .apk)`,
      );
      return { candidate: rel, matchingAssets: matches, nonDrafts, notes };
    }
  }

  notes.push(
    `No recent release matched assetRegex "${source.assetRegex}"; showing latest release ${newest.tagName}`,
  );
  return { candidate: newest, matchingAssets: [], nonDrafts, notes };
}

function summarizeUpstreamRelease(
  release: UpstreamRelease,
  matchingAssets: Array<string>,
): UpstreamReleaseSummary {
  return {
    tagName: release.tagName,
    name: release.name,
    publishedAt: release.publishedAt ?? release.createdAt,
    prerelease: release.prerelease,
    htmlUrl: release.htmlUrl,
    matchingAssets,
    allAssets: release.assets.map((a) => a.name),
  };
}

export function evaluateUpstreamApp(
  base: BaseAppReport,
  source: ResolvedReleaseSource,
  repoResult: RepoFetchResult,
):
  | { kind: "outOfDate"; report: OutOfDateReport }
  | { kind: "upToDate"; report: UpToDateReport }
  | { kind: "error"; report: CheckErrorReport } {
  const providerLabel = source.provider === "gitlab" ? "GitLab" : "GitHub";

  if (!repoResult.ok) {
    return {
      kind: "error",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        error: repoResult.error,
      },
    };
  }

  const { candidate, matchingAssets, nonDrafts, notes } = selectCandidateRelease(
    repoResult.releases,
    source,
  );
  if (!candidate) {
    return {
      kind: "error",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        error: `${providerLabel} repository has no published releases`,
      },
    };
  }

  const latestSummary = summarizeUpstreamRelease(candidate, matchingAssets);
  const current = base.currentRelease;

  if (!current) {
    return {
      kind: "outOfDate",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        reason: "no_approved_release",
        latestRelease: latestSummary,
        notes,
      },
    };
  }

  const candidatePublishedMs = parseEpochMs(
    candidate.publishedAt ?? candidate.createdAt,
  );
  const storeReleasedMs = parseEpochMs(current.releasedAt);
  const storeCreatedMs = parseEpochMs(current.createdAt);

  // Path 1: We know the exact release tag that was ingested.
  if (current.installedTag !== null) {
    if (current.installedTag === candidate.tagName) {
      // Check if a rolling release tag had its asset replaced in-place after
      // tShop ingested it (when upstream exposes digest/size/updatedAt).
      const rollingChanges: Array<string> = [];
      for (const installed of current.installedAssets) {
        const asset = candidate.assets.find((a) => a.name === installed.assetName);
        if (!asset) {
          continue;
        }
        const assetUpdatedMs = parseEpochMs(asset.updatedAt);
        const isApk = asset.name.toLowerCase().endsWith(".apk");
        if (isApk) {
          const digest = asset.digest?.trim();
          if (digest && digest.toLowerCase().startsWith("sha256:")) {
            const upstreamSha = digest.slice("sha256:".length).toLowerCase();
            if (upstreamSha !== installed.sha256.toLowerCase()) {
              rollingChanges.push(
                `${asset.name} sha256 changed (${installed.sha256.slice(0, 12)} -> ${upstreamSha.slice(0, 12)})`,
              );
            }
            continue;
          }
          if (asset.size !== null && asset.size !== installed.sizeBytes) {
            rollingChanges.push(
              `${asset.name} size changed (${installed.sizeBytes} -> ${asset.size} bytes)`,
            );
            continue;
          }
        }

        // For non-APK containers (e.g. .zip) or APKs without a digest,
        // compare asset.updatedAt against when tShop ingested the release.
        if (
          assetUpdatedMs !== null &&
          storeCreatedMs !== null &&
          assetUpdatedMs > storeCreatedMs
        ) {
          rollingChanges.push(
            `${asset.name} updated at ${asset.updatedAt} (ingested at ${current.createdAt})`,
          );
        }
      }

      if (rollingChanges.length > 0) {
        return {
          kind: "outOfDate",
          report: {
            ...base,
            provider: source.provider,
            host: source.host,
            repo: source.repo,
            repoOrigin: source.origin,
            reason: "rolling_asset_updated",
            latestRelease: latestSummary,
            notes: [...notes, ...rollingChanges],
          },
        };
      }

      return {
        kind: "upToDate",
        report: {
          ...base,
          provider: source.provider,
          host: source.host,
          repo: source.repo,
          repoOrigin: source.origin,
          reason: "tag_match",
          latestRelease: latestSummary,
          notes,
        },
      };
    }

    // Installed tag differs from candidate tag. Make sure the store isn't
    // actually ahead (e.g. tracking a prerelease newer than the latest stable).
    const installedIdx = nonDrafts.findIndex(
      (r) => r.tagName === current.installedTag,
    );
    const candidateIdx = nonDrafts.findIndex(
      (r) => r.tagName === candidate.tagName,
    );
    if (
      installedIdx !== -1 &&
      candidateIdx !== -1 &&
      installedIdx < candidateIdx
    ) {
      return {
        kind: "upToDate",
        report: {
          ...base,
          provider: source.provider,
          host: source.host,
          repo: source.repo,
          repoOrigin: source.origin,
          reason: "store_ahead_of_stable",
          latestRelease: latestSummary,
          notes: [
            ...notes,
            `Store has ${current.installedTag}, which is newer than candidate ${candidate.tagName}`,
          ],
        },
      };
    }

    return {
      kind: "outOfDate",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        reason: "newer_tag",
        latestRelease: latestSummary,
        notes,
      },
    };
  }

  // Path 2: No installed tag (e.g. non-standard upstreamUrl).
  if (versionsMatch(current.versionName, candidate.tagName, candidate.name)) {
    return {
      kind: "upToDate",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        reason: "version_match",
        latestRelease: latestSummary,
        notes,
      },
    };
  }

  if (
    candidatePublishedMs !== null &&
    storeReleasedMs !== null &&
    candidatePublishedMs - storeReleasedMs <= TIMESTAMP_DRIFT_MS
  ) {
    return {
      kind: "upToDate",
      report: {
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        reason: "timestamp_current",
        latestRelease: latestSummary,
        notes: [
          ...notes,
          `Version string "${current.versionName}" differs from tag "${candidate.tagName}", but release date is current`,
        ],
      },
    };
  }

  return {
    kind: "outOfDate",
    report: {
      ...base,
      provider: source.provider,
      host: source.host,
      repo: source.repo,
      repoOrigin: source.origin,
      reason: "newer_release",
      latestRelease: latestSummary,
      notes,
    },
  };
}

function formatDate(iso: string | null | undefined): string {
  if (!iso) {
    return "-";
  }
  return iso.slice(0, 10);
}

function formatCurrentVersion(rel: StoreReleaseSummary | null): string {
  if (!rel) {
    return "(no approved release)";
  }
  const parts = [rel.versionName];
  if (rel.installedTag && rel.installedTag !== rel.versionName) {
    parts.push(`tag=${rel.installedTag}`);
  }
  parts.push(formatDate(rel.releasedAt));
  return parts.join(" ");
}

function formatRepoLabel(item: {
  provider: ReleaseProvider;
  host: string;
  repo: string;
}): string {
  if (item.provider === "gitlab" && item.host !== "gitlab.com") {
    return `${item.host}/${item.repo}`;
  }
  return item.repo;
}

function printTextReport(report: CheckReport, showAll: boolean): void {
  const { totals } = report;
  console.log(`Store:   ${report.storeUrl} (status=${report.statusFilter})`);
  console.log(
    `Checked: ${totals.apps} apps (${totals.githubBacked} GitHub, ${totals.gitlabBacked} GitLab, ${totals.other} other)`,
  );
  console.log(
    `Result:  ${totals.outOfDate} out-of-date, ${totals.upToDate} up-to-date, ${totals.errors} error(s)`,
  );

  if (report.outOfDate.length > 0) {
    console.log(`\n=== Out-of-date (${report.outOfDate.length}) ===`);
    for (const item of report.outOfDate) {
      const pre = item.latestRelease.prerelease ? " [prerelease]" : "";
      const providerField = item.provider === "gitlab" ? "gitlab: " : "github: ";
      console.log(`\n- ${item.name} (${item.packageName}, slug=${item.slug})`);
      console.log(`    repo:    ${formatRepoLabel(item)} (${item.repoOrigin})`);
      console.log(`    store:   ${formatCurrentVersion(item.currentRelease)}`);
      console.log(
        `    ${providerField}${item.latestRelease.tagName}${pre} (${formatDate(item.latestRelease.publishedAt)})  [${item.reason}]`,
      );
      console.log(`    url:     ${item.latestRelease.htmlUrl}`);
      if (item.latestRelease.matchingAssets.length > 0) {
        console.log(`    assets:  ${item.latestRelease.matchingAssets.join(", ")}`);
      } else if (item.latestRelease.allAssets.length > 0) {
        console.log(
          `    assets:  (no regex match) ${item.latestRelease.allAssets.join(", ")}`,
        );
      }
      for (const note of item.notes) {
        console.log(`    note:    ${note}`);
      }
    }
  } else {
    console.log("\nAll GitHub/GitLab-backed listings are up-to-date.");
  }

  if (report.other.length > 0) {
    console.log(`\n=== Not backed by GitHub/GitLab (${report.other.length}) ===`);
    for (const item of report.other) {
      console.log(`\n- ${item.name} (${item.packageName}, slug=${item.slug})`);
      console.log(`    source:  ${item.reason}`);
      console.log(`    store:   ${formatCurrentVersion(item.currentRelease)}`);
      console.log(`    home:    ${item.homepageUrl}`);
    }
  }

  if (report.errors.length > 0) {
    console.log(`\n=== Release check errors (${report.errors.length}) ===`);
    for (const item of report.errors) {
      console.log(`\n- ${item.name} (${item.packageName}, slug=${item.slug})`);
      console.log(
        `    repo:    ${item.provider}:${formatRepoLabel(item)} (${item.repoOrigin})`,
      );
      console.log(`    store:   ${formatCurrentVersion(item.currentRelease)}`);
      console.log(`    error:   ${item.error}`);
    }
  }

  if (showAll && report.upToDate.length > 0) {
    console.log(`\n=== Up-to-date (${report.upToDate.length}) ===`);
    for (const item of report.upToDate) {
      const tagPrefix = item.provider === "gitlab" ? "gl" : "gh";
      console.log(
        `  - ${item.slug} (${item.packageName}) | ${formatRepoLabel(item)} | store=${item.currentRelease?.versionName ?? "-"} | ${tagPrefix}=${item.latestRelease.tagName} [${item.reason}]`,
      );
      for (const note of item.notes) {
        console.log(`      note: ${note}`);
      }
    }
  }
}

function repoCacheKey(source: {
  provider: ReleaseProvider;
  host: string;
  repo: string;
}): string {
  return `${source.provider}:${source.host.toLowerCase()}:${source.repo.toLowerCase()}`;
}

async function main(): Promise<number> {
  let opts: CliOptions;
  try {
    opts = parseCliArgs(process.argv.slice(2));
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    console.error(`Error: ${message}`);
    return 2;
  }

  if (opts.help) {
    printHelp();
    return 0;
  }

  const globalOpts: GlobalCliOptions = {
    url: opts.url,
    token: opts.token,
    json: opts.json,
  };
  const configDir = resolveConfigDir(process.env);
  const connection = await resolveConnection(globalOpts, process.env, configDir);
  const client = new AdminClient({
    baseUrl: connection.url,
    token: connection.token,
  });

  const listResponse = await client.listApps(
    opts.status === "all"
      ? { rehostMode: "rehost" }
      : { status: opts.status, rehostMode: "rehost" },
  );
  const apps = listResponse.apps.filter(
    (app) =>
      app.rehostMode === "rehost" && !app.capabilities.includes("deprecated"),
  );

  // Fetch release details for every app in parallel so we have versionName,
  // releasedAt, and variant upstreamUrls (which carry the exact release tag).
  const releasesByPackage = new Map<string, Array<AdminReleaseWithVariants>>();
  await mapConcurrent(apps, opts.concurrency, async (app) => {
    const response = await client.listReleases(app.packageName);
    releasesByPackage.set(app.packageName, response.releases);
  });

  const outOfDate: Array<OutOfDateReport> = [];
  const upToDate: Array<UpToDateReport> = [];
  const other: Array<OtherSourceReport> = [];
  const errors: Array<CheckErrorReport> = [];

  const trackedApps: Array<{
    base: BaseAppReport;
    source: ResolvedReleaseSource;
  }> = [];

  for (const app of apps) {
    const releases = releasesByPackage.get(app.packageName) ?? [];
    const currentRelease = summarizeApprovedRelease(app, releases);
    const base: BaseAppReport = {
      packageName: app.packageName,
      slug: app.slug,
      name: app.name.en,
      status: app.status,
      sourceType: app.sourceType,
      homepageUrl: app.homepageUrl,
      currentRelease,
    };

    const resolved = resolveReleaseSource(app, currentRelease);
    if (!resolved.source) {
      other.push({
        ...base,
        sourceConfig: app.sourceConfig,
        reason: resolved.otherReason ?? `sourceType=${app.sourceType}`,
      });
      continue;
    }

    trackedApps.push({ base, source: resolved.source });
  }

  // Deduplicate upstream repositories before querying GitHub/GitLab APIs.
  const uniqueRepos = new Map<
    string,
    { provider: ReleaseProvider; host: string; repo: string }
  >();
  for (const { source } of trackedApps) {
    const key = repoCacheKey(source);
    if (!uniqueRepos.has(key)) {
      uniqueRepos.set(key, {
        provider: source.provider,
        host: source.host,
        repo: source.repo,
      });
    }
  }

  const repoEntries = Array.from(uniqueRepos.entries());
  const repoResults = new Map<string, RepoFetchResult>();
  await mapConcurrent(repoEntries, opts.concurrency, async ([key, target]) => {
    const result =
      target.provider === "gitlab"
        ? await fetchGitlabReleases(target.host, target.repo)
        : await fetchGithubReleases(target.repo);
    repoResults.set(key, result);
  });

  for (const { base, source } of trackedApps) {
    const repoResult = repoResults.get(repoCacheKey(source));
    if (!repoResult) {
      errors.push({
        ...base,
        provider: source.provider,
        host: source.host,
        repo: source.repo,
        repoOrigin: source.origin,
        error: "Internal error: missing upstream lookup result",
      });
      continue;
    }

    const evaluation = evaluateUpstreamApp(base, source, repoResult);
    switch (evaluation.kind) {
      case "outOfDate":
        outOfDate.push(evaluation.report);
        break;
      case "upToDate":
        upToDate.push(evaluation.report);
        break;
      case "error":
        errors.push(evaluation.report);
        break;
      default:
        assertNever(evaluation);
    }
  }

  const githubBacked = trackedApps.filter(
    ({ source }) => source.provider === "github",
  ).length;
  const gitlabBacked = trackedApps.filter(
    ({ source }) => source.provider === "gitlab",
  ).length;

  const report: CheckReport = {
    storeUrl: connection.url,
    statusFilter: opts.status,
    checkedAt: new Date().toISOString(),
    totals: {
      apps: apps.length,
      githubBacked,
      gitlabBacked,
      outOfDate: outOfDate.length,
      upToDate: upToDate.length,
      other: other.length,
      errors: errors.length,
    },
    outOfDate,
    other,
    errors,
    upToDate,
  };

  if (opts.json) {
    console.log(JSON.stringify(report, null, 2));
  } else {
    printTextReport(report, opts.showAll);
  }

  return errors.length > 0 ? 1 : 0;
}

if (import.meta.main) {
  main()
    .then((code) => {
      process.exitCode = code;
    })
    .catch((error: unknown) => {
      if (error instanceof AdminApiError) {
        console.error(
          `Admin API error (${error.status} ${error.code}): ${error.message}`,
        );
      } else if (error instanceof Error) {
        console.error(`Error: ${error.message}`);
      } else {
        console.error(`Error: ${String(error)}`);
      }
      process.exitCode = 1;
    });
}
