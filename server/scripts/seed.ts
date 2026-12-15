import { spawnSync } from "node:child_process";
import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  statSync,
  writeFileSync,
} from "node:fs";
import { join, resolve } from "node:path";
import { DatabaseSync } from "node:sqlite";
import type { SQLInputValue } from "node:sqlite";
import {
  buildSignedArtifacts,
  compileCatalog,
  DEV_KEY_ID,
  sha256Hex,
} from "@tshop/shared";
import type {
  CapabilityTag,
  Catalog,
  CatalogQueryDb,
  CategoryFrame,
  Changelog,
  Entry,
  Pointer,
  SqlParam,
  Variant,
} from "@tshop/shared";
import { getPlatformProxy } from "wrangler";
import type { Env } from "../src/types";

const SERVER_ROOT = resolve(import.meta.dirname, "..");
const SEED_CACHE_DIR = join(SERVER_ROOT, ".seed-cache");
const APK_CACHE_DIR = join(SEED_CACHE_DIR, "apks");
const ART_CACHE_DIR = join(SEED_CACHE_DIR, "art");
const WRANGLER_CONFIG_PATH = join(SERVER_ROOT, ".void-wrangler.jsonc");
const WRANGLER_PERSIST_DIR = join(SERVER_ROOT, ".wrangler/state/v3");
const WRANGLER_D1_DIR = join(
  WRANGLER_PERSIST_DIR,
  "d1/miniflare-D1DatabaseObject",
);

const DEFAULT_SOURCE_URL = "https://staging.tshop.dev";
const DEFAULT_PER_CATEGORY = 4;
const DEFAULT_MAX_APK_MB = 50;
const ART_URL_PREFIX = "/art/";
const ART_DOWNLOAD_CONCURRENCY = 8;
const APK_DOWNLOAD_CONCURRENCY = 4;
const R2_UPLOAD_CONCURRENCY = 8;
const R2_MULTIPART_PART_BYTES = 25 * 1024 * 1024;
const BYTES_PER_MIB = 1024 * 1024;
const APK_CONTENT_TYPE = "application/vnd.android.package-archive";
const JSON_CONTENT_TYPE = "application/json; charset=utf-8";

interface SeedOptions {
  sourceUrl: string;
  perCategory: number;
  maxApkBytes: number;
  seedAll: boolean;
  skipApks: boolean;
  showHelp: boolean;
}

interface ApkDownloadTask {
  sha256: string;
  sizeBytes: number;
  upstreamUrl: string;
  cachePath: string;
}

interface R2UploadTask {
  bucket: "assets" | "apks";
  key: string;
  bytes: Uint8Array;
  contentType: string;
  immutable: boolean;
}

