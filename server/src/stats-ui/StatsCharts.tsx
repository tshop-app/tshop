import type { StatsDocument } from "@tshop/shared/stats";
import type { CategoryId } from "@tshop/shared/types";
import { fbs } from "fbtee";
import { useState } from "react";
import { localizedFailureFamilyLabel } from "./failureCopy";
import {
  aggregateWeeklyFailures,
  aggregateWeeklySeries,
  formatShortWeek,
} from "./statsAggregates";
import type {
  WeeklyAggregatePoint,
  WeeklyFailureAggregatePoint,
} from "./statsAggregates";

const CHART_WIDTH = 680;
const CHART_HEIGHT = 176;
const PLOT_TOP = 16;
const PLOT_BOTTOM = 148;
const PLOT_LEFT = 42;
const PLOT_RIGHT = 668;
const PLOT_HEIGHT = PLOT_BOTTOM - PLOT_TOP;
const PLOT_WIDTH = PLOT_RIGHT - PLOT_LEFT;

const SPARK_WIDTH = 280;
const SPARK_HEIGHT = 76;
const SPARK_TOP = 6;
const SPARK_BOTTOM = 60;
const SPARK_LEFT = 4;
const SPARK_RIGHT = 276;

export type WeeklyChartMode = "downloads" | "failures";

export interface WeeklyActivityChartProps {
  document: StatsDocument;
  categoryFilter: CategoryId | "all";
  onCategoryFilterChange?: (next: CategoryId | "all") => void;
  defaultMode?: WeeklyChartMode;
}

export interface AppWeeklySparkChartProps {
  document: StatsDocument;
  packageName: string;
  appName: string;
}

export interface IntentSplitBarProps {
  installs: number;
  updates: number;
}

export function WeeklyActivityChart({
  document: doc,
  categoryFilter,
  onCategoryFilterChange,
  defaultMode = "downloads",
}: WeeklyActivityChartProps) {
  const [chartMode, setChartMode] = useState<WeeklyChartMode>(defaultMode);
  const [activeIndex, setActiveIndex] = useState<number | null>(null);

  const downloadPoints = aggregateWeeklySeries(doc, categoryFilter);
  const failurePoints = aggregateWeeklyFailures(doc, categoryFilter);
  const hasCategories = doc.categories.length > 0;

  return (
    <section
      className="ts-card ts-stats-chart-card"
      aria-label={
        chartMode === "downloads"
          ? fbs(
              "Weekly completed downloads",
              "Accessibility label for the weekly downloads stacked bar chart on the stats dashboard",
            )
          : fbs(
              "Weekly failed installs",
              "Accessibility label for the weekly failed-installs stacked bar chart on the stats dashboard",
            )
      }
    >
      <div className="ts-stats-card-head">
        <div>
          <h3>
            {chartMode === "downloads" ? (
              <fbt desc="Heading of the weekly downloads chart. UTC weeks are Monday-based.">
                Weekly downloads (last 12 UTC weeks)
              </fbt>
            ) : (
              <fbt desc="Heading of the weekly failed-installs chart. UTC weeks are Monday-based.">
                Weekly failed installs (last 12 UTC weeks)
              </fbt>
            )}
          </h3>
          <p className="ts-stats-sub">
            {chartMode === "downloads" ? (
              <fbt desc="Subtitle of the weekly downloads chart. Download intent is install vs update vs unknown/direct.">
                Stacked by download intent across published releases.
              </fbt>
            ) : (
              <fbt desc="Subtitle of the weekly failed-installs chart. Failure reason family is source/user/compat/installer.">
                Stacked by failure reason family from anonymized install-failure
                pings.
              </fbt>
            )}
          </p>
        </div>

        <div className="ts-stats-chart-controls">
          <div
            className="ts-stats-pills"
            role="tablist"
            aria-label={fbs(
              "Chart metric",
              "Accessibility label for the Downloads vs Failed installs tabs on the weekly activity chart",
            )}
          >
            <button
              type="button"
              role="tab"
              aria-selected={chartMode === "downloads"}
              className={`ts-stats-pill${chartMode === "downloads" ? " is-active" : ""}`}
              onClick={() => {
                setChartMode("downloads");
                setActiveIndex(null);
              }}
            >
              <fbt desc="Tab that shows the weekly completed-downloads stacked bar chart">
                Downloads
              </fbt>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={chartMode === "failures"}
              className={`ts-stats-pill${chartMode === "failures" ? " is-active" : ""}`}
              onClick={() => {
                setChartMode("failures");
                setActiveIndex(null);
              }}
            >
              <fbt desc="Tab that shows the weekly failed-installs stacked bar chart">
                Failed installs
              </fbt>
            </button>
          </div>

          {onCategoryFilterChange && hasCategories ? (
            <div
              className="ts-stats-pills"
              role="group"
              aria-label={fbs(
                "Filter chart by category",
                "Accessibility label for the category filter pills on the weekly activity chart",
              )}
            >
              <button
                type="button"
                className={`ts-stats-pill${categoryFilter === "all" ? " is-active" : ""}`}
                onClick={() => onCategoryFilterChange("all")}
              >
                <fbt desc="Category filter pill on the weekly activity chart that includes every catalog category">
                  All
                </fbt>
              </button>
              {doc.categories.map((cat) => (
                <button
                  key={cat.id}
                  type="button"
                  className={`ts-stats-pill${categoryFilter === cat.id ? " is-active" : ""}`}
                  onClick={() => onCategoryFilterChange(cat.id)}
                >
                  {cat.name}
                </button>
              ))}
            </div>
          ) : null}
        </div>
      </div>

      {chartMode === "downloads" ? (
        <DownloadsBarSvg
          points={downloadPoints}
          activeIndex={activeIndex}
          onActiveIndexChange={setActiveIndex}
        />
      ) : (
        <FailuresBarSvg
          points={failurePoints}
          activeIndex={activeIndex}
          onActiveIndexChange={setActiveIndex}
        />
      )}
    </section>
  );
}

