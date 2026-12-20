import { UPDATE_WEIGHT } from "@tshop/shared/ranking";
import type {
  FailureReasonFamily,
  StatsAppRow,
  StatsDocument,
  StatsFailureWeeklySeriesRow,
} from "@tshop/shared/stats";
import { classifyFailureReasonFamily } from "@tshop/shared/stats";
import type {
  CategoryId,
  InstallFailureReason,
  Tile,
} from "@tshop/shared/types";

const MONTH_ABBREVIATIONS = [
  "Jan",
  "Feb",
  "Mar",
  "Apr",
  "May",
  "Jun",
  "Jul",
  "Aug",
  "Sep",
  "Oct",
  "Nov",
  "Dec",
] as const;

export interface WeeklyAggregatePoint {
  weekStartUtcDay: string;
  install: number;
  update: number;
  unknown: number;
  total: number;
}

export interface WeeklyFailureAggregatePoint {
  weekStartUtcDay: string;
  source: number;
  user: number;
  compat: number;
  installer: number;
  total: number;
}

export interface FailureDeviceBuildRow {
  androidRelease: string;
  sdkInt: number;
  buildInfo: string;
  total: number;
  topReason: InstallFailureReason;
}

export interface FailureTshopVersionReasonCount {
  reason: InstallFailureReason;
  count: number;
}

export interface FailureTshopVersionRow {
  tshopVersion: string;
  total: number;
  topReason: InstallFailureReason;
  reasons: Array<FailureTshopVersionReasonCount>;
}

export interface TotalsBreakdown {
  installs7d: number;
  updates7d: number;
  failures7d: number;
  failuresAllTime: number;
}

export function aggregateWeeklySeries(
  doc: StatsDocument,
  categoryFilter: CategoryId | "all" = "all",
  packageName?: string,
): Array<WeeklyAggregatePoint> {
  const allowedPackages = buildAllowedPackages(
    doc,
    categoryFilter,
    packageName,
  );
  const byWeek = new Map<string, WeeklyAggregatePoint>();

  for (const week of doc.weeks) {
    byWeek.set(week, {
      weekStartUtcDay: week,
      install: 0,
      update: 0,
      unknown: 0,
      total: 0,
    });
  }

  for (const row of doc.weeklySeries) {
    if (allowedPackages !== null && !allowedPackages.has(row.packageName)) {
      continue;
    }
    const point = byWeek.get(row.weekStartUtcDay);
    if (!point) {
      continue;
    }
    point.install += row.install;
    point.update += row.update;
    point.unknown += row.unknown;
    point.total += row.install + row.update + row.unknown;
  }

  return doc.weeks
    .map((week) => byWeek.get(week))
    .filter((item): item is WeeklyAggregatePoint => item !== undefined);
}

export function aggregateWeeklyFailures(
  doc: StatsDocument,
  categoryFilter: CategoryId | "all" = "all",
  packageName?: string,
): Array<WeeklyFailureAggregatePoint> {
  const allowedPackages = buildAllowedPackages(
    doc,
    categoryFilter,
    packageName,
  );
  const byWeek = new Map<string, WeeklyFailureAggregatePoint>();

  for (const week of doc.weeks) {
    byWeek.set(week, {
      weekStartUtcDay: week,
      source: 0,
      user: 0,
      compat: 0,
      installer: 0,
      total: 0,
    });
  }

  for (const row of doc.failureWeeklySeries) {
    if (allowedPackages !== null && !allowedPackages.has(row.packageName)) {
      continue;
    }
    const point = byWeek.get(row.weekStartUtcDay);
    if (!point) {
      continue;
    }
    const family: FailureReasonFamily = classifyFailureReasonFamily(row.reason);
    switch (family) {
      case "source":
        point.source += row.count;
        break;
      case "user":
        point.user += row.count;
        break;
      case "compat":
        point.compat += row.count;
        break;
      case "installer":
        point.installer += row.count;
        break;
      default:
        assertNever(family);
    }
    point.total += row.count;
  }

  return doc.weeks
    .map((week) => byWeek.get(week))
    .filter((item): item is WeeklyFailureAggregatePoint => item !== undefined);
}