async function main(): Promise<void> {
  const options = parseArgs(process.argv.slice(2));
  if (options.showHelp) {
    printHelp();
    return;
  }

  ensureCacheDirs();

  console.log(`Fetching catalog from ${options.sourceUrl}...`);
  const sourceCatalog = await fetchSourceCatalog(options.sourceUrl);
  const selectedEntries = selectEntries(sourceCatalog, options);

  if (selectedEntries.length === 0) {
    throw new Error("No entries selected from source catalog.");
  }

  const artFilenames = collectArtFilenames(selectedEntries);
  const apkTasks = options.skipApks ? [] : collectApkTasks(selectedEntries);
  const totalApkBytes = apkTasks.reduce((sum, task) => sum + task.sizeBytes, 0);

  console.log(
    `Selected ${selectedEntries.length} apps across ${countDistinctCategories(selectedEntries)} categories ` +
      `(${artFilenames.length} art files` +
      (options.skipApks
        ? ", skipping APKs"
        : `, ${apkTasks.length} APKs / ${formatMiB(totalApkBytes)}`) +
      ").",
  );

  const artFiles = await downloadArtFiles(options.sourceUrl, artFilenames);
  const apkFiles = await downloadApkFiles(options.sourceUrl, apkTasks);

  console.log("Applying local D1 migrations...");
  runCommand(["bun", "run", "db:migrate"]);

  const catalogDbPath = findCatalogSqlitePath();
  const generatedAt = new Date().toISOString();

  console.log(`Populating local D1 catalog (${catalogDbPath})...`);
  const db = new DatabaseSync(catalogDbPath);
  let compiledCatalog: Catalog;
  let artifacts: ReturnType<typeof buildSignedArtifacts>;
  try {
    seedCatalogDatabase(
      db,
      sourceCatalog.categories,
      sourceCatalog.capabilityTags,
      selectedEntries,
      options,
      generatedAt,
    );
    compiledCatalog = await compileCatalog(createSqliteCatalogDb(db), {
      generatedAt,
    });
    artifacts = buildSignedArtifacts(compiledCatalog);
    recordPublishHistory(
      db,
      generatedAt,
      artifacts.catalogSha256,
      compiledCatalog.entries.length,
    );
    db.exec("PRAGMA wal_checkpoint(TRUNCATE);");
  } finally {
    db.close();
  }

  const catalogFileName = `catalog-${artifacts.catalogSha256}.json`;
  const uploads: Array<R2UploadTask> = [
    ...artFiles.map(({ filename, bytes }) => ({
      bucket: "assets" as const,
      key: `public/art/${filename}`,
      bytes,
      contentType: artContentType(filename),
      immutable: true,
    })),
    ...apkFiles.map(({ sha256, bytes }) => ({
      bucket: "apks" as const,
      key: `${sha256}.apk`,
      bytes,
      contentType: APK_CONTENT_TYPE,
      immutable: true,
    })),
    {
      bucket: "assets",
      key: `public/catalog/${catalogFileName}`,
      bytes: artifacts.catalogBytes,
      contentType: JSON_CONTENT_TYPE,
      immutable: false,
    },
    {
      bucket: "assets",
      key: "public/pointer.json",
      bytes: new TextEncoder().encode(artifacts.pointerJson),
      contentType: JSON_CONTENT_TYPE,
      immutable: false,
    },
  ];

  console.log(`Syncing ${uploads.length} objects to local Wrangler R2...`);
  const uploadedCount = await uploadAllToLocalR2(uploads);
  console.log(
    `R2 ready: ${uploadedCount} uploaded, ${uploads.length - uploadedCount} already present.`,
  );

  printSummary(
    options,
    compiledCatalog,
    artifacts,
    artFiles.length,
    apkFiles.length,
  );
}

function parseArgs(argv: ReadonlyArray<string>): SeedOptions {
  let sourceUrl = DEFAULT_SOURCE_URL;
  let perCategory = DEFAULT_PER_CATEGORY;
  let maxApkMb = DEFAULT_MAX_APK_MB;
  let seedAll = false;
  let skipApks = false;
  let showHelp = false;

  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    if (arg === "--help" || arg === "-h") {
      showHelp = true;
      continue;
    }
    if (arg === "--all") {
      seedAll = true;
      continue;
    }
    if (arg === "--no-apks" || arg === "--skip-apks") {
      skipApks = true;
      continue;
    }
    if (arg === "--source") {
      sourceUrl = requireFlagValue(argv, ++i, "--source").replace(/\/+$/, "");
      continue;
    }
    if (arg.startsWith("--source=")) {
      sourceUrl = arg.slice("--source=".length).replace(/\/+$/, "");
      continue;
    }
    if (arg === "--per-category") {
      perCategory = parsePositiveInt(
        requireFlagValue(argv, ++i, "--per-category"),
        "--per-category",
      );
      continue;
    }
    if (arg.startsWith("--per-category=")) {
      perCategory = parsePositiveInt(
        arg.slice("--per-category=".length),
        "--per-category",
      );
      continue;
    }
    if (arg === "--max-apk-mb") {
      maxApkMb = parsePositiveInt(
        requireFlagValue(argv, ++i, "--max-apk-mb"),
        "--max-apk-mb",
      );
      continue;
    }
    if (arg.startsWith("--max-apk-mb=")) {
      maxApkMb = parsePositiveInt(
        arg.slice("--max-apk-mb=".length),
        "--max-apk-mb",
      );
      continue;
    }
    throw new Error(`Unknown flag "${arg}". Run with --help for usage.`);
  }

  return {
    sourceUrl,
    perCategory,
    maxApkBytes: maxApkMb * BYTES_PER_MIB,
    seedAll,
    skipApks,
    showHelp,
  };
}

function requireFlagValue(
  argv: ReadonlyArray<string>,
  index: number,
  flag: string,
): string {
  const value = argv[index];
  if (value === undefined || value.length === 0) {
    throw new Error(`Missing value for ${flag}.`);
  }
  return value;
}

