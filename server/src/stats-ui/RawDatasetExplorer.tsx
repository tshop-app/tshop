import type { StatsDocument } from "@tshop/shared/stats";
import { fbs } from "fbtee";
import { useMemo, useState } from "react";
import { localizedFailureReasonLabel } from "./failureCopy";
import { formatStatCount } from "./statsAggregates";

const MAX_PREVIEW_ROWS = 40;
const MAX_JSON_PREVIEW_LINES = 80;

type ExplorerTab = "completions" | "failures" | "json";

export interface RawDatasetExplorerProps {
  document: StatsDocument;
  defaultTab?: ExplorerTab;
}

export function RawDatasetExplorer({
  document: doc,
  defaultTab = "completions",
}: RawDatasetExplorerProps) {
  const [tab, setTab] = useState<ExplorerTab>(defaultTab);
  const [copied, setCopied] = useState(false);

  const nameByPackage = useMemo(() => {
    const map = new Map<string, string>();
    for (const row of doc.rows) {
      map.set(row.packageName, row.name);
    }
    return map;
  }, [doc.rows]);

  const jsonString = useMemo(
    () => (tab === "json" ? JSON.stringify(doc, null, 2) : null),
    [doc, tab],
  );

  const jsonPreview = useMemo(() => {
    if (jsonString === null) {
      return "";
    }
    const lines = jsonString.split("\n");
    if (lines.length <= MAX_JSON_PREVIEW_LINES) {
      return jsonString;
    }
    const moreLines = String(
      fbs(
        "// … " +
          fbs.param(
            "hiddenLineCount",
            (lines.length - MAX_JSON_PREVIEW_LINES).toLocaleString("en-US"),
          ) +
          " more lines in /stats/stats.json",
        "Truncation comment appended to the stats.json preview. Keep /stats/stats.json as the URL path. {hiddenLineCount} is how many lines were omitted.",
      ),
    );
    return `${lines.slice(0, MAX_JSON_PREVIEW_LINES).join("\n")}\n  ${moreLines}`;
  }, [jsonString]);

  const handleCopy = () => {
    const fullJson = jsonString ?? JSON.stringify(doc, null, 2);
    if (typeof navigator !== "undefined" && navigator.clipboard) {
      void navigator.clipboard.writeText(fullJson).then(() => {
        setCopied(true);
        window.setTimeout(() => setCopied(false), 1800);
      });
    }
  };

  const shownCompletions = doc.weeklySeries.slice(0, MAX_PREVIEW_ROWS);
  const shownFailures = doc.failureWeeklySeries.slice(0, MAX_PREVIEW_ROWS);

  return (
    <section
      className="ts-card ts-stats-raw"
      aria-label={fbs(
        "Raw weekly dataset and JSON",
        "Accessibility label for the raw weekly dataset explorer card on the stats dashboard. JSON is the file format.",
      )}
    >
      <div className="ts-stats-card-head">
        <div>
          <h3>
            <fbt desc="Heading of the raw weekly dataset explorer. Keep stats.json as the filename.">
              Raw weekly dataset &amp; stats.json
            </fbt>
          </h3>
          <p className="ts-stats-sub">
            <fbt desc="Subtitle of the raw dataset explorer. The code token is the public JSON URL and must not be translated. JSON is the file format.">
              The same machine-readable JSON published at{" "}
              <fbt:param name="jsonPath">
                <code>/stats/stats.json</code>
              </fbt:param>{" "}
              (refreshed every 6 hours).
            </fbt>
          </p>
        </div>

        <div className="ts-stats-raw__actions">
          <div
            className="ts-stats-pills"
            role="tablist"
            aria-label={fbs(
              "Dataset view",
              "Accessibility label for Completions / Failed installs / stats.json tabs in the raw dataset explorer",
            )}
          >
            <button
              type="button"
              role="tab"
              aria-selected={tab === "completions"}
              className={`ts-stats-pill${tab === "completions" ? " is-active" : ""}`}
              onClick={() => setTab("completions")}
            >
              <fbt desc="Tab showing weekly download-completion buckets. {rowCount} is how many weekly rows exist.">
                Completions (
                <fbt:param name="rowCount">{doc.weeklySeries.length}</fbt:param>
                )
              </fbt>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === "failures"}
              className={`ts-stats-pill${tab === "failures" ? " is-active" : ""}`}
              onClick={() => setTab("failures")}
            >
              <fbt desc="Tab showing weekly install-failure buckets. {rowCount} is how many weekly failure rows exist.">
                Failed installs (
                <fbt:param name="rowCount">
                  {doc.failureWeeklySeries.length}
                </fbt:param>
                )
              </fbt>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === "json"}
              className={`ts-stats-pill${tab === "json" ? " is-active" : ""}`}
              onClick={() => setTab("json")}
            >
              <fbt desc="Tab that previews the raw stats.json document. Keep stats.json as the filename.">
                stats.json
              </fbt>
            </button>
          </div>

          <a
            className="ts-stats-action-btn"
            href="/stats/stats.json"
            download="stats.json"
          >
            <fbt desc="Button that downloads the full stats.json file. Keep JSON as the format name. The down arrow indicates download.">
              Download JSON ↓
            </fbt>
          </a>
        </div>
      </div>

      {tab === "completions" ? (
        shownCompletions.length === 0 ? (
          <p className="ts-stats-raw__empty">
            <fbt desc="Empty state when the completions tab has no weekly download buckets yet">
              No weekly completion buckets recorded yet.
            </fbt>
          </p>
        ) : (
          <>
            <div className="ts-stats-raw__table-wrap">
              <table className="ts-stats-subtable">
                <thead>
                  <tr>
                    <th scope="col">
                      <fbt desc="Column header for the UTC Monday that starts the weekly bucket">
                        Week (UTC Mon)
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for the app name in the raw completions table">
                        App
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for the app version in the raw completions table">
                        Version
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for the APK SHA-256 checksum. Keep APK and SHA-256 unchanged.">
                        APK SHA-256
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for first-time install counts in the raw completions table">
                        Install
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for update counts in the raw completions table">
                        Update
                      </fbt>
                    </th>
                    <th scope="col" className="num">
                      <fbt desc="Column header for downloads whose intent was not classified as install or update">
                        Unknown
                      </fbt>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {shownCompletions.map((row) => (
                    <tr
                      key={`${row.weekStartUtcDay}|${row.packageName}|${row.variantSha256}`}
                    >
                      <td className="mono">{row.weekStartUtcDay}</td>
                      <td>
                        {nameByPackage.get(row.packageName) ?? row.packageName}
                      </td>
                      <td className="mono">
                        {row.versionName}
                        {row.versionCode !== null ? (
                          <span className="muted"> ({row.versionCode})</span>
                        ) : null}
                      </td>
                      <td className="mono muted" title={row.variantSha256}>
                        {row.variantSha256.slice(0, 12)}…
                      </td>
                      <td className="num">{formatStatCount(row.install)}</td>
                      <td className="num">{formatStatCount(row.update)}</td>
                      <td className="num muted">
                        {formatStatCount(row.unknown)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {doc.weeklySeries.length > MAX_PREVIEW_ROWS ? (
              <p className="ts-stats-raw__foot">
                <fbt desc="Footer under the completions preview table. {shownCount} is how many rows are visible; {totalCount} is the full series length. Keep stats.json as the filename.">
                  Showing newest{" "}
                  <fbt:param name="shownCount">{MAX_PREVIEW_ROWS}</fbt:param> of{" "}
                  <fbt:param name="totalCount">
                    {doc.weeklySeries.length.toLocaleString("en-US")}
                  </fbt:param>{" "}
                  weekly buckets. Download{" "}
                  <fbt:param name="jsonFile">
                    <code>stats.json</code>
                  </fbt:param>{" "}
                  for the complete series.
                </fbt>
              </p>
            ) : null}
          </>
        )
      ) : tab === "failures" ? (
        shownFailures.length === 0 ? (
          <p className="ts-stats-raw__empty">
            <fbt desc="Empty state when the failed-installs tab has no weekly failure buckets yet">
              No install-failure buckets recorded yet.
            </fbt>
          </p>
        ) : (
          <>
            <div className="ts-stats-raw__table-wrap">
              <table className="ts-stats-subtable">
                <thead>
                  <tr>
                    <th scope="col">
                      <fbt desc="Column header for the UTC Monday that starts the weekly failure bucket">
                        Week (UTC Mon)
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for the app name in the raw failures table">
                        App
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for the failure reason in the raw failures table">
                        Reason
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for download intent in the raw failures table">
                        Intent
                      </fbt>
                    </th>
                    <th scope="col">
                      <fbt desc="Column header for Android OS version and build in the raw failures table. Keep Android unchanged.">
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
                  {shownFailures.map((row) => (
                    <tr
                      key={[
                        row.weekStartUtcDay,
                        row.packageName,
                        row.variantSha256,
                        row.intent,
                        row.reason,
                        row.sdkInt,
                        row.buildInfo,
                      ].join("|")}
                    >
                      <td className="mono">{row.weekStartUtcDay}</td>
                      <td>
                        {nameByPackage.get(row.packageName) ?? row.packageName}
                      </td>
                      <td>
                        {localizedFailureReasonLabel(row.reason)}{" "}
                        <code className="ts-stats-reason-code">
                          {row.reason}
                        </code>
                      </td>
                      <td>{row.intent}</td>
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
                      <td className="num is-warn">
                        {formatStatCount(row.count)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {doc.failureWeeklySeries.length > MAX_PREVIEW_ROWS ? (
              <p className="ts-stats-raw__foot">
                <fbt desc="Footer under the failures preview table. {shownCount} is how many rows are visible; {totalCount} is the full series length. Keep stats.json as the filename.">
                  Showing newest{" "}
                  <fbt:param name="shownCount">{MAX_PREVIEW_ROWS}</fbt:param> of{" "}
                  <fbt:param name="totalCount">
                    {doc.failureWeeklySeries.length.toLocaleString("en-US")}
                  </fbt:param>{" "}
                  failure buckets. Download{" "}
                  <fbt:param name="jsonFile">
                    <code>stats.json</code>
                  </fbt:param>{" "}
                  for the complete series.
                </fbt>
              </p>
            ) : null}
          </>
        )
      ) : (
        <div className="ts-stats-json">
          <div className="ts-stats-json__bar">
            <span className="mono">/stats/stats.json</span>
            <button
              type="button"
              className="ts-stats-action-btn"
              onClick={handleCopy}
            >
              {copied ? (
                <fbt desc="Copy-button confirmation after stats.json has been copied to the clipboard">
                  Copied!
                </fbt>
              ) : (
                <fbt desc="Button that copies the full stats.json document to the clipboard. Keep JSON as the format name.">
                  Copy JSON
                </fbt>
              )}
            </button>
          </div>
          <pre className="ts-stats-json__pre">
            <code>{jsonPreview}</code>
          </pre>
        </div>
      )}
    </section>
  );
}
