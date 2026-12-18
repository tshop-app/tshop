import { fbs } from "fbtee";
import { useMemo, useState } from "react";
import type { ReactNode } from "react";
import type {
  DependencyRelation,
  LicensePackageEntry,
  LicensesDocument,
  LicenseScope,
  LicenseTextMap,
} from "../licenses/types";
import { SitePageShell } from "../site-ui/SiteChrome";

const MAX_LICENSE_PILLS = 7;

type ScopeFilter = "all" | LicenseScope;
type RelationFilter = "all" | "direct";

export interface LicensesPageViewProps {
  document: LicensesDocument;
}

interface LicenseCount {
  license: string;
  count: number;
}

export function LicensesPageView({ document: doc }: LicensesPageViewProps) {
  const [scopeFilter, setScopeFilter] = useState<ScopeFilter>("all");
  const [relationFilter, setRelationFilter] = useState<RelationFilter>("all");
  const [licenseFilter, setLicenseFilter] = useState<string>("all");
  const [searchQuery, setSearchQuery] = useState("");

  const allPackages = useMemo(
    () => [...doc.client.packages, ...doc.server.packages],
    [doc.client.packages, doc.server.packages],
  );

  const scopePackages = useMemo(() => {
    switch (scopeFilter) {
      case "all":
        return allPackages;
      case "client":
        return doc.client.packages;
      case "server":
        return doc.server.packages;
      default:
        return assertNever(scopeFilter);
    }
  }, [scopeFilter, allPackages, doc.client.packages, doc.server.packages]);

  const topLicenses = useMemo(
    () => computeLicenseCounts(scopePackages).slice(0, MAX_LICENSE_PILLS),
    [scopePackages],
  );

  const activeLicenseFilter =
    licenseFilter === "all" ||
    topLicenses.some((item) => item.license === licenseFilter)
      ? licenseFilter
      : "all";

  const filteredClient = useMemo(
    () =>
      filterPackages(
        doc.client.packages,
        searchQuery,
        relationFilter,
        activeLicenseFilter,
      ),
    [doc.client.packages, searchQuery, relationFilter, activeLicenseFilter],
  );

  const filteredServer = useMemo(
    () =>
      filterPackages(
        doc.server.packages,
        searchQuery,
        relationFilter,
        activeLicenseFilter,
      ),
    [doc.server.packages, searchQuery, relationFilter, activeLicenseFilter],
  );

  const showClient = scopeFilter === "all" || scopeFilter === "client";
  const showServer = scopeFilter === "all" || scopeFilter === "server";
  const projectLicenseText = doc.licenseTexts[doc.project.licenseTextId] ?? "";

  return (
    <SitePageShell
      activePage="licenses"
      className="ts-lic"
      title={
        <fbt desc="Hero title of the open-source licenses attribution page. Keep 'tShop' unchanged.">
          tShop open-source licenses
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the licenses page. SDKs are software development kits. Keep 'tShop' unchanged. Lockfiles are package-manager lock files (pubspec.lock, bun.lock).">
          Third-party software, SDKs, and fonts bundled in the tShop client and
          server, generated statically from project lockfiles.
        </fbt>
      }
      headerActions={
        <a
          className="ts-subhero__action"
          href={doc.project.repositoryUrl}
          rel="noreferrer"
          target="_blank"
        >
          <fbt desc="Hero action link on the licenses page to the public source repository. The ↗ indicates the link opens in a new tab.">
            Source code ↗
          </fbt>
        </a>
      }
    >
      <div className="ts-lic__inner">
        <section
          className="ts-card ts-lic__controls-card"
          aria-label={fbs(
            "Filter open-source packages",
            "Accessibility label for the licenses page filter toolbar (scope, dependency depth, search, SPDX pills)",
          )}
        >
          <div className="ts-lic__controls-row">
            <div
              className="ts-pills"
              role="group"
              aria-label={fbs(
                "Component scope",
                "Accessibility label for the All/Client/Server filter pills on the licenses page",
              )}
            >
              <button
                type="button"
                className={`ts-pill${scopeFilter === "all" ? " is-active" : ""}`}
                onClick={() => setScopeFilter("all")}
              >
                <fbt desc="Licenses scope filter showing every package in both the Flutter client and the server. {packageCount} is the total package count.">
                  All (
                  <fbt:param name="packageCount">
                    {allPackages.length}
                  </fbt:param>
                  )
                </fbt>
              </button>
              <button
                type="button"
                className={`ts-pill${scopeFilter === "client" ? " is-active" : ""}`}
                onClick={() => setScopeFilter("client")}
              >
                <fbt desc="Licenses scope filter limited to Flutter client packages. {packageCount} is the client package count.">
                  Client (
                  <fbt:param name="packageCount">
                    {doc.client.packages.length}
                  </fbt:param>
                  )
                </fbt>
              </button>
              <button
                type="button"
                className={`ts-pill${scopeFilter === "server" ? " is-active" : ""}`}
                onClick={() => setScopeFilter("server")}
              >
                <fbt desc="Licenses scope filter limited to server packages. {packageCount} is the server package count.">
                  Server (
                  <fbt:param name="packageCount">
                    {doc.server.packages.length}
                  </fbt:param>
                  )
                </fbt>
              </button>
            </div>

            <div
              className="ts-pills"
              role="group"
              aria-label={fbs(
                "Dependency depth",
                "Accessibility label for the All deps vs Direct & bundled filter pills on the licenses page",
              )}
            >
              <button
                type="button"
                className={`ts-pill${relationFilter === "all" ? " is-active" : ""}`}
                onClick={() => setRelationFilter("all")}
              >
                <fbt desc="Licenses dependency-depth filter that includes direct, bundled, SDK, and transitive packages">
                  All deps
                </fbt>
              </button>
              <button
                type="button"
                className={`ts-pill${relationFilter === "direct" ? " is-active" : ""}`}
                onClick={() => setRelationFilter("direct")}
              >
                <fbt desc="Licenses dependency-depth filter that hides transitive packages and keeps direct dependencies plus bundled SDK/font assets">
                  Direct &amp; bundled
                </fbt>
              </button>
            </div>

            <label className="ts-sr-only" htmlFor="ts-licenses-search">
              <fbt desc="Screen-reader label for the licenses page search field">
                Filter packages
              </fbt>
            </label>
            <input
              id="ts-licenses-search"
              type="search"
              className="ts-lic__search"
              placeholder={fbs(
                "Filter packages, licenses, or descriptions…",
                "Search field placeholder on the licenses page. Ellipsis indicates incremental filtering.",
              )}
              value={searchQuery}
              onChange={(event) => setSearchQuery(event.target.value)}
            />
          </div>

          {topLicenses.length > 0 ? (
            <div
              className="ts-pills"
              role="group"
              aria-label={fbs(
                "Filter by SPDX license",
                "Accessibility label for the SPDX license identifier filter pills on the licenses page. SPDX is the Software Package Data Exchange license identifier standard.",
              )}
            >
              <button
                type="button"
                className={`ts-pill${activeLicenseFilter === "all" ? " is-active" : ""}`}
                onClick={() => setLicenseFilter("all")}
              >
                <fbt desc="SPDX license filter pill that clears the license filter and shows every license">
                  All licenses
                </fbt>
              </button>
              {topLicenses.map((item) => (
                <button
                  key={item.license}
                  type="button"
                  className={`ts-pill${
                    activeLicenseFilter === item.license ? " is-active" : ""
                  }`}
                  onClick={() => setLicenseFilter(item.license)}
                >
                  {item.license} ({item.count})
                </button>
              ))}
            </div>
          ) : null}
        </section>

        {showClient ? (
          <LicenseSectionCard
            id="client"
            title={
              <fbt desc="Section heading for Flutter client packages on the licenses page">
                Client
              </fbt>
            }
            subtitle={
              <fbt desc="Subtitle under the Client licenses section. Flutter, pub.dev, Flutter SDK, and M PLUS Rounded 1c are proper names and should stay recognizable.">
                Flutter Android and web demo app dependencies (pub.dev packages,
                Flutter SDK, and bundled M PLUS Rounded 1c font).
              </fbt>
            }
            accent="client"
            totalCount={doc.client.packages.length}
            packages={filteredClient}
            licenseTexts={doc.licenseTexts}
          />
        ) : null}

        {showServer ? (
          <LicenseSectionCard
            id="server"
            title={
              <fbt desc="Section heading for server packages on the licenses page">
                Server
              </fbt>
            }
            subtitle={
              <fbt desc="Subtitle under the Server licenses section. Cloudflare Worker is a product name. Keep server/package.json as a repository path.">
                Cloudflare Worker backend and web storefront runtime
                dependencies from server/package.json.
              </fbt>
            }
            accent="server"
            totalCount={doc.server.packages.length}
            packages={filteredServer}
            licenseTexts={doc.licenseTexts}
          />
        ) : null}

        <ProjectLicenseCard
          name={doc.project.name}
          version={doc.project.version}
          license={doc.project.license}
          repositoryUrl={doc.project.repositoryUrl}
          licenseText={projectLicenseText}
        />
      </div>
    </SitePageShell>
  );
}