function parsePositiveInt(raw: string, flag: string): number {
  const parsed = Number.parseInt(raw, 10);
  if (!Number.isInteger(parsed) || parsed <= 0) {
    throw new Error(`Expected a positive integer for ${flag}, got "${raw}".`);
  }
  return parsed;
}

function printHelp(): void {
  console.log(`Usage: bun run --cwd server seed [options]

Seeds local Wrangler D1 and R2 from a live tShop catalog (default: ${DEFAULT_SOURCE_URL}).

Options:
  --per-category <n>  Max apps to seed per category (default: ${DEFAULT_PER_CATEGORY})
  --max-apk-mb <n>    Prefer apps with APKs <= N MiB (default: ${DEFAULT_MAX_APK_MB})
  --all               Seed every app in the source catalog
  --no-apks           Seed metadata and artwork only (skip APK downloads)
  --source <url>      Catalog origin to seed from (default: ${DEFAULT_SOURCE_URL})
  -h, --help          Show this help
`);
}

async function fetchSourceCatalog(sourceUrl: string): Promise<Catalog> {
  const pointerUrl = `${sourceUrl}/pointer.json`;
  const pointer = await fetchJson<Pointer>(pointerUrl);
  if (
    typeof pointer.catalogUrl !== "string" ||
    pointer.catalogUrl.length === 0
  ) {
    throw new Error(`Pointer at ${pointerUrl} is missing catalogUrl.`);
  }

  const catalogUrl = new URL(pointer.catalogUrl, `${sourceUrl}/`).toString();
  const catalog = await fetchJson<Catalog>(catalogUrl);
  if (
    !Array.isArray(catalog.categories) ||
    !Array.isArray(catalog.entries) ||
    !Array.isArray(catalog.capabilityTags)
  ) {
    throw new Error(`Invalid catalog payload from ${catalogUrl}.`);
  }

  return catalog;
}

function selectEntries(catalog: Catalog, options: SeedOptions): Array<Entry> {
  if (options.seedAll) {
    return [...catalog.entries];
  }

  const entriesByPackage = new Map<string, Entry>(
    catalog.entries.map((entry) => [entry.packageName, entry]),
  );
  const selected = new Map<string, Entry>();

  for (const category of catalog.categories) {
    const categoryEntries: Array<Entry> = [];
    for (const packageName of category.entries) {
      const entry = entriesByPackage.get(packageName);
      if (entry !== undefined) {
        categoryEntries.push(entry);
      }
    }
    if (categoryEntries.length === 0) {
      continue;
    }

    const eligible = options.skipApks
      ? categoryEntries
      : categoryEntries.filter(
          (entry) =>
            entry.rehostMode === "landing" ||
            totalEntryApkBytes(entry) <= options.maxApkBytes,
        );

    let picked = [...eligible]
      .sort((a, b) => scoreEntry(b, options) - scoreEntry(a, options))
      .slice(0, options.perCategory);

    if (picked.length === 0) {
      const smallest = [...categoryEntries].sort(
        (a, b) => totalEntryApkBytes(a) - totalEntryApkBytes(b),
      )[0];
      if (smallest !== undefined) {
        picked = [smallest];
      }
    }

    // Ensure categories that contain a landing app include one for UI coverage.
    if (
      picked.length >= 3 &&
      !picked.some((entry) => entry.rehostMode === "landing")
    ) {
      const landingCandidate = eligible
        .filter((entry) => entry.rehostMode === "landing")
        .sort((a, b) => scoreEntry(b, options) - scoreEntry(a, options))[0];
      if (landingCandidate !== undefined) {
        picked[picked.length - 1] = landingCandidate;
      }
    }

    for (const entry of picked) {
      selected.set(entry.packageName, entry);
    }
  }

  return [...selected.values()].sort((a, b) => a.rank - b.rank);
}

function scoreEntry(entry: Entry, options: SeedOptions): number {
  const bytes = totalEntryApkBytes(entry);
  let score = 0;

  if (entry.packageName === "app.wayfinder") {
    score += 1000;
  }
  if (entry.featureUrl !== null) {
    score += 40;
  }
  if (entry.screenshots.length > 0) {
    score += 25;
  }
  if (entry.capabilities.length > 0) {
    score += 10;
  }
  if (entry.rehostMode === "landing") {
    score += 35;
  } else if (!options.skipApks) {
    if (bytes <= 25 * BYTES_PER_MIB) {
      score += 45;
    } else if (bytes <= options.maxApkBytes) {
      score += 25;
    }
    score -= bytes / (8 * BYTES_PER_MIB);
  }

  score -= entry.rank * 0.1;
  return score;
}