export function aggregateFailuresByDeviceBuild(
  doc: StatsDocument,
): Array<FailureDeviceBuildRow> {
  const map = new Map<
    string,
    {
      androidRelease: string;
      sdkInt: number;
      buildInfo: string;
      total: number;
      reasonCounts: Map<InstallFailureReason, number>;
    }
  >();

  for (const row of doc.failureWeeklySeries) {
    const key = `${row.sdkInt}|${row.androidRelease}|${row.buildInfo}`;
    let entry = map.get(key);
    if (!entry) {
      entry = {
        androidRelease: row.androidRelease,
        sdkInt: row.sdkInt,
        buildInfo: row.buildInfo,
        total: 0,
        reasonCounts: new Map<InstallFailureReason, number>(),
      };
      map.set(key, entry);
    }

    entry.total += row.count;
    entry.reasonCounts.set(
      row.reason,
      (entry.reasonCounts.get(row.reason) ?? 0) + row.count,
    );
  }

  const out: Array<FailureDeviceBuildRow> = [];
  for (const entry of map.values()) {
    let topReason: InstallFailureReason = "unknown";
    let topScore = -1;
    for (const [reason, score] of entry.reasonCounts) {
      if (score > topScore) {
        topScore = score;
        topReason = reason;
      }
    }
    out.push({
      androidRelease: entry.androidRelease,
      sdkInt: entry.sdkInt,
      buildInfo: entry.buildInfo,
      total: entry.total,
      topReason,
    });
  }

  return out.sort(
    (a, b) =>
      b.total - a.total ||
      b.sdkInt - a.sdkInt ||
      a.buildInfo.localeCompare(b.buildInfo),
  );
}

export function aggregateFailuresByTshopVersion(
  doc: StatsDocument,
): Array<FailureTshopVersionRow> {
  const map = new Map<
    string,
    {
      tshopVersion: string;
      total: number;
      reasonCounts: Map<InstallFailureReason, number>;
    }
  >();

  for (const row of doc.failureWeeklySeries) {
    const version = row.tshopVersion ?? "";
    let entry = map.get(version);
    if (!entry) {
      entry = {
        tshopVersion: version,
        total: 0,
        reasonCounts: new Map<InstallFailureReason, number>(),
      };
      map.set(version, entry);
    }

    entry.total += row.count;
    entry.reasonCounts.set(
      row.reason,
      (entry.reasonCounts.get(row.reason) ?? 0) + row.count,
    );
  }

  const out: Array<FailureTshopVersionRow> = [];
  for (const entry of map.values()) {
    const reasons: Array<FailureTshopVersionReasonCount> = [
      ...entry.reasonCounts.entries(),
    ]
      .map(([reason, count]) => ({ reason, count }))
      .sort((a, b) => b.count - a.count || a.reason.localeCompare(b.reason));

    out.push({
      tshopVersion: entry.tshopVersion,
      total: entry.total,
      topReason: reasons[0]?.reason ?? "unknown",
      reasons,
    });
  }

  return out.sort((a, b) =>
    compareTshopVersionsDesc(a.tshopVersion, b.tshopVersion),
  );
}

export function formatTshopVersion(version: string): string {
  const trimmed = version.trim();
  if (trimmed.length === 0) {
    return "";
  }
  return trimmed.startsWith("v") || trimmed.startsWith("V")
    ? trimmed
    : `v${trimmed}`;
}