export function AppWeeklySparkChart({
  document: doc,
  packageName,
  appName,
}: AppWeeklySparkChartProps) {
  const points = aggregateWeeklySeries(doc, "all", packageName);
  const [hovered, setHovered] = useState<number | null>(null);
  const maxVal = Math.max(0, ...points.map((p) => p.total));
  const active = hovered !== null ? (points[hovered] ?? null) : null;

  if (maxVal === 0) {
    return (
      <div className="ts-stats-spark">
        <div className="ts-stats-spark__head">
          <span className="ts-stats-spark__title">
            <fbt desc="Title of the 12-week downloads sparkline in an expanded stats app row">
              12-week trend
            </fbt>
          </span>
        </div>
        <div className="ts-stats-spark__empty">
          <fbt desc="Empty state of the 12-week sparkline when the app has no weekly downloads yet">
            No weekly downloads recorded yet.
          </fbt>
        </div>
      </div>
    );
  }

  const slotW = (SPARK_RIGHT - SPARK_LEFT) / Math.max(points.length, 1);
  const barW = Math.max(8, Math.min(16, slotW * 0.65));
  const usableH = SPARK_BOTTOM - SPARK_TOP;

  return (
    <div className="ts-stats-spark">
      <div className="ts-stats-spark__head">
        <span className="ts-stats-spark__title">
          <fbt desc="Title of the 12-week downloads sparkline in an expanded stats app row">
            12-week trend
          </fbt>
        </span>
        <span className="ts-stats-spark__readout">
          {active ? (
            <fbt desc="Hover readout on the 12-week sparkline. {weekLabel} is a short week such as Jan 6. {installCount} is first-time installs; {updateCount} is updates. Keep ins and upd as compact abbreviations if the locale has no shorter equivalent.">
              <fbt:param name="weekLabel">
                <b>{formatShortWeek(active.weekStartUtcDay)}</b>
              </fbt:param>
              :{" "}
              <fbt:param name="installCount">
                {active.install.toLocaleString("en-US")}
              </fbt:param>{" "}
              ins ·{" "}
              <fbt:param name="updateCount">
                {active.update.toLocaleString("en-US")}
              </fbt:param>{" "}
              upd
            </fbt>
          ) : (
            <fbt desc="Default sparkline readout showing the peak weekly total. {peakCount} is the highest weekly download count. /wk means per week.">
              Peak{" "}
              <fbt:param name="peakCount">
                {maxVal.toLocaleString("en-US")}
              </fbt:param>
              /wk
            </fbt>
          )}
        </span>
      </div>
      <svg
        className="ts-stats-spark__svg"
        viewBox={`0 0 ${SPARK_WIDTH} ${SPARK_HEIGHT}`}
        role="img"
        aria-label={fbs(
          "Weekly downloads for " + fbs.param("appName", appName),
          "Accessibility label for the 12-week downloads sparkline. {appName} is the app display name and should not be translated.",
        )}
      >
        <line
          x1={SPARK_LEFT}
          x2={SPARK_RIGHT}
          y1={SPARK_BOTTOM}
          y2={SPARK_BOTTOM}
          className="ts-stats-gridline"
        />
        {points.map((pt, idx) => {
          const cx = SPARK_LEFT + idx * slotW + slotW / 2;
          const x = cx - barW / 2;
          const installH = (pt.install / maxVal) * usableH;
          const updateH = (pt.update / maxVal) * usableH;
          const unknownH = (pt.unknown / maxVal) * usableH;
          const yInstall = SPARK_BOTTOM - installH;
          const yUpdate = yInstall - updateH;
          const yUnknown = yUpdate - unknownH;

          return (
            <g
              key={pt.weekStartUtcDay}
              className={`ts-stats-bar-group${hovered === idx ? " is-active" : ""}`}
              onMouseEnter={() => setHovered(idx)}
              onMouseLeave={() => setHovered(null)}
            >
              <rect
                x={SPARK_LEFT + idx * slotW}
                y={SPARK_TOP}
                width={slotW}
                height={usableH}
                className="ts-stats-bar-hit"
              />
              {installH > 0 ? (
                <rect
                  x={x}
                  y={yInstall}
                  width={barW}
                  height={installH}
                  rx={1.5}
                  className="ts-stats-seg ts-stats-seg--install"
                />
              ) : null}
              {updateH > 0 ? (
                <rect
                  x={x}
                  y={yUpdate}
                  width={barW}
                  height={updateH}
                  rx={1.5}
                  className="ts-stats-seg ts-stats-seg--update"
                />
              ) : null}
              {unknownH > 0 ? (
                <rect
                  x={x}
                  y={yUnknown}
                  width={barW}
                  height={unknownH}
                  rx={1.5}
                  className="ts-stats-seg ts-stats-seg--unknown"
                />
              ) : null}
              {idx === 0 || idx === points.length - 1 ? (
                <text
                  x={cx}
                  y={SPARK_HEIGHT - 3}
                  textAnchor={idx === 0 ? "start" : "end"}
                  className="ts-stats-axis"
                >
                  {formatShortWeek(pt.weekStartUtcDay)}
                </text>
              ) : null}
            </g>
          );
        })}
      </svg>
    </div>
  );
}