function LicenseSectionCard({
  id,
  title,
  subtitle,
  accent,
  totalCount,
  packages,
  licenseTexts,
}: {
  id: string;
  title: ReactNode;
  subtitle: ReactNode;
  accent: LicenseScope;
  totalCount: number;
  packages: ReadonlyArray<LicensePackageEntry>;
  licenseTexts: LicenseTextMap;
}) {
  const countLabel =
    packages.length === totalCount
      ? `${totalCount}`
      : `${packages.length} / ${totalCount}`;

  return (
    <section className="ts-card" id={id} aria-label={sectionAriaLabel(id)}>
      <div className="ts-lic__section-head">
        <div>
          <h2 className="ts-lic__section-title">
            <span
              className={`ts-lic__dot ts-lic__dot--${accent}`}
              aria-hidden="true"
            />
            {title}
            <span className="ts-lic__count-pill">{countLabel}</span>
          </h2>
          <p className="ts-lic__sub">{subtitle}</p>
        </div>
      </div>

      {packages.length === 0 ? (
        <p className="ts-lic__empty">{emptyPackagesMessage(id)}</p>
      ) : (
        <div className="ts-lic__list">
          {packages.map((pkg) => (
            <LicenseRow
              key={`${pkg.ecosystem}:${pkg.name}@${pkg.version}`}
              entry={pkg}
              licenseText={
                pkg.licenseTextId !== null
                  ? (licenseTexts[pkg.licenseTextId] ?? null)
                  : null
              }
            />
          ))}
        </div>
      )}
    </section>
  );
}

