import type { StatsAppRow, StatsDocument } from "@tshop/shared/stats";
import type { CategoryId } from "@tshop/shared/types";
import { fbs } from "fbtee";
import { Fragment, useMemo, useState } from "react";
import { SitePageShell } from "../site-ui/SiteChrome";
import { RawDatasetExplorer } from "./RawDatasetExplorer";
import {
  computeTotalsBreakdown,
  computeWeightedDemand7d,
  formatBytes,
  formatStatCount,
  formatTileBackground,
} from "./statsAggregates";
import {
  AppWeeklySparkChart,
  IntentSplitBar,
  WeeklyActivityChart,
} from "./StatsCharts";
import { AppFailuresTable, InstallFailuresCard } from "./StatsFailures";

type SortKey =
  | "rank"
  | "name"
  | "installs7d"
  | "updates7d"
  | "failures7d"
  | "allTime";
type SortDir = "asc" | "desc";

export interface StatsDashboardProps {
  document: StatsDocument;
}

export function StatsDashboard({ document: doc }: StatsDashboardProps) {
  const [categoryFilter, setCategoryFilter] = useState<CategoryId | "all">(
    "all",
  );
  const [searchQuery, setSearchQuery] = useState("");
  const [sortKey, setSortKey] = useState<SortKey>("rank");
  const [sortDir, setSortDir] = useState<SortDir>("asc");
  const [expandedPackage, setExpandedPackage] = useState<string | null>(null);

  const breakdown = useMemo(() => computeTotalsBreakdown(doc), [doc]);

  const filteredRows = useMemo(() => {
    const query = searchQuery.trim().toLowerCase();
    const list = doc.rows.filter((row) => {
      if (categoryFilter !== "all" && row.category !== categoryFilter) {
        return false;
      }
      if (query.length === 0) {
        return true;
      }
      return (
        row.name.toLowerCase().includes(query) ||
        row.packageName.toLowerCase().includes(query) ||
        row.categoryName.toLowerCase().includes(query)
      );
    });

    return list.slice().sort((a, b) => {
      const cmp = compareRows(a, b, sortKey);
      return sortDir === "asc" ? cmp : -cmp;
    });
  }, [doc.rows, categoryFilter, searchQuery, sortKey, sortDir]);

  const maxAllTime = useMemo(
    () => Math.max(1, ...doc.rows.map((row) => row.allTime)),
    [doc.rows],
  );

  const handleSort = (nextKey: SortKey) => {
    if (sortKey === nextKey) {
      setSortDir((prev) => (prev === "asc" ? "desc" : "asc"));
      return;
    }
    setSortKey(nextKey);
    setSortDir(nextKey === "rank" || nextKey === "name" ? "asc" : "desc");
  };

  return (
    <SitePageShell
      activePage="stats"
      className="ts-web"
      title={
        <fbt desc="Hero title of the public stats dashboard. Keep 'tShop' unchanged.">
          tShop public stats
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the public stats dashboard. APK is the Android package format. Keep 'tShop' unchanged.">
          Completed APK downloads and anonymized install failures across
          published tShop apps.
        </fbt>
      }
    >
      <div className="ts-web__inner">
        <section
          className="ts-web__totals"
          aria-label={fbs(
            "Headline totals",
            "Accessibility label for the four headline statistic cards at the top of the stats dashboard",
          )}
        >
          <article className="ts-card ts-web__total">
            <h3>
              <fbt desc="Headline card title for completed downloads in the last 7 days">
                Last 7 days
              </fbt>
            </h3>
            <p className="ts-web__total-num">
              {doc.totals.last7Days.toLocaleString("en-US")}
            </p>
            <IntentSplitBar
              installs={breakdown.installs7d}
              updates={breakdown.updates7d}
            />
          </article>

          <article className="ts-card ts-web__total">
            <h3>
              <fbt desc="Headline card title for completed downloads since tShop started counting">
                All time
              </fbt>
            </h3>
            <p className="ts-web__total-num">
              {doc.totals.allTime.toLocaleString("en-US")}
            </p>
            <p className="ts-web__total-note">
              <fbt desc="Note under the all-time downloads total explaining that it sums completed downloads of every published release">
                Sum of completed downloads across all published releases.
              </fbt>
            </p>
          </article>

          <a
            className="ts-card ts-web__total ts-web__total--link ts-web__total--failures"
            href="#stats-failed-installs"
          >
            <h3>
              <fbt desc="Headline card title for failed installs in the last 7 days. The middle dot separates the metric from the 7d time window. 7d means seven days.">
                Failed installs · 7d
              </fbt>
            </h3>
            <p
              className={`ts-web__total-num${
                breakdown.failures7d > 0 ? " ts-web__total-num--warn" : ""
              }`}
            >
              {breakdown.failures7d.toLocaleString("en-US")}
            </p>
            <p className="ts-web__total-note">
              <fbt desc="Note on the failed-installs headline card. {allTimeCount} is the all-time failure total. The down arrow indicates the card jumps to the breakdown further down the page.">
                <fbt:param name="allTimeCount">
                  {breakdown.failuresAllTime.toLocaleString("en-US")}
                </fbt:param>{" "}
                all time · jump to breakdown ↓
              </fbt>
            </p>
          </a>

          <article className="ts-card ts-web__total">
            <h3>
              <fbt desc="Headline card title for how many catalog apps are included in download totals">
                Counted apps
              </fbt>
            </h3>
            <p className="ts-web__total-num">
              {doc.totals.apps.toLocaleString("en-US")}
            </p>
            <p className="ts-web__total-note">
              {doc.notCounted.length > 0 ? (
                <fbt desc="Note under Counted apps when some catalog entries are external landing pages without hosted APKs and are excluded from totals">
                  <fbt:plural
                    count={doc.notCounted.length}
                    many="external landing apps excluded."
                    name="excludedAppCount"
                    showCount="yes"
                  >
                    external landing app excluded.
                  </fbt:plural>
                </fbt>
              ) : (
                <fbt desc="Note under Counted apps when every listed app is a rehosted APK. Keep APK as the Android package format.">
                  Rehosted apps with published APKs.
                </fbt>
              )}
            </p>
          </article>
        </section>

        <WeeklyActivityChart
          document={doc}
          categoryFilter={categoryFilter}
          onCategoryFilterChange={setCategoryFilter}
        />

        <section
          className="ts-card ts-web__table"
          aria-label={fbs(
            "App popularity and downloads",
            "Accessibility label for the sortable table of apps by popularity on the stats dashboard",
          )}
        >
          <div className="ts-stats-card-head">
            <div>
              <h3>
                <fbt desc="Heading of the sortable apps-by-popularity table on the stats dashboard">
                  Apps by popularity
                </fbt>
              </h3>
              <p className="ts-stats-sub">
                <fbt desc="Subtitle under Apps by popularity. APK variants are ABI/architecture builds of the same app. 12-week trend is the sparkline shown when a row is expanded.">
                  Click any app row to inspect its 12-week trend, APK variants,
                  and install-failure breakdown.
                </fbt>
              </p>
            </div>
          </div>

          <div className="ts-web__controls">
            <label className="ts-sr-only" htmlFor="ts-stats-search">
              <fbt desc="Screen-reader label for the stats table search field">
                Filter apps
              </fbt>
            </label>
            <input
              id="ts-stats-search"
              type="search"
              className="ts-web__search"
              placeholder={fbs(
                "Filter apps or package IDs…",
                "Search placeholder for filtering the stats table by app name or Android package ID. Ellipsis indicates incremental filtering.",
              )}
              value={searchQuery}
              onChange={(event) => setSearchQuery(event.target.value)}
            />

            {doc.categories.length > 0 ? (
              <div
                className="ts-stats-pills"
                role="group"
                aria-label={fbs(
                  "Filter table by category",
                  "Accessibility label for the category filter pills above the stats popularity table",
                )}
              >
                <button
                  type="button"
                  className={`ts-stats-pill${
                    categoryFilter === "all" ? " is-active" : ""
                  }`}
                  onClick={() => setCategoryFilter("all")}
                >
                  <fbt desc="Category filter pill that shows every app in the stats table. {appCount} is the number of apps.">
                    All (
                    <fbt:param name="appCount">{doc.rows.length}</fbt:param>)
                  </fbt>
                </button>
                {doc.categories.map((cat) => (
                  <button
                    key={cat.id}
                    type="button"
                    className={`ts-stats-pill${
                      categoryFilter === cat.id ? " is-active" : ""
                    }`}
                    onClick={() => setCategoryFilter(cat.id)}
                  >
                    {cat.name}
                  </button>
                ))}
              </div>
            ) : null}
          </div>

          <div className="ts-web__table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">
                    <SortButton
                      label={String(
                        fbs(
                          "#",
                          "Column header for popularity rank in the stats table. Keep as a compact rank symbol.",
                        ),
                      )}
                      column="rank"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col">
                    <SortButton
                      label={String(
                        fbs(
                          "App",
                          "Column header for the app name in the stats popularity table",
                        ),
                      )}
                      column="name"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col" className="col-cat">
                    <fbt desc="Column header for catalog category in the stats popularity table">
                      Category
                    </fbt>
                  </th>
                  <th scope="col" className="num">
                    <SortButton
                      label={String(
                        fbs(
                          "7d installs",
                          "Column header for completed first-time installs in the last 7 days. 7d means seven days.",
                        ),
                      )}
                      column="installs7d"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col" className="num">
                    <SortButton
                      label={String(
                        fbs(
                          "7d updates",
                          "Column header for completed updates in the last 7 days. 7d means seven days.",
                        ),
                      )}
                      column="updates7d"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col" className="num col-fail">
                    <SortButton
                      label={String(
                        fbs(
                          "Failed · 7d",
                          "Column header for failed installs in the last 7 days. The middle dot separates Failed from the 7d window.",
                        ),
                      )}
                      column="failures7d"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col" className="num">
                    <SortButton
                      label={String(
                        fbs(
                          "All time",
                          "Column header for all-time completed downloads in the stats popularity table",
                        ),
                      )}
                      column="allTime"
                      activeKey={sortKey}
                      dir={sortDir}
                      onSort={handleSort}
                    />
                  </th>
                  <th scope="col" className="col-toggle">
                    <span className="ts-sr-only">
                      <fbt desc="Screen-reader heading for the expand/collapse column in the stats popularity table">
                        Details
                      </fbt>
                    </span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {filteredRows.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="muted">
                      <fbt desc="Empty state in the stats popularity table when search or category filters match no apps">
                        No matching apps found.
                      </fbt>
                    </td>
                  </tr>
                ) : (
                  filteredRows.map((row) => {
                    const isExpanded = expandedPackage === row.packageName;
                    const pct =
                      row.allTime > 0
                        ? Math.max(
                            4,
                            Math.round((row.allTime / maxAllTime) * 100),
                          )
                        : 0;

                    return (
                      <Fragment key={row.packageName}>
                        <tr
                          className={`ts-web__row${
                            isExpanded ? " is-expanded" : ""
                          }`}
                        >
                          <td className="rank">#{row.rank}</td>
                          <td>
                            <button
                              type="button"
                              className="ts-web__app-btn"
                              aria-expanded={isExpanded}
                              onClick={() =>
                                setExpandedPackage((prev) =>
                                  prev === row.packageName
                                    ? null
                                    : row.packageName,
                                )
                              }
                            >
                              <MiniTile row={row} />
                              <span className="ts-web__app-meta">
                                <span className="ts-web__app-name">
                                  {row.name}
                                  {!row.isWarm ? (
                                    <span className="ts-stats-badge ts-stats-badge--seeded">
                                      <fbt desc="Badge on a stats table row for a newly seeded app that does not yet have a warm ranking (under 14 days or 25 installs)">
                                        New
                                      </fbt>
                                    </span>
                                  ) : null}
                                </span>
                                <span className="ts-web__app-cat-inline">
                                  {row.categoryName}
                                </span>
                              </span>
                            </button>
                          </td>
                          <td className="col-cat muted">{row.categoryName}</td>
                          <td className="num">
                            {formatStatCount(row.installs7d)}
                          </td>
                          <td className="num">
                            {formatStatCount(row.updates7d)}
                          </td>
                          <td
                            className={`num col-fail${
                              row.failures7d > 0 ? " is-warn" : " muted"
                            }`}
                          >
                            {formatStatCount(row.failures7d)}
                          </td>
                          <td className="num">
                            <span className="ts-web__bar" aria-hidden="true">
                              {pct > 0 ? (
                                <span style={{ width: `${pct}%` }} />
                              ) : null}
                            </span>
                            {formatStatCount(row.allTime)}
                          </td>
                          <td className="col-toggle">
                            <button
                              type="button"
                              className={`ts-web__chevron${
                                isExpanded ? " is-open" : ""
                              }`}
                              aria-label={
                                isExpanded
                                  ? fbs(
                                      "Collapse " +
                                        fbs.param("appName", row.name),
                                      "Accessibility label to collapse an expanded stats app row. {appName} is the app display name and should not be translated.",
                                    )
                                  : fbs(
                                      "Expand " +
                                        fbs.param("appName", row.name),
                                      "Accessibility label to expand a stats app row. {appName} is the app display name and should not be translated.",
                                    )
                              }
                              aria-expanded={isExpanded}
                              onClick={() =>
                                setExpandedPackage((prev) =>
                                  prev === row.packageName
                                    ? null
                                    : row.packageName,
                                )
                              }
                            >
                              <svg
                                width="12"
                                height="12"
                                viewBox="0 0 12 12"
                                aria-hidden="true"
                              >
                                <path
                                  d="M2.5 4.25L6 7.75L9.5 4.25"
                                  fill="none"
                                  stroke="currentColor"
                                  strokeWidth="1.8"
                                  strokeLinecap="round"
                                  strokeLinejoin="round"
                                />
                              </svg>
                            </button>
                          </td>
                        </tr>

                        {isExpanded ? (
                          <tr className="ts-web__detail-row">
                            <td colSpan={8}>
                              <AppRowDetail document={doc} row={row} />
                            </td>
                          </tr>
                        ) : null}
                      </Fragment>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </section>

        <InstallFailuresCard document={doc} />

        <RawDatasetExplorer document={doc} />
      </div>
    </SitePageShell>
  );
}

function MiniTile({ row }: { row: StatsAppRow }) {
  return (
    <span
      className="ts-tile ts-web__tile"
      style={{ background: formatTileBackground(row.tile) }}
      aria-hidden="true"
    >
      <span className="ts-tile__clip">
        <img
          className="ts-tile__art"
          src={row.tile.iconUrl}
          alt=""
          loading="lazy"
          style={{ transform: `scale(${row.tile.iconScale})` }}
        />
      </span>
    </span>
  );
}

function SortButton({
  label,
  column,
  activeKey,
  dir,
  onSort,
}: {
  label: string;
  column: SortKey;
  activeKey: SortKey;
  dir: SortDir;
  onSort: (key: SortKey) => void;
}) {
  const isActive = activeKey === column;
  return (
    <button
      type="button"
      className={`ts-web__sort-btn${isActive ? " is-active" : ""}`}
      onClick={() => onSort(column)}
    >
      {label}
      {isActive ? (
        <span aria-hidden="true">{dir === "asc" ? "↑" : "↓"}</span>
      ) : null}
    </button>
  );
}

function AppRowDetail({
  document: doc,
  row,
}: {
  document: StatsDocument;
  row: StatsAppRow;
}) {
  const weightedDemand7d = computeWeightedDemand7d(row);

  return (
    <div className="ts-stats-drawer">
      <div className="ts-stats-drawer__top">
        <dl className="ts-stats-drawer__facts">
          <div>
            <dt>
              <fbt desc="Label for the Android package name in an expanded stats app row">
                Package ID
              </fbt>
            </dt>
            <dd className="mono">{row.packageName}</dd>
          </div>
          <div>
            <dt>
              <fbt desc="Label for whether the app is in the warm ranking set or still seeded as new">
                Ranking state
              </fbt>
            </dt>
            <dd>
              {row.isWarm ? (
                <fbt desc="Warm ranking state in an expanded stats app row. {rank} is the global popularity rank number. Warm means the app has enough history to rank normally.">
                  Warm · global #
                  <fbt:param name="rank">{row.rank}</fbt:param>
                </fbt>
              ) : (
                <fbt desc="Seeded ranking state for a new app. <14d means fewer than 14 days. <25 installs is the warmth threshold. Keep the inequalities as numeric thresholds.">
                  Seeded · new app (&lt;14d or &lt;25 installs)
                </fbt>
              )}
            </dd>
          </div>
          <div>
            <dt>
              <fbt desc="Label for 7-day weighted demand in an expanded stats app row. 7d means seven days. Weighted demand counts installs plus a fraction of updates.">
                7d weighted demand
              </fbt>
            </dt>
            <dd className="mono">
              <fbt desc="Weighted demand value. {demand} is the numeric score. 'ins + 0.25×upd' is the formula (installs plus 0.25 times updates) and should stay recognizable to technical readers.">
                <fbt:param name="demand">
                  {weightedDemand7d.toLocaleString("en-US")}
                </fbt:param>{" "}
                (ins + 0.25×upd)
              </fbt>
            </dd>
          </div>
          <div>
            <dt>
              <fbt desc="Label for failed installs in the last 7 days versus all time in an expanded stats app row">
                Failed installs · 7d / all
              </fbt>
            </dt>
            <dd className="mono">
              {formatStatCount(row.failures7d)} /{" "}
              {formatStatCount(row.failuresAllTime)}
            </dd>
          </div>
        </dl>

        <AppWeeklySparkChart
          document={doc}
          packageName={row.packageName}
          appName={row.name}
        />
      </div>

      <div className="ts-stats-drawer__variants">
        <p className="ts-stats-drawer__label">
          <fbt desc="Heading above the per-variant downloads table in an expanded stats app row. APK is the Android package format. UTC weeks are Monday-based. completions.sha256 is a database column name and must not be translated.">
            Versions &amp; APK variants (last 12 UTC weeks · joined from{" "}
            <fbt:param name="joinColumn">
              <code>completions.sha256</code>
            </fbt:param>
            )
          </fbt>
        </p>
        {row.variants.length === 0 ? (
          <p className="ts-stats-raw__empty">
            <fbt desc="Empty state when an expanded stats app row has no published APK variants. Keep APK unchanged.">
              No published APK variants.
            </fbt>
          </p>
        ) : (
          <div className="ts-stats-drawer__table-wrap">
            <table className="ts-stats-subtable">
              <thead>
                <tr>
                  <th scope="col">
                    <fbt desc="Column header for app version name in the variant downloads table">
                      Version
                    </fbt>
                  </th>
                  <th scope="col">
                    <fbt desc="Column header for APK variant label and CPU ABI (e.g. arm64-v8a). Keep ABI as the Android ABI abbreviation.">
                      Variant / ABI
                    </fbt>
                  </th>
                  <th scope="col">
                    <fbt desc="Column header for the APK SHA-256 checksum. Keep APK and SHA-256 unchanged.">
                      APK SHA-256
                    </fbt>
                  </th>
                  <th scope="col" className="num">
                    <fbt desc="Column header for first-time install counts in the variant downloads table">
                      Installs
                    </fbt>
                  </th>
                  <th scope="col" className="num">
                    <fbt desc="Column header for update counts in the variant downloads table">
                      Updates
                    </fbt>
                  </th>
                  <th scope="col" className="num">
                    <fbt desc="Column header for downloads with unknown/direct intent (not classified as install or update)">
                      Direct
                    </fbt>
                  </th>
                  <th scope="col" className="num">
                    <fbt desc="Column header for total downloads across all intents in the variant table">
                      Total
                    </fbt>
                  </th>
                </tr>
              </thead>
              <tbody>
                {row.variants.map((variant) => (
                  <tr key={variant.sha256}>
                    <td>
                      <span className="mono">{variant.versionName}</span>
                      {variant.versionCode !== null ? (
                        <span className="muted"> ({variant.versionCode})</span>
                      ) : null}{" "}
                      <span
                        className={`ts-stats-badge${
                          variant.current ? " ts-stats-badge--current" : ""
                        }`}
                      >
                        {variant.current ? (
                          <fbt desc="Badge on the APK variant that is currently published">
                            Current
                          </fbt>
                        ) : (
                          <fbt desc="Badge on an older APK variant that has been replaced by a newer published build">
                            Superseded
                          </fbt>
                        )}
                      </span>
                    </td>
                    <td>
                      {variant.label ? (
                        <strong>{variant.label} · </strong>
                      ) : null}
                      <span className="muted">
                        {variant.abis.length > 0
                          ? variant.abis.join(", ")
                          : String(
                              fbs(
                                "universal",
                                "ABI label when an APK is not limited to a specific CPU architecture",
                              ),
                            )}{" "}
                        · {formatBytes(variant.sizeBytes)}
                      </span>
                    </td>
                    <td className="mono muted" title={variant.sha256}>
                      {variant.sha256.slice(0, 12)}…
                    </td>
                    <td className="num">{formatStatCount(variant.installs)}</td>
                    <td className="num">{formatStatCount(variant.updates)}</td>
                    <td className="num muted">
                      {formatStatCount(variant.unknown)}
                    </td>
                    <td className="num">{formatStatCount(variant.total)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <AppFailuresTable
        document={doc}
        packageName={row.packageName}
        appName={row.name}
      />
    </div>
  );
}

function compareRows(a: StatsAppRow, b: StatsAppRow, key: SortKey): number {
  switch (key) {
    case "rank":
      return a.rank - b.rank;
    case "name":
      return a.name.localeCompare(b.name);
    case "installs7d":
      return a.installs7d - b.installs7d;
    case "updates7d":
      return a.updates7d - b.updates7d;
    case "failures7d":
      return a.failures7d - b.failures7d;
    case "allTime":
      return a.allTime - b.allTime;
    default:
      return assertNever(key);
  }
}

function assertNever(value: never): never {
  throw new Error(`Unexpected sort key: ${String(value)}`);
}