export function IntentSplitBar({ installs, updates }: IntentSplitBarProps) {
  const total = installs + updates;
  const installPct = total > 0 ? Math.round((installs / total) * 100) : 0;
  const updatePct = total > 0 ? 100 - installPct : 0;

  return (
    <div className="ts-stats-split">
      <div className="ts-stats-split__track" aria-hidden="true">
        {total > 0 ? (
          <>
            <span
              className="ts-stats-split__install"
              style={{ width: `${installPct}%` }}
            />
            <span
              className="ts-stats-split__update"
              style={{ width: `${updatePct}%` }}
            />
          </>
        ) : null}
      </div>
      <div className="ts-stats-split__labels">
        <span>
          <span className="ts-stats-dot ts-stats-dot--install" />
          <fbt desc="Install count under the last-7-days intent split bar. {installCount} is the number of first-time installs.">
            <fbt:param name="installCount">
              {installs.toLocaleString("en-US")}
            </fbt:param>{" "}
            installs
          </fbt>
        </span>
        <span>
          <span className="ts-stats-dot ts-stats-dot--update" />
          <fbt desc="Update count under the last-7-days intent split bar. {updateCount} is the number of updates.">
            <fbt:param name="updateCount">
              {updates.toLocaleString("en-US")}
            </fbt:param>{" "}
            updates
          </fbt>
        </span>
      </div>
    </div>
  );
}