function compareTshopVersionsDesc(a: string, b: string): number {
  if (a === b) {
    return 0;
  }
  if (a.length === 0) {
    return 1;
  }
  if (b.length === 0) {
    return -1;
  }

  const parsedA = parseSemverLike(a);
  const parsedB = parseSemverLike(b);
  if (parsedA && parsedB) {
    const maxLen = Math.max(parsedA.nums.length, parsedB.nums.length);
    for (let i = 0; i < maxLen; i += 1) {
      const diff = (parsedB.nums[i] ?? 0) - (parsedA.nums[i] ?? 0);
      if (diff !== 0) {
        return diff;
      }
    }
    if (parsedA.pre !== parsedB.pre) {
      if (parsedA.pre.length === 0) {
        return -1;
      }
      if (parsedB.pre.length === 0) {
        return 1;
      }
      return parsedB.pre.localeCompare(parsedA.pre);
    }
  }

  return b.localeCompare(a);
}

function parseSemverLike(
  raw: string,
): { nums: Array<number>; pre: string } | null {
  const normalized =
    raw.startsWith("v") || raw.startsWith("V") ? raw.slice(1) : raw;
  const match = /^(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$/.exec(
    normalized,
  );
  if (!match) {
    return null;
  }
  const nums = (match[1] ?? "").split(".").map(Number);
  if (nums.some((n) => !Number.isFinite(n))) {
    return null;
  }
  return { nums, pre: match[2] ?? "" };
}

export function getAppFailures(
  doc: StatsDocument,
  packageName: string,
): Array<StatsFailureWeeklySeriesRow> {
  return doc.failureWeeklySeries
    .filter((row) => row.packageName === packageName)
    .sort(
      (a, b) =>
        b.weekStartUtcDay.localeCompare(a.weekStartUtcDay) ||
        b.count - a.count ||
        a.reason.localeCompare(b.reason),
    );
}

export function computeTotalsBreakdown(doc: StatsDocument): TotalsBreakdown {
  let installs7d = 0;
  let updates7d = 0;

  for (const row of doc.rows) {
    installs7d += row.installs7d;
    updates7d += row.updates7d;
  }

  return {
    installs7d,
    updates7d,
    failures7d: doc.totals.failuresLast7Days,
    failuresAllTime: doc.totals.failuresAllTime,
  };
}

export function computeWeightedDemand7d(row: StatsAppRow): number {
  const weighted = row.installs7d + UPDATE_WEIGHT * row.updates7d;
  return Math.round(weighted * 10) / 10;
}

export function formatShortWeek(utcDay: string): string {
  const parts = utcDay.split("-");
  if (parts.length !== 3) {
    return utcDay;
  }
  const monthIdx = Number(parts[1]) - 1;
  const day = Number(parts[2]);
  const monthName = MONTH_ABBREVIATIONS[monthIdx];
  if (!monthName || !Number.isFinite(day)) {
    return utcDay;
  }
  return `${monthName} ${day}`;
}

export function formatStatCount(value: number): string {
  return value.toLocaleString("en-US");
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  const kb = bytes / 1024;
  if (kb < 1024) {
    return `${kb.toFixed(1)} KB`;
  }
  const mb = kb / 1024;
  return `${mb.toFixed(1)} MB`;
}

export function formatTileBackground(tile: Tile): string {
  if (tile.backdropColors.length === 2) {
    return `linear-gradient(${tile.backdropAngle}deg, ${tile.backdropColors[0]}, ${tile.backdropColors[1]})`;
  }
  return tile.backdropColors[0];
}

function buildAllowedPackages(
  doc: StatsDocument,
  categoryFilter: CategoryId | "all",
  packageName?: string,
): Set<string> | null {
  if (packageName) {
    return new Set<string>([packageName]);
  }
  if (categoryFilter === "all") {
    return null;
  }
  const set = new Set<string>();
  for (const row of doc.rows) {
    if (row.category === categoryFilter) {
      set.add(row.packageName);
    }
  }
  return set;
}

function assertNever(value: never): never {
  throw new Error(`Unexpected value: ${String(value)}`);
}