function totalEntryApkBytes(entry: Entry): number {
  if (entry.rehostMode !== "rehost" || entry.release === null) {
    return 0;
  }
  return entry.release.variants.reduce(
    (sum, variant) => sum + variant.sizeBytes,
    0,
  );
}

function collectArtFilenames(entries: ReadonlyArray<Entry>): Array<string> {
  const filenames = new Set<string>();
  for (const entry of entries) {
    filenames.add(stripArtPrefix(entry.tile.iconUrl));
    if (entry.featureUrl !== null) {
      filenames.add(stripArtPrefix(entry.featureUrl));
    }
    for (const shot of entry.screenshots) {
      filenames.add(stripArtPrefix(shot.thumbUrl));
      filenames.add(stripArtPrefix(shot.fullUrl));
    }
  }
  return [...filenames].sort();
}

function collectApkTasks(
  entries: ReadonlyArray<Entry>,
): Array<ApkDownloadTask> {
  const bySha = new Map<string, ApkDownloadTask>();
  for (const entry of entries) {
    if (entry.rehostMode !== "rehost" || entry.release === null) {
      continue;
    }
    for (const variant of entry.release.variants) {
      const sha256 = variant.sha256.toLowerCase();
      if (!bySha.has(sha256)) {
        bySha.set(sha256, {
          sha256,
          sizeBytes: variant.sizeBytes,
          upstreamUrl: variant.upstreamUrl,
          cachePath: join(APK_CACHE_DIR, `${sha256}.apk`),
        });
      }
    }
  }
  return [...bySha.values()];
}

async function downloadArtFiles(
  sourceUrl: string,
  filenames: ReadonlyArray<string>,
): Promise<Array<{ filename: string; bytes: Uint8Array }>> {
  let cachedCount = 0;
  let downloadedCount = 0;

  const results = await mapWithConcurrency(
    filenames,
    ART_DOWNLOAD_CONCURRENCY,
    async (filename) => {
      const cachePath = join(ART_CACHE_DIR, filename);
      if (existsSync(cachePath) && statSync(cachePath).size > 0) {
        cachedCount++;
        return { filename, bytes: new Uint8Array(readFileSync(cachePath)) };
      }

      const bytes = await fetchBinary(`${sourceUrl}/art/${filename}`);
      writeFileSync(cachePath, bytes);
      downloadedCount++;
      return { filename, bytes };
    },
  );

  console.log(
    `Art ready: ${downloadedCount} downloaded, ${cachedCount} cached.`,
  );
  return results;
}

async function downloadApkFiles(
  sourceUrl: string,
  tasks: ReadonlyArray<ApkDownloadTask>,
): Promise<Array<{ sha256: string; bytes: Uint8Array }>> {
  if (tasks.length === 0) {
    return [];
  }

  let cachedCount = 0;
  let downloadedCount = 0;

  const results = await mapWithConcurrency(
    tasks,
    APK_DOWNLOAD_CONCURRENCY,
    async (task) => {
      if (
        existsSync(task.cachePath) &&
        statSync(task.cachePath).size === task.sizeBytes
      ) {
        const cached = new Uint8Array(readFileSync(task.cachePath));
        if (sha256Hex(cached) === task.sha256) {
          cachedCount++;
          return { sha256: task.sha256, bytes: cached };
        }
      }

      const url = `${sourceUrl}/apk/${task.sha256}.apk`;
      console.log(
        `Downloading APK ${task.sha256.slice(0, 12)} (${formatMiB(task.sizeBytes)})...`,
      );
      const bytes = await fetchBinary(url);
      const actualSha = sha256Hex(bytes);
      if (actualSha !== task.sha256) {
        throw new Error(
          `APK SHA-256 mismatch for ${url}: expected ${task.sha256}, got ${actualSha}`,
        );
      }
      writeFileSync(task.cachePath, bytes);
      downloadedCount++;
      return { sha256: task.sha256, bytes };
    },
  );

  console.log(
    `APKs ready: ${downloadedCount} downloaded, ${cachedCount} cached.`,
  );
  return results;
}