function LicenseRow({
  entry,
  licenseText,
}: {
  entry: LicensePackageEntry;
  licenseText: string | null;
}) {
  const [isOpen, setIsOpen] = useState(false);
  const relationBadge = formatRelationBadge(entry.relation);

  return (
    <div className="ts-lic__item">
      <button
        type="button"
        className="ts-lic__summary"
        aria-expanded={isOpen}
        onClick={() => setIsOpen((prev) => !prev)}
      >
        <div className="ts-lic__summary-main">
          <div className="ts-lic__pkg-line">
            <span className="ts-lic__pkg-name">{entry.name}</span>
            <span className="ts-lic__pkg-version">v{entry.version}</span>
            {relationBadge !== null ? (
              <span
                className={`ts-lic__badge ts-lic__badge--${entry.relation}`}
              >
                {relationBadge}
              </span>
            ) : null}
          </div>
          {entry.description !== null ? (
            <p className="ts-lic__pkg-desc">{entry.description}</p>
          ) : null}
        </div>

        <div className="ts-lic__summary-right">
          <span className="ts-lic__badge">{entry.license}</span>
          <span
            className={`ts-lic__chevron${isOpen ? " is-open" : ""}`}
            aria-hidden="true"
          >
            <svg width="12" height="12" viewBox="0 0 12 12">
              <path
                d="M2.5 4.25L6 7.75L9.5 4.25"
                fill="none"
                stroke="currentColor"
                strokeWidth="1.8"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            </svg>
          </span>
        </div>
      </button>

      {isOpen ? (
        <div className="ts-lic__body">
          <div className="ts-lic__meta-bar">
            <span className="ts-mono">
              {entry.ecosystem} · {entry.name}@{entry.version} · {entry.license}
            </span>
            {entry.url !== null ? (
              <a
                className="ts-lic__ext-link"
                href={entry.url}
                rel="noreferrer"
                target="_blank"
              >
                {entry.url} ↗
              </a>
            ) : null}
          </div>

          {licenseText !== null ? (
            <pre className="ts-lic__pre">{licenseText}</pre>
          ) : (
            <p className="ts-lic__no-text">
              <fbt desc="Message in an expanded license row when the upstream package only declares an SPDX identifier. {licenseId} is the SPDX license identifier (do not translate). LICENSE is the conventional filename.">
                Upstream package declares{" "}
                <fbt:param name="licenseId">
                  <strong>{entry.license}</strong>
                </fbt:param>{" "}
                in its manifest without bundling a standalone LICENSE file.
              </fbt>
            </p>
          )}
        </div>
      ) : null}
    </div>
  );
}