function DownloadsBarSvg({
  points,
  activeIndex,
  onActiveIndexChange,
}: {
  points: ReadonlyArray<WeeklyAggregatePoint>;
  activeIndex: number | null;
  onActiveIndexChange: (next: number | null) => void;
}) {
  const maxTotal = Math.max(0, ...points.map((p) => p.total));
  const yCeiling = niceCeiling(maxTotal);
  const resolvedIndex =
    activeIndex !== null ? activeIndex : Math.max(0, points.length - 1);
  const activePoint = points[resolvedIndex] ?? null;

  return (
    <>
      <div className="ts-stats-chart-meta">
        <div
          className="ts-stats-legend"
          aria-label={fbs(
            "Legend",
            "Accessibility label for the Installs / Updates / Direct legend on the weekly downloads chart",
          )}
        >
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--install" />
            <fbt desc="Legend item for first-time installs on the weekly downloads chart">
              Installs
            </fbt>
          </span>
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--update" />
            <fbt desc="Legend item for updates on the weekly downloads chart">
              Updates
            </fbt>
          </span>
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--unknown" />
            <fbt desc="Legend item for downloads whose intent was not classified as install or update (direct/unknown)">
              Direct / unknown
            </fbt>
          </span>
        </div>

        {activePoint ? (
          <div className="ts-stats-readout" aria-live="polite">
            <strong>
              <fbt desc="Active-week readout prefix on the weekly downloads chart. {weekLabel} is a short week such as Jan 6.">
                Week of{" "}
                <fbt:param name="weekLabel">
                  {formatShortWeek(activePoint.weekStartUtcDay)}
                </fbt:param>
              </fbt>
            </strong>
            <span className="ts-stats-readout__sep">·</span>
            <span>
              <fbt desc="Active-week install count on the weekly downloads chart. {installCount} is first-time installs that week.">
                <fbt:param name="installCount">
                  {activePoint.install.toLocaleString("en-US")}
                </fbt:param>{" "}
                installs
              </fbt>
            </span>
            <span className="ts-stats-readout__sep">·</span>
            <span>
              <fbt desc="Active-week update count on the weekly downloads chart. {updateCount} is updates that week.">
                <fbt:param name="updateCount">
                  {activePoint.update.toLocaleString("en-US")}
                </fbt:param>{" "}
                updates
              </fbt>
            </span>
            {activePoint.unknown > 0 ? (
              <>
                <span className="ts-stats-readout__sep">·</span>
                <span>
                  <fbt desc="Active-week direct/unknown download count on the weekly downloads chart. {directCount} is unclassified downloads that week.">
                    <fbt:param name="directCount">
                      {activePoint.unknown.toLocaleString("en-US")}
                    </fbt:param>{" "}
                    direct
                  </fbt>
                </span>
              </>
            ) : null}
          </div>
        ) : null}
      </div>

      {maxTotal === 0 ? (
        <div className="ts-stats-empty-chart">
          <fbt desc="Empty state of the weekly downloads chart when no completed downloads have been recorded">
            No completed downloads recorded yet.
          </fbt>
        </div>
      ) : (
        <div className="ts-stats-svg-wrap">
          <svg
            className="ts-stats-svg"
            viewBox={`0 0 ${CHART_WIDTH} ${CHART_HEIGHT}`}
            role="img"
            aria-label={fbs(
              "Weekly downloads stacked bar chart",
              "Accessibility label for the SVG weekly downloads stacked bar chart",
            )}
          >
            {[0, 0.5, 1].map((frac) => {
              const y = PLOT_BOTTOM - frac * PLOT_HEIGHT;
              const val = Math.round(frac * yCeiling);
              return (
                <g key={frac}>
                  <line
                    x1={PLOT_LEFT}
                    x2={PLOT_RIGHT}
                    y1={y}
                    y2={y}
                    className="ts-stats-gridline"
                  />
                  <text
                    x={PLOT_LEFT - 6}
                    y={y + 3.5}
                    textAnchor="end"
                    className="ts-stats-axis"
                  >
                    {val.toLocaleString("en-US")}
                  </text>
                </g>
              );
            })}

            {points.map((pt, idx) => {
              const slotW = PLOT_WIDTH / Math.max(points.length, 1);
              const barW = Math.min(34, Math.max(16, slotW * 0.62));
              const cx = PLOT_LEFT + idx * slotW + slotW / 2;
              const x = cx - barW / 2;
              const installH = (pt.install / yCeiling) * PLOT_HEIGHT;
              const updateH = (pt.update / yCeiling) * PLOT_HEIGHT;
              const unknownH = (pt.unknown / yCeiling) * PLOT_HEIGHT;
              const yInstall = PLOT_BOTTOM - installH;
              const yUpdate = yInstall - updateH;
              const yUnknown = yUpdate - unknownH;
              const isActive = resolvedIndex === idx;

              return (
                <g
                  key={pt.weekStartUtcDay}
                  className={`ts-stats-bar-group${isActive ? " is-active" : ""}`}
                  tabIndex={0}
                  role="button"
                  aria-label={fbs(
                    "Week of " +
                      fbs.param("weekStart", pt.weekStartUtcDay) +
                      ": " +
                      fbs.param("installCount", pt.install) +
                      " installs, " +
                      fbs.param("updateCount", pt.update) +
                      " updates, " +
                      fbs.param("directCount", pt.unknown) +
                      " direct",
                    "Accessibility label for one stacked bar in the weekly downloads chart. {weekStart} is an ISO date. {installCount}, {updateCount}, and {directCount} are integers.",
                  )}
                  onMouseEnter={() => onActiveIndexChange(idx)}
                  onFocus={() => onActiveIndexChange(idx)}
                  onMouseLeave={() => onActiveIndexChange(null)}
                >
                  <rect
                    x={PLOT_LEFT + idx * slotW + 2}
                    y={PLOT_TOP}
                    width={slotW - 4}
                    height={PLOT_HEIGHT}
                    rx={6}
                    className="ts-stats-bar-hit"
                  />
                  {installH > 0 ? (
                    <rect
                      x={x}
                      y={yInstall}
                      width={barW}
                      height={installH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--install"
                    />
                  ) : null}
                  {updateH > 0 ? (
                    <rect
                      x={x}
                      y={yUpdate}
                      width={barW}
                      height={updateH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--update"
                    />
                  ) : null}
                  {unknownH > 0 ? (
                    <rect
                      x={x}
                      y={yUnknown}
                      width={barW}
                      height={unknownH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--unknown"
                    />
                  ) : null}
                  <text
                    x={cx}
                    y={PLOT_BOTTOM + 16}
                    textAnchor="middle"
                    className={`ts-stats-axis${isActive ? " is-active" : ""}`}
                  >
                    {formatShortWeek(pt.weekStartUtcDay)}
                  </text>
                </g>
              );
            })}
          </svg>
        </div>
      )}
    </>
  );
}

function FailuresBarSvg({
  points,
  activeIndex,
  onActiveIndexChange,
}: {
  points: ReadonlyArray<WeeklyFailureAggregatePoint>;
  activeIndex: number | null;
  onActiveIndexChange: (next: number | null) => void;
}) {
  const maxTotal = Math.max(0, ...points.map((p) => p.total));
  const yCeiling = niceCeiling(maxTotal);
  const resolvedIndex =
    activeIndex !== null ? activeIndex : Math.max(0, points.length - 1);
  const activePoint = points[resolvedIndex] ?? null;

  return (
    <>
      <div className="ts-stats-chart-meta">
        <div
          className="ts-stats-legend"
          aria-label={fbs(
            "Failure reason families",
            "Accessibility label for the failure-family legend on the weekly failed-installs chart",
          )}
        >
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--fail-source" />
            {localizedFailureFamilyLabel("source")}
          </span>
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--fail-user" />
            {localizedFailureFamilyLabel("user")}
          </span>
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--fail-compat" />
            {localizedFailureFamilyLabel("compat")}
          </span>
          <span className="ts-stats-legend__item">
            <span className="ts-stats-dot ts-stats-dot--fail-installer" />
            {localizedFailureFamilyLabel("installer")}
          </span>
        </div>

        {activePoint ? (
          <div className="ts-stats-readout" aria-live="polite">
            <strong>
              <fbt desc="Active-week readout prefix on the weekly failed-installs chart. {weekLabel} is a short week such as Jan 6.">
                Week of{" "}
                <fbt:param name="weekLabel">
                  {formatShortWeek(activePoint.weekStartUtcDay)}
                </fbt:param>
              </fbt>
            </strong>
            <span className="ts-stats-readout__sep">·</span>
            <span>
              <fbt desc="Active-week total failures on the weekly failed-installs chart. {failureCount} is the number of failures that week.">
                <fbt:param name="failureCount">
                  {activePoint.total.toLocaleString("en-US")}
                </fbt:param>{" "}
                failures
              </fbt>
            </span>
            {activePoint.source > 0 ? (
              <>
                <span className="ts-stats-readout__sep">·</span>
                <span>
                  <fbt desc="Active-week source/conflict failure count. {count} is the number in that family.">
                    <fbt:param name="count">{activePoint.source}</fbt:param>{" "}
                    source
                  </fbt>
                </span>
              </>
            ) : null}
            {activePoint.user > 0 ? (
              <>
                <span className="ts-stats-readout__sep">·</span>
                <span>
                  <fbt desc="Active-week user/permission failure count. {count} is the number in that family.">
                    <fbt:param name="count">{activePoint.user}</fbt:param> user
                  </fbt>
                </span>
              </>
            ) : null}
            {activePoint.compat > 0 ? (
              <>
                <span className="ts-stats-readout__sep">·</span>
                <span>
                  <fbt desc="Active-week compatibility/storage failure count. {count} is the number in that family. Compat is short for compatibility.">
                    <fbt:param name="count">{activePoint.compat}</fbt:param>{" "}
                    compat
                  </fbt>
                </span>
              </>
            ) : null}
            {activePoint.installer > 0 ? (
              <>
                <span className="ts-stats-readout__sep">·</span>
                <span>
                  <fbt desc="Active-week installer/network failure count. {count} is the number in that family.">
                    <fbt:param name="count">{activePoint.installer}</fbt:param>{" "}
                    installer
                  </fbt>
                </span>
              </>
            ) : null}
          </div>
        ) : null}
      </div>

      {maxTotal === 0 ? (
        <div className="ts-stats-empty-chart">
          <fbt desc="Empty state of the weekly failed-installs chart when no failures have been recorded">
            No install failures recorded yet.
          </fbt>
        </div>
      ) : (
        <div className="ts-stats-svg-wrap">
          <svg
            className="ts-stats-svg"
            viewBox={`0 0 ${CHART_WIDTH} ${CHART_HEIGHT}`}
            role="img"
            aria-label={fbs(
              "Weekly failed installs stacked bar chart",
              "Accessibility label for the SVG weekly failed-installs stacked bar chart",
            )}
          >
            {[0, 0.5, 1].map((frac) => {
              const y = PLOT_BOTTOM - frac * PLOT_HEIGHT;
              const val = Math.round(frac * yCeiling);
              return (
                <g key={frac}>
                  <line
                    x1={PLOT_LEFT}
                    x2={PLOT_RIGHT}
                    y1={y}
                    y2={y}
                    className="ts-stats-gridline"
                  />
                  <text
                    x={PLOT_LEFT - 6}
                    y={y + 3.5}
                    textAnchor="end"
                    className="ts-stats-axis"
                  >
                    {val.toLocaleString("en-US")}
                  </text>
                </g>
              );
            })}

            {points.map((pt, idx) => {
              const slotW = PLOT_WIDTH / Math.max(points.length, 1);
              const barW = Math.min(34, Math.max(16, slotW * 0.62));
              const cx = PLOT_LEFT + idx * slotW + slotW / 2;
              const x = cx - barW / 2;
              const sourceH = (pt.source / yCeiling) * PLOT_HEIGHT;
              const userH = (pt.user / yCeiling) * PLOT_HEIGHT;
              const compatH = (pt.compat / yCeiling) * PLOT_HEIGHT;
              const installerH = (pt.installer / yCeiling) * PLOT_HEIGHT;
              const ySource = PLOT_BOTTOM - sourceH;
              const yUser = ySource - userH;
              const yCompat = yUser - compatH;
              const yInstaller = yCompat - installerH;
              const isActive = resolvedIndex === idx;

              return (
                <g
                  key={pt.weekStartUtcDay}
                  className={`ts-stats-bar-group${isActive ? " is-active" : ""}`}
                  tabIndex={0}
                  role="button"
                  aria-label={fbs(
                    "Week of " +
                      fbs.param("weekStart", pt.weekStartUtcDay) +
                      ": " +
                      fbs.param("failureCount", pt.total) +
                      " install failures",
                    "Accessibility label for one stacked bar in the weekly failed-installs chart. {weekStart} is an ISO date. {failureCount} is an integer.",
                  )}
                  onMouseEnter={() => onActiveIndexChange(idx)}
                  onFocus={() => onActiveIndexChange(idx)}
                  onMouseLeave={() => onActiveIndexChange(null)}
                >
                  <rect
                    x={PLOT_LEFT + idx * slotW + 2}
                    y={PLOT_TOP}
                    width={slotW - 4}
                    height={PLOT_HEIGHT}
                    rx={6}
                    className="ts-stats-bar-hit"
                  />
                  {sourceH > 0 ? (
                    <rect
                      x={x}
                      y={ySource}
                      width={barW}
                      height={sourceH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--fail-source"
                    />
                  ) : null}
                  {userH > 0 ? (
                    <rect
                      x={x}
                      y={yUser}
                      width={barW}
                      height={userH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--fail-user"
                    />
                  ) : null}
                  {compatH > 0 ? (
                    <rect
                      x={x}
                      y={yCompat}
                      width={barW}
                      height={compatH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--fail-compat"
                    />
                  ) : null}
                  {installerH > 0 ? (
                    <rect
                      x={x}
                      y={yInstaller}
                      width={barW}
                      height={installerH}
                      rx={3}
                      className="ts-stats-seg ts-stats-seg--fail-installer"
                    />
                  ) : null}
                  <text
                    x={cx}
                    y={PLOT_BOTTOM + 16}
                    textAnchor="middle"
                    className={`ts-stats-axis${isActive ? " is-active" : ""}`}
                  >
                    {formatShortWeek(pt.weekStartUtcDay)}
                  </text>
                </g>
              );
            })}
          </svg>
        </div>
      )}
    </>
  );
}

function niceCeiling(maxVal: number): number {
  if (maxVal <= 10) {
    return 10;
  }
  const magnitude = Math.pow(10, Math.floor(Math.log10(maxVal)));
  const normalized = maxVal / magnitude;
  const steps = [1.2, 1.5, 2, 2.5, 3, 4, 5, 6, 8];
  for (const step of steps) {
    if (normalized <= step) {
      return step * magnitude;
    }
  }
  return 10 * magnitude;
}