function seedCatalogDatabase(
  db: DatabaseSync,
  categories: ReadonlyArray<CategoryFrame>,
  capabilityTags: ReadonlyArray<CapabilityTag>,
  entries: ReadonlyArray<Entry>,
  options: SeedOptions,
  now: string,
): void {
  db.exec("BEGIN");
  try {
    db.exec(
      "UPDATE apps SET approved_release_id = NULL, previous_release_id = NULL",
    );
    db.exec("DELETE FROM release_variants");
    db.exec("DELETE FROM releases");
    db.exec("DELETE FROM app_assets");
    db.exec("DELETE FROM app_certs");
    db.exec("DELETE FROM apps");

    const upsertCategoryStmt = db.prepare(
      `INSERT INTO categories (
        id,
        name_i18n,
        description_i18n,
        sort_order,
        created_at,
        updated_at
      ) VALUES (?, ?, NULL, ?, ?, ?)
      ON CONFLICT(id) DO UPDATE SET
        name_i18n = excluded.name_i18n,
        sort_order = excluded.sort_order,
        updated_at = excluded.updated_at`,
    );

    for (let index = 0; index < categories.length; index++) {
      const category = categories[index];
      upsertCategoryStmt.run(
        category.id,
        JSON.stringify(category.name),
        (index + 1) * 10,
        now,
        now,
      );
    }

    const upsertTagStmt = db.prepare(
      `INSERT INTO capability_tags (
        tag,
        label_i18n,
        min_client_version_code,
        created_at
      ) VALUES (?, ?, 1, ?)
      ON CONFLICT(tag) DO UPDATE SET
        label_i18n = excluded.label_i18n`,
    );

    for (const tag of capabilityTags) {
      upsertTagStmt.run(tag.tag, JSON.stringify(tag.label), now);
    }

    const insertAppStmt = db.prepare(
      `INSERT INTO apps (
        package_name,
        slug,
        status,
        rehost_mode,
        landing_reason_i18n,
        landing_url,
        name_i18n,
        summary_i18n,
        description_i18n,
        compat_notes_i18n,
        publisher,
        homepage_url,
        primary_category,
        search_tags,
        capabilities,
        backdrop_colors,
        backdrop_angle,
        icon_scale,
        seed_rank,
        editorial_pin,
        source_type,
        source_config,
        license_spdx,
        license_notes,
        approved_release_id,
        previous_release_id,
        created_at,
        updated_at
      ) VALUES (?, ?, 'published', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 'none', '{}', 'NOASSERTION', ?, NULL, NULL, ?, ?)`,
    );

    const insertCertStmt = db.prepare(
      `INSERT INTO app_certs (
        package_name,
        sha256_fingerprint,
        label,
        active,
        added_reason,
        added_by,
        created_at
      ) VALUES (?, ?, ?, 1, ?, 'seed-script', ?)`,
    );

    const insertReleaseStmt = db.prepare(
      `INSERT INTO releases (
        package_name,
        version_code,
        version_name,
        released_at,
        changelog_i18n,
        state,
        variants_are_user_choice,
        validation_report,
        quarantine_reasons,
        promoted_by,
        superseded_at,
        created_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, '{}', NULL, 'seed-script', ?, ?)`,
    );

    const insertVariantStmt = db.prepare(
      `INSERT INTO release_variants (
        release_id,
        sha256,
        size_bytes,
        abis,
        min_sdk,
        target_sdk,
        label_i18n,
        note_i18n,
        upstream_url,
        r2_key,
        r2_present,
        r2_gc_after
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL)`,
    );

    const insertAssetStmt = db.prepare(
      `INSERT INTO app_assets (
        package_name,
        kind,
        sort_order,
        raw_r2_key,
        webp_sha256,
        thumb_webp_sha256,
        width,
        height,
        source_url,
        rights_basis,
        created_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    );

    const updateAppReleasesStmt = db.prepare(
      "UPDATE apps SET approved_release_id = ?, previous_release_id = ? WHERE package_name = ?",
    );

    for (const entry of entries) {
      insertAppStmt.run(
        entry.packageName,
        entry.slug,
        entry.rehostMode,
        entry.landing === null ? null : JSON.stringify(entry.landing.reason),
        entry.landing === null ? null : entry.landing.url,
        JSON.stringify(entry.name),
        JSON.stringify(entry.summary),
        JSON.stringify(entry.description),
        entry.compatNotes === null ? null : JSON.stringify(entry.compatNotes),
        entry.publisher,
        entry.homepageUrl,
        entry.category,
        JSON.stringify(entry.searchTags),
        JSON.stringify(entry.capabilities),
        JSON.stringify(entry.tile.backdropColors),
        entry.tile.backdropAngle,
        entry.tile.iconScale,
        entry.rank,
        `Seeded from ${options.sourceUrl}`,
        now,
        now,
      );

      for (const fingerprint of entry.allowedSigningCerts) {
        insertCertStmt.run(
          entry.packageName,
          fingerprint,
          `${entry.publisher} release key`,
          `Seeded from ${options.sourceUrl}`,
          now,
        );
      }

      let approvedReleaseId: number | null = null;
      let previousReleaseId: number | null = null;
      const seenReleases = new Set<string>();

      if (entry.release !== null) {
        const activeChangelog = findMatchingChangelog(
          entry.changelogs,
          entry.release.versionCode,
          entry.release.versionName,
        );
        const activeResult = insertReleaseStmt.run(
          entry.packageName,
          entry.release.versionCode,
          entry.release.versionName,
          entry.release.releasedAt,
          activeChangelog === null
            ? null
            : JSON.stringify(activeChangelog.notes),
          "approved",
          entry.release.variantsAreUserChoice ? 1 : 0,
          null,
          now,
        );
        approvedReleaseId = Number(activeResult.lastInsertRowid);
        seenReleases.add(
          releaseKey(
            entry.release.versionCode,
            entry.release.versionName,
            entry.release.releasedAt,
          ),
        );

        if (entry.rehostMode === "rehost") {
          for (const variant of entry.release.variants) {
            insertVariantRow(
              insertVariantStmt,
              approvedReleaseId,
              variant,
              options.skipApks ? 0 : 1,
            );
          }
        }
      }

      for (const changelog of entry.changelogs) {
        const key = releaseKey(
          changelog.versionCode,
          changelog.versionName,
          changelog.releasedAt,
        );
        if (seenReleases.has(key)) {
          continue;
        }
        seenReleases.add(key);

        const historicalResult = insertReleaseStmt.run(
          entry.packageName,
          changelog.versionCode,
          changelog.versionName,
          changelog.releasedAt,
          JSON.stringify(changelog.notes),
          "superseded",
          0,
          now,
          now,
        );
        if (previousReleaseId === null) {
          previousReleaseId = Number(historicalResult.lastInsertRowid);
        }
      }

      updateAppReleasesStmt.run(
        approvedReleaseId,
        previousReleaseId,
        entry.packageName,
      );

      const iconFilename = stripArtPrefix(entry.tile.iconUrl);
      insertAssetStmt.run(
        entry.packageName,
        "icon",
        0,
        `raw/${iconFilename}`,
        iconFilename,
        null,
        256,
        256,
        `${options.sourceUrl}${entry.tile.iconUrl}`,
        `Seeded from ${options.sourceUrl}`,
        now,
      );

      if (entry.featureUrl !== null) {
        const featureFilename = stripArtPrefix(entry.featureUrl);
        insertAssetStmt.run(
          entry.packageName,
          "feature",
          0,
          `raw/${featureFilename}`,
          featureFilename,
          null,
          1280,
          720,
          `${options.sourceUrl}${entry.featureUrl}`,
          `Seeded from ${options.sourceUrl}`,
          now,
        );
      }

      for (let index = 0; index < entry.screenshots.length; index++) {
        const shot = entry.screenshots[index];
        const fullFilename = stripArtPrefix(shot.fullUrl);
        const thumbFilename = stripArtPrefix(shot.thumbUrl);
        insertAssetStmt.run(
          entry.packageName,
          "screenshot",
          index,
          `raw/${fullFilename}`,
          fullFilename,
          thumbFilename,
          shot.width,
          shot.height,
          `${options.sourceUrl}${shot.fullUrl}`,
          `Seeded from ${options.sourceUrl}`,
          now,
        );
      }
    }

    db.exec("COMMIT");
  } catch (error) {
    db.exec("ROLLBACK");
    throw error;
  }
}

function insertVariantRow(
  stmt: ReturnType<DatabaseSync["prepare"]>,
  releaseId: number,
  variant: Variant,
  r2Present: 0 | 1,
): void {
  const sha256 = variant.sha256.toLowerCase();
  stmt.run(
    releaseId,
    sha256,
    variant.sizeBytes,
    JSON.stringify(variant.abis),
    variant.minSdk,
    variant.targetSdk,
    variant.label === null ? null : JSON.stringify(variant.label),
    variant.note === null ? null : JSON.stringify(variant.note),
    variant.upstreamUrl,
    `${sha256}.apk`,
    r2Present,
  );
}

function findMatchingChangelog(
  changelogs: ReadonlyArray<Changelog>,
  versionCode: number | null,
  versionName: string,
): Changelog | null {
  for (const item of changelogs) {
    if (item.versionCode === versionCode && item.versionName === versionName) {
      return item;
    }
  }
  return changelogs[0] ?? null;
}

function releaseKey(
  versionCode: number | null,
  versionName: string,
  releasedAt: string,
): string {
  return `${versionCode ?? "null"}|${versionName}|${releasedAt}`;
}

function recordPublishHistory(
  db: DatabaseSync,
  generatedAt: string,
  catalogSha256: string,
  entryCount: number,
): void {
  db.prepare(
    `INSERT INTO publish_history (
      generated_at,
      schema_version,
      min_client_version_code,
      key_id,
      catalog_sha256,
      pages_deployment_id,
      apk_base_url,
      entry_count,
      trigger,
      created_at
    ) VALUES (?, 1, 1, ?, ?, 'local-seed', '/apk', ?, 'seed-script', ?)`,
  ).run(generatedAt, DEV_KEY_ID, catalogSha256, entryCount, generatedAt);
}

function createSqliteCatalogDb(db: DatabaseSync): CatalogQueryDb {
  return {
    all<T>(sql: string, params: ReadonlyArray<SqlParam> = []): Array<T> {
      const stmt = db.prepare(sql);
      const sqlParams: Array<SQLInputValue> = [...params];
      const rows = stmt.all(...sqlParams).map((row) => ({ ...row }));
      // oxlint-disable-next-line quality/no-chained-type-assertions, typescript/no-unsafe-type-assertion -- node:sqlite StatementSync.all() is untyped and bridges to CatalogQueryDb<T>.
      return rows as unknown as Array<T>;
    },
  };
}

function findCatalogSqlitePath(): string {
  if (!existsSync(WRANGLER_D1_DIR)) {
    throw new Error(
      `Local Wrangler D1 directory not found at ${WRANGLER_D1_DIR}.`,
    );
  }

  const candidates = readdirSync(WRANGLER_D1_DIR)
    .filter((name) => name.endsWith(".sqlite") && name !== "metadata.sqlite")
    .map((name) => join(WRANGLER_D1_DIR, name));

  for (const candidate of candidates) {
    const db = new DatabaseSync(candidate, { readOnly: true });
    try {
      const row = db
        .prepare(
          "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'apps'",
        )
        .get();
      if (row !== undefined) {
        return candidate;
      }
    } finally {
      db.close();
    }
  }

  throw new Error(
    `Could not locate tshop-catalog SQLite database in ${WRANGLER_D1_DIR}.`,
  );
}

async function uploadAllToLocalR2(
  uploads: ReadonlyArray<R2UploadTask>,
): Promise<number> {
  const proxy = await getPlatformProxy<Env>({
    configPath: WRANGLER_CONFIG_PATH,
    persist: { path: WRANGLER_PERSIST_DIR },
  });
  let uploadedCount = 0;
  try {
    await mapWithConcurrency(uploads, R2_UPLOAD_CONCURRENCY, async (upload) => {
      const bucket =
        upload.bucket === "apks"
          ? proxy.env.APKS_BUCKET
          : proxy.env.ASSETS_BUCKET;
      if (upload.immutable) {
        const existing = await bucket.head(upload.key);
        if (existing !== null && existing.size === upload.bytes.byteLength) {
          return;
        }
      }
      if (upload.bytes.byteLength > R2_MULTIPART_PART_BYTES) {
        await uploadMultipartToR2(bucket, upload);
      } else {
        await bucket.put(upload.key, upload.bytes, {
          httpMetadata: {
            contentType: upload.contentType,
          },
        });
      }
      uploadedCount++;
    });
  } finally {
    await proxy.dispose();
  }
  return uploadedCount;
}

async function uploadMultipartToR2(
  bucket: R2Bucket,
  upload: R2UploadTask,
): Promise<void> {
  const multipart = await bucket.createMultipartUpload(upload.key, {
    httpMetadata: {
      contentType: upload.contentType,
    },
  });
  try {
    const parts: Array<R2UploadedPart> = [];
    for (
      let offset = 0, partNumber = 1;
      offset < upload.bytes.byteLength;
      offset += R2_MULTIPART_PART_BYTES, partNumber++
    ) {
      const end = Math.min(
        offset + R2_MULTIPART_PART_BYTES,
        upload.bytes.byteLength,
      );
      parts.push(
        await multipart.uploadPart(partNumber, upload.bytes.slice(offset, end)),
      );
    }
    await multipart.complete(parts);
  } catch (error) {
    await multipart.abort();
    throw error;
  }
}

function runCommand(cmd: ReadonlyArray<string>): void {
  const [command, ...args] = cmd;
  const result = spawnSync(command, args, {
    cwd: SERVER_ROOT,
    encoding: "utf8",
  });
  if (result.status !== 0) {
    const stdout = (result.stdout ?? "").trim();
    const stderr = (result.stderr ?? "").trim();
    throw new Error(
      `Command failed (${result.status ?? -1}): ${cmd.join(" ")}\n${stdout}\n${stderr}`,
    );
  }
}

async function fetchJson<T>(url: string): Promise<T> {
  const response = await fetch(url, {
    redirect: "follow",
    headers: {
      Accept: "application/json",
      "User-Agent": "tShop-Dev-Seed/2.0",
    },
  });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} fetching ${url}`);
  }
  return (await response.json()) as T;
}