function ProjectLicenseCard({
  name,
  version,
  license,
  repositoryUrl,
  licenseText,
}: {
  name: string;
  version: string;
  license: string;
  repositoryUrl: string;
  licenseText: string;
}) {
  return (
    <section
      className="ts-card"
      id="tshop"
      aria-label={fbs(
        "tShop project license",
        "Accessibility label for the section that shows tShop's own AGPL-3.0 license. Keep 'tShop' unchanged.",
      )}
    >
      <h3>
        <fbt desc="Heading introducing tShop's own license section. {projectName} is always the product name 'tShop' and must not be translated.">
          About <fbt:param name="projectName">{name}</fbt:param>
        </fbt>
      </h3>
      <p className="ts-lic__sub">
        <fbt desc="Body of tShop's own license section. {projectName} and {version} must not be translated. {licenseId} is the SPDX identifier (usually AGPL-3.0). Keep 'GNU Affero General Public License v3.0' recognizable as the official license name. {repositoryUrl} is the GitHub URL and must not be translated.">
          <fbt:param name="projectName">{name}</fbt:param> v
          <fbt:param name="version">{version}</fbt:param> is free software
          licensed under{" "}
          <fbt:param name="licenseId">
            <strong>{license}</strong>
          </fbt:param>{" "}
          (GNU Affero General Public License v3.0). Source code is available at{" "}
          <fbt:param name="repositoryUrl">
            <a
              className="ts-lic__ext-link"
              href={repositoryUrl}
              rel="noreferrer"
              target="_blank"
            >
              {repositoryUrl}
            </a>
          </fbt:param>
          .
        </fbt>
      </p>
      <details className="ts-lic__project-details">
        <summary className="ts-lic__project-summary">
          <fbt desc="Disclosure summary that expands tShop's full COPYING license text. {projectName} is 'tShop' and must not be translated. COPYING is the conventional AGPL license filename.">
            View full <fbt:param name="projectName">{name}</fbt:param> COPYING
            license text
          </fbt>
        </summary>
        <pre className="ts-lic__pre">{licenseText}</pre>
      </details>
    </section>
  );
}

function filterPackages(
  packages: ReadonlyArray<LicensePackageEntry>,
  searchQuery: string,
  relationFilter: RelationFilter,
  licenseFilter: string,
): ReadonlyArray<LicensePackageEntry> {
  const query = searchQuery.trim().toLowerCase();
  return packages.filter((pkg) => {
    if (relationFilter === "direct" && pkg.relation === "transitive") {
      return false;
    }
    if (licenseFilter !== "all" && pkg.license !== licenseFilter) {
      return false;
    }
    if (query.length === 0) {
      return true;
    }
    return (
      pkg.name.toLowerCase().includes(query) ||
      pkg.license.toLowerCase().includes(query) ||
      (pkg.description !== null &&
        pkg.description.toLowerCase().includes(query))
    );
  });
}

function computeLicenseCounts(
  packages: ReadonlyArray<LicensePackageEntry>,
): ReadonlyArray<LicenseCount> {
  const counts = new Map<string, number>();
  for (const pkg of packages) {
    counts.set(pkg.license, (counts.get(pkg.license) ?? 0) + 1);
  }
  return [...counts.entries()]
    .map(([license, count]) => ({ license, count }))
    .sort((a, b) => b.count - a.count || a.license.localeCompare(b.license));
}

function formatRelationBadge(relation: DependencyRelation): string | null {
  switch (relation) {
    case "direct":
      return String(
        fbs(
          "Direct",
          "Badge on a licenses row for a direct (first-party declared) dependency",
        ),
      );
    case "sdk":
      return String(
        fbs(
          "SDK",
          "Badge on a licenses row for a language/framework SDK package such as the Flutter SDK. Keep SDK as a recognizable abbreviation if that is conventional.",
        ),
      );
    case "asset":
      return String(
        fbs(
          "Font",
          "Badge on a licenses row for a bundled font asset such as M PLUS Rounded 1c",
        ),
      );
    case "transitive":
      return null;
    default:
      return assertNever(relation);
  }
}

function sectionAriaLabel(id: string): string {
  switch (id) {
    case "client":
      return String(
        fbs(
          "Client open-source licenses",
          "Accessibility label for the Flutter client licenses section",
        ),
      );
    case "server":
      return String(
        fbs(
          "Server open-source licenses",
          "Accessibility label for the server licenses section",
        ),
      );
    default:
      return String(
        fbs(
          "Open-source licenses",
          "Fallback accessibility label for a licenses section",
        ),
      );
  }
}

function emptyPackagesMessage(id: string): ReactNode {
  switch (id) {
    case "client":
      return (
        <fbt desc="Empty state when no Flutter client packages match the current licenses filters">
          No matching packages in the client.
        </fbt>
      );
    case "server":
      return (
        <fbt desc="Empty state when no server packages match the current licenses filters">
          No matching packages in the server.
        </fbt>
      );
    default:
      return (
        <fbt desc="Empty state when no packages match the current licenses filters">
          No matching packages.
        </fbt>
      );
  }
}

function assertNever(value: never): never {
  throw new Error(`Unexpected value: ${String(value)}`);
}
