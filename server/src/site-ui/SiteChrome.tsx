import { fbs } from "fbtee";
import type { ReactNode } from "react";
import type { SiteNavId, SiteNavItem } from "./siteConfig";
import { SITE_LINKS, SITE_NAV_ITEMS, TSHOP_ICON_URL } from "./siteConfig";

export interface SitePageShellProps {
  activePage: SiteNavId;
  title: ReactNode;
  subtitle: ReactNode;
  headerActions?: ReactNode;
  className?: string;
  children: ReactNode;
}

export interface SiteNavProps {
  activePage: SiteNavId;
}

export interface AppIconProps {
  size?: number;
  className?: string;
  decorative?: boolean;
}

/**
 * Shared subpage shell used by /stats, /licenses, /faq, /security-faq,
 * /privacy, and /impressum.
 * Keeps the Sunburst top-bar navigation, compact orange header band,
 * pinstriped Day/Night canvas, and footer identical across the entire site.
 */
export function SitePageShell({
  activePage,
  title,
  subtitle,
  headerActions,
  className = "",
  children,
}: SitePageShellProps) {
  return (
    <div className={`ts-root${className ? ` ${className}` : ""}`}>
      <div className="ts-hero ts-hero--subpage">
        <div className="ts-hero__glow" aria-hidden="true" />
        <div className="ts-hero__inner">
          <SiteNav activePage={activePage} />

          <div className="ts-subhero__head">
            <div className="ts-subhero__copy">
              <h1 className="ts-subhero__title">{title}</h1>
              <p className="ts-subhero__sub">{subtitle}</p>
            </div>
            {headerActions ? (
              <div className="ts-subhero__actions">{headerActions}</div>
            ) : null}
          </div>
        </div>
      </div>

      <main className="ts-site-main">
        {children}
        <SiteFooter />
      </main>
    </div>
  );
}

/** Frosted-glass pill navigation bar reused in both the Sunburst hero and subpages. */
export function SiteNav({ activePage }: SiteNavProps) {
  return (
    <header className="ts-site-nav">
      <a className="ts-site-brand" href={SITE_LINKS.home}>
        <AppIcon size={34} decorative />
        <span>tShop</span>
      </a>

      <nav
        className="ts-site-nav__links"
        aria-label={fbs(
          "Primary navigation",
          "Accessibility label for the site-wide top navigation bar listing FAQ, Security FAQ, Suggest an app, Stats, and Licenses",
        )}
      >
        {SITE_NAV_ITEMS.map((item) => {
          const isActive = item.id === activePage;
          return (
            <a
              key={item.id}
              href={item.href}
              className={isActive ? "is-active" : undefined}
              aria-current={isActive ? "page" : undefined}
            >
              {navItemLabel(item.id)}
            </a>
          );
        })}
      </nav>

      <a className="ts-site-nav__dl" href={SITE_LINKS.download}>
        <DownloadIcon />
        <span>
          <fbt desc="Compact download button in the site header. Downloads the tShop Android APK. Shorter than the landing-page 'Download the App' CTA because it sits in a narrow nav pill.">
            Download
          </fbt>
        </span>
      </a>
    </header>
  );
}

/** Shared site footer across landing and subpages. */
export function SiteFooter() {
  return (
    <footer className="ts-site-footer">
      <div className="ts-site-footer__brand">
        <AppIcon size={24} decorative />
        <span>tShop</span>
      </div>
      <nav
        className="ts-site-footer__links"
        aria-label={fbs(
          "Footer navigation",
          "Accessibility label for the site footer link row (FAQ, Security FAQ, Licenses, Privacy Policy, Impressum, GitHub)",
        )}
      >
        <a href={SITE_LINKS.faq}>
          <fbt desc="Footer link to the general frequently asked questions page. FAQ may stay abbreviated if that is conventional in the locale.">
            FAQ
          </fbt>
        </a>
        <a href={SITE_LINKS.securityFaq}>
          <fbt desc="Footer link to the Security FAQ page about APK verification and privacy">
            Security FAQ
          </fbt>
        </a>
        <a href={SITE_LINKS.licenses}>
          <fbt desc="Footer link to the open-source licenses attribution page">
            Licenses
          </fbt>
        </a>
        <a href={SITE_LINKS.privacy}>
          <fbt desc="Footer link to the tShop privacy policy describing data collection, crash reports, and Cloudflare Observability">
            Privacy Policy
          </fbt>
        </a>
        <a href={SITE_LINKS.impressum}>
          <fbt desc="Footer link to the German legal notice (Impressum) page. Keep 'Impressum' untranslated; it is the legally recognized name of this page.">
            Impressum
          </fbt>
        </a>
        <a href={SITE_LINKS.github} target="_blank" rel="noreferrer">
          <fbt desc="Footer link to the public tShop GitHub repository. Keep 'GitHub' as the brand name. The ↗ indicates the link opens in a new tab.">
            GitHub ↗
          </fbt>
        </a>
      </nav>
    </footer>
  );
}

/** High-resolution official tShop orange squircle app icon. */
export function AppIcon({
  size = 44,
  className = "",
  decorative = false,
}: AppIconProps) {
  return (
    <span
      className={`ts-app-icon${className ? ` ${className}` : ""}`}
      style={{
        width: size,
        height: size,
        borderRadius: Math.round(size * 0.24),
      }}
      aria-hidden={decorative || undefined}
    >
      <img
        src={TSHOP_ICON_URL}
        alt={
          decorative
            ? ""
            : fbs(
                "tShop app icon",
                "Alt text for the official tShop orange squircle app icon. Keep 'tShop' unchanged as the product name.",
              )
        }
      />
    </span>
  );
}

export function DownloadIcon() {
  return (
    <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
      <path
        d="M10 3.25v9.25m0 0-3.5-3.5m3.5 3.5 3.5-3.5M4 15.75h12"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.1"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function navItemLabel(id: SiteNavItem["id"]): ReactNode {
  switch (id) {
    case "faq":
      return (
        <fbt desc="Primary navigation link to the frequently asked questions page. FAQ may stay abbreviated if that is conventional in the locale.">
          FAQ
        </fbt>
      );
    case "security-faq":
      return (
        <fbt desc="Primary navigation link to the Security FAQ page covering APK verification, updates, and privacy">
          Security FAQ
        </fbt>
      );
    case "suggest":
      return (
        <fbt desc="Primary navigation link to the public form where visitors can suggest a new app for the tShop catalog">
          Suggest an app
        </fbt>
      );
    case "stats":
      return (
        <fbt desc="Primary navigation link to the public download and install-failure statistics dashboard">
          Stats
        </fbt>
      );
    case "licenses":
      return (
        <fbt desc="Primary navigation link to the open-source licenses attribution page">
          Licenses
        </fbt>
      );
    default:
      return assertNever(id);
  }
}

function assertNever(value: never): never {
  throw new Error(`Unexpected nav item: ${String(value)}`);
}