async function fetchBinary(url: string): Promise<Uint8Array> {
  const response = await fetch(url, {
    redirect: "follow",
    headers: {
      "User-Agent": "tShop-Dev-Seed/2.0",
    },
  });
  if (!response.ok) {
    throw new Error(`HTTP ${response.status} fetching ${url}`);
  }
  return new Uint8Array(await response.arrayBuffer());
}

async function mapWithConcurrency<TInput, TOutput>(
  items: ReadonlyArray<TInput>,
  concurrency: number,
  worker: (item: TInput) => Promise<TOutput>,
): Promise<Array<TOutput>> {
  const results = Array.from<TOutput>({ length: items.length });
  let nextIndex = 0;

  async function runWorker(): Promise<void> {
    while (nextIndex < items.length) {
      const current = nextIndex;
      nextIndex++;
      results[current] = await worker(items[current]);
    }
  }

  const workerCount = Math.min(concurrency, items.length);
  await Promise.all(Array.from({ length: workerCount }, () => runWorker()));
  return results;
}

function stripArtPrefix(url: string): string {
  if (!url.startsWith(ART_URL_PREFIX)) {
    throw new Error(
      `Expected art URL starting with "${ART_URL_PREFIX}", got "${url}".`,
    );
  }
  return url.slice(ART_URL_PREFIX.length);
}

