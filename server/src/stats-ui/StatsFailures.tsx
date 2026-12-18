import type { StatsDocument } from "@tshop/shared/stats";
import { classifyFailureReasonFamily } from "@tshop/shared/stats";
import { fbs } from "fbtee";
import { useState } from "react";
import {
  localizedFailureFamilyLabel,
  localizedFailureReasonDescription,
  localizedFailureReasonLabel,
} from "./failureCopy";
import {
  aggregateFailuresByDeviceBuild,
  formatShortWeek,
  formatStatCount,
  getAppFailures,
} from "./statsAggregates";

type FailuresTab = "reasons" | "devices";

export interface InstallFailuresCardProps {
  document: StatsDocument;
  defaultTab?: FailuresTab;
}

export interface AppFailuresTableProps {
  document: StatsDocument;
  packageName: string;
  appName: string;
}

export function InstallFailuresCard({
  document: doc,
  defaultTab = "reasons",
}: InstallFailuresCardProps) {
  const [tab, setTab] = useState<FailuresTab>(defaultTab);
  const reasons = doc.failuresByReason;
  const deviceBuilds = aggregateFailuresByDeviceBuild(doc);

  const maxReasonAllTime = Math.max(1, ...reasons.map((r) => r.allTime));
  const maxDeviceTotal = Math.max(1, ...deviceBuilds.map((d) => d.total));
  const hasAnyFailures =
    reasons.length > 0 ||
    doc.totals.failuresAllTime > 0 ||
    doc.failureWeeklySeries.length > 0;

  return (
    <section
      id="stats-failed-installs"
      className="ts-card ts-stats-failures"
      aria-label={fbs(
        "Install failures",
        "Accessibility label for the failed-installs card on the public stats dashboard",
      )}
    >
      <div className="ts-stats-card-head">
        <div>
          <h3>
            <fbt desc="Heading of the failed-installs card on the stats dashboard">
              Failed installs
            </fbt>
          </h3>
          <p className="ts-stats-sub">
            <fbt desc="Subtitle of the failed-installs card. The code token is the analytics API path and must not be translated. Keep Android unchanged.">
              Anonymized install-failure pings from{" "}
              <fbt:param name="endpoint">
                <code>POST /analytics/install-failure</code>
              </fbt:param>
              , grouped by failure reason, Android OS version, and coarse build
              info.
            </fbt>
          </p>
        </div>

        <div
          className="ts-stats-pills"
          role="tablist"
          aria-label={fbs(
            "Failure breakdown",
            "Accessibility label for the By reason / By Android & build tabs on the failed-installs card",
          )}
        >
          <button
            type="button"
            role="tab"
            aria-selected={tab === "reasons"}
            className={`ts-stats-pill${tab === "reasons" ? " is-active" : ""}`}
            onClick={() => setTab("reasons")}
          >
            <fbt desc="Tab that groups failed installs by failure reason. {reasonCount} is how many distinct reasons are listed.">
              By reason (
              <fbt:param name="reasonCount">{reasons.length}</fbt:param>)
            </fbt>
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === "devices"}
            className={`ts-stats-pill${tab === "devices" ? " is-active" : ""}`}
            onClick={() => setTab("devices")}
          >
            <fbt desc="Tab that groups failed installs by Android OS version and coarse device build. Keep Android unchanged. {buildCount} is how many rows are listed.">
              By Android &amp; build (
              <fbt:param name="buildCount">{deviceBuilds.length}</fbt:param>)
            </fbt>
          </button>
        </div>
      </div>

      {!hasAnyFailures ? (
        <p className="ts-stats-raw__empty">
          <fbt desc="Empty state on the failed-installs card when no install-failure pings have been recorded">
            No failed installs have been recorded yet.
          </fbt>
        </p>
      ) : (
        <>
          <div className="ts-stats-failures__summary">
            <span className="ts-chip ts-chip--warn">
              <fbt desc="Chip showing failed installs in the last 7 days. {count} is the number. 7d means seven days.">
                <fbt:param name="count">
                  {doc.totals.failuresLast7Days.toLocaleString("en-US")}
                </fbt:param>{" "}
                · 7d
              </fbt>
            </span>
            <span className="ts-chip">
              <fbt desc="Chip showing failed installs across all time. {count} is the number.">
                <fbt:param name="count">
                  {doc.totals.failuresAllTime.toLocaleString("en-US")}
                </fbt:param>{" "}
                · all time
              </fbt>
            </span>
          </div>

          {tab === "reasons" ? (
            <div className="ts-web__table-scroll">
              <table className="ts-stats-fail-table">
                <thead>
                  <tr>
                    <th scope="col">
                      <fbt desc="Column header for the human-readable install-failure reason">
                        Failure reason
                      </fbt>
                    </th>
                    <th scope="col" className="col-family">
                      <fbt desc="Column header for the failure-reason family (source/user/compat/installer)">
                        Category
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for counts in the last 7 days. 7d means seven days.">
                        7d
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for all-time failure counts">
                        All time
                      </fbt>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {reasons.map((row) => {
                    const family = classifyFailureReasonFamily(row.reason);
                    const pct =
                      row.allTime > 0
                        ? Math.max(
                            4,
                            Math.round((row.allTime / maxReasonAllTime) * 100),
                          )
                        : 0;

                    return (
                      <tr key={row.reason}>
                        <td>
                          <div className="ts-stats-reason-cell">
                            <div className="ts-stats-reason-title">
                              <span
                                className={`ts-stats-dot ts-stats-dot--fail-${family}`}
                              />
                              <strong>
                                {localizedFailureReasonLabel(row.reason)}
                              </strong>
                              <code className="ts-stats-reason-code">
                                {row.reason}
                              </code>
                            </div>
                            <span className="ts-stats-reason-desc">
                              {localizedFailureReasonDescription(row.reason)}
                            </span>
                          </div>
                        </td>
                        <td className="col-family">
                          <span className="ts-stats-badge">
                            {localizedFailureFamilyLabel(family)}
                          </span>
                        </td>
                        <td
                          className={`num${
                            row.last7Days > 0 ? " is-warn" : " muted"
                          }`}
                        >
                          {formatStatCount(row.last7Days)}
                        </td>
                        <td className="num">
                          <span className="ts-web__bar" aria-hidden="true">
                            {pct > 0 ? (
                              <span
                                className={`ts-web__bar-fill--fail-${family}`}
                                style={{ width: `${pct}%` }}
                              />
                            ) : null}
                          </span>
                          {formatStatCount(row.allTime)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          ) : (
            <div className="ts-web__table-scroll">
              <table className="ts-stats-fail-table">
                <thead>
                  <tr>
                    <th scope="col">
                      <fbt desc="Column header for Android OS version in the device/build failures table. Keep Android unchanged.">
                        Android OS
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for coarse device or build fingerprint in the failures table">
                        Coarse device / build
                      </fbt>
                    </th>
                    <th scope="col" className="col-family">
                      <fbt desc="Column header for the most common failure reason on that Android build">
                        Top reason
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for failure counts in the device/build table">
                        Failures
                      </fbt>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {deviceBuilds.map((row) => {
                    const family = classifyFailureReasonFamily(row.topReason);
                    const pct =
                      row.total > 0
                        ? Math.max(
                            4,
                            Math.round((row.total / maxDeviceTotal) * 100),
                          )
                        : 0;
                    const key = `${row.sdkInt}|${row.androidRelease}|${row.buildInfo}`;

                    return (
                      <tr key={key}>
                        <td>
                          <span className="ts-stats-os-pill">
                            <fbt desc="Android OS pill showing release name and API level. {androidRelease} is a version such as 14. {apiLevel} is the numeric SDK integer. Keep Android and API unchanged.">
                              Android{" "}
                              <fbt:param name="androidRelease">
                                {row.androidRelease}
                              </fbt:param>{" "}
                              · API{" "}
                              <fbt:param name="apiLevel">
                                {row.sdkInt}
                              </fbt:param>
                            </fbt>
                          </span>
                        </td>
                        <td>
                          {row.buildInfo ||
                            String(
                              fbs(
                                "Unknown build",
                                "Fallback when a failed-install row has no coarse device/build string",
                              ),
                            )}
                        </td>
                        <td className="col-family">
                          <span className="ts-stats-reason-inline">
                            <span
                              className={`ts-stats-dot ts-stats-dot--fail-${family}`}
                            />
                            {localizedFailureReasonLabel(row.topReason)}
                          </span>
                        </td>
                        <td className="num">
                          <span className="ts-web__bar" aria-hidden="true">
                            {pct > 0 ? (
                              <span
                                className={`ts-web__bar-fill--fail-${family}`}
                                style={{ width: `${pct}%` }}
                              />
                            ) : null}
                          </span>
                          {row.total.toLocaleString("en-US")}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </section>
  );
}

export function AppFailuresTable({
  document: doc,
  packageName,
  appName,
}: AppFailuresTableProps) {
  const rows = getAppFailures(doc, packageName);
  if (rows.length === 0) {
    return null;
  }

  return (
    <div className="ts-stats-drawer__failures">
      <p className="ts-stats-drawer__label">
        <fbt desc="Heading above the per-app install-failures table in an expanded stats row. {appName} is the app display name and should not be translated. Keep Android unchanged. UTC week is Monday-based.">
          Install failures for <fbt:param name="appName">{appName}</fbt:param>{" "}
          (grouped by UTC week, reason, Android OS, and build)
        </fbt>
      </p>
      <div className="ts-stats-drawer__table-wrap">
        <table className="ts-stats-subtable">
          <thead>
            <tr>
              <th scope="col">
                <fbt desc="Column header for UTC week in the per-app failures table">
                  Week
                </fbt>
              </th>
              <th scope="col">
                <fbt desc="Column header for app version in the per-app failures table">
                  Version
                </fbt>
              </th>
              <th scope="col">
                <fbt desc="Column header for download intent (install/update/unknown) in the per-app failures table. Intent is a technical field name and may stay English if that is clearer.">
                  Intent
                </fbt>
              </th>
              <th scope="col">
                <fbt desc="Column header for failure reason in the per-app failures table">
                  Reason
                </fbt>
              </th>
              <th scope="col">
                <fbt desc="Column header for Android OS version and build in the per-app failures table. Keep Android unchanged.">
                  Android / build
                </fbt>
              </th>
              <th scope="col" className="num">
                <fbt desc="Column header for how many times this failure bucket occurred">
                  Count
                </fbt>
              </th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => {
              const family = classifyFailureReasonFamily(row.reason);
              const key = [
                row.weekStartUtcDay,
                row.variantSha256,
                row.intent,
                row.reason,
                row.sdkInt,
                row.buildInfo,
              ].join("|");

              return (
                <tr key={key}>
                  <td className="mono">
                    {formatShortWeek(row.weekStartUtcDay)}
                  </td>
                  <td className="mono">{row.versionName || "-"}</td>
                  <td>{row.intent}</td>
                  <td>
                    <span className="ts-stats-reason-inline">
                      <span
                        className={`ts-stats-dot ts-stats-dot--fail-${family}`}
                      />
                      {localizedFailureReasonLabel(row.reason)}
                    </span>
                  </td>
                  <td>
                    <span className="ts-stats-os-pill">
                      <fbt desc="Android OS pill showing release name and API level. {androidRelease} is a version such as 14. {apiLevel} is the numeric SDK integer. Keep Android and API unchanged.">
                        Android{" "}
                        <fbt:param name="androidRelease">
                          {row.androidRelease}
                        </fbt:param>{" "}
                        · API{" "}
                        <fbt:param name="apiLevel">{row.sdkInt}</fbt:param>
                      </fbt>
                    </span>{" "}
                    <span className="muted">{row.buildInfo}</span>
                  </td>
                  <td className="num is-warn">{formatStatCount(row.count)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}