function artContentType(filename: string): string {
  const lower = filename.toLowerCase();
  if (lower.endsWith(".webp")) {
    return "image/webp";
  }
  if (lower.endsWith(".png")) {
    return "image/png";
  }
  if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
    return "image/jpeg";
  }
  return "application/octet-stream";
}

function countDistinctCategories(entries: ReadonlyArray<Entry>): number {
  return new Set(entries.map((entry) => entry.category)).size;
}

function formatMiB(bytes: number): string {
  return `${(bytes / BYTES_PER_MIB).toFixed(1)} MiB`;
}

function ensureCacheDirs(): void {
  mkdirSync(APK_CACHE_DIR, { recursive: true });
  mkdirSync(ART_CACHE_DIR, { recursive: true });
}

function printSummary(
  options: SeedOptions,
  catalog: Catalog,
  artifacts: ReturnType<typeof buildSignedArtifacts>,
  artCount: number,
  apkCount: number,
): void {
  console.log("");
  console.log("=== tShop Local Dev Seed Complete ===");
  console.log(`Source:         ${options.sourceUrl}`);
  console.log(
    `Apps seeded:    ${catalog.entries.length} across ${catalog.categories.length} categories`,
  );
  for (const frame of catalog.categories) {
    console.log(`  - ${frame.name.en} (${frame.id}): ${frame.entries.length}`);
  }
  console.log(`Art uploaded:   ${artCount} files`);
  console.log(
    `APKs uploaded:  ${options.skipApks ? "skipped (--no-apks)" : `${apkCount} files`}`,
  );
  console.log(
    `Catalog URL:    ${artifacts.catalogUrl} (${artifacts.catalogBytes.byteLength} bytes)`,
  );
  console.log(
    `Pointer URL:    http://localhost:8787/pointer.json (keyId: ${artifacts.pointer.keyId})`,
  );
  console.log("");
  console.log("Start the local dev server with:");
  console.log("  bun run dev");
}

await main();
