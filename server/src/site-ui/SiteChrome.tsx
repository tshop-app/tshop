import type { ReactNode } from "react";
import type { SiteNavId } from "./siteConfig";
import { SITE_LINKS, SITE_NAV_ITEMS, TSHOP_ICON_URL } from "./siteConfig";

export interface SitePageShellProps {
  activePage: SiteNavId;
  title: string;
  subtitle: string;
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

      <nav className="ts-site-nav__links" aria-label="Primary navigation">
        {SITE_NAV_ITEMS.map((item) => {
          const isActive = item.id === activePage;
          return (
            <a
              key={item.id}
              href={item.href}
              className={isActive ? "is-active" : undefined}
              aria-current={isActive ? "page" : undefined}
            >
              {item.label}
            </a>
          );
        })}
      </nav>

      <div className="ts-site-nav__actions">
        <a
          className="ts-site-nav__icon-btn"
          href={SITE_LINKS.github}
          target="_blank"
          rel="noreferrer"
          aria-label="GitHub repository"
          title="GitHub"
        >
          <GitHubIcon />
        </a>
        <a
          className="ts-site-nav__icon-btn"
          href={SITE_LINKS.discord}
          target="_blank"
          rel="noreferrer"
          aria-label="Discord community"
          title="Discord"
        >
          <DiscordIcon />
        </a>
        <a className="ts-site-nav__dl" href={SITE_LINKS.download}>
          <DownloadIcon />
          <span>Download</span>
        </a>
      </div>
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
      <nav className="ts-site-footer__links" aria-label="Footer navigation">
        <a href={SITE_LINKS.faq}>FAQ</a>
        <a href={SITE_LINKS.securityFaq}>Security FAQ</a>
        <a href={SITE_LINKS.licenses}>Licenses</a>
        <a href={SITE_LINKS.privacy}>Privacy Policy</a>
        <a href={SITE_LINKS.impressum}>Impressum</a>
        <a href={SITE_LINKS.github} target="_blank" rel="noreferrer">
          GitHub ↗
        </a>
        <a href={SITE_LINKS.discord} target="_blank" rel="noreferrer">
          Discord ↗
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
      <img src={TSHOP_ICON_URL} alt={decorative ? "" : "tShop app icon"} />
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

export function GitHubIcon() {
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
      <path
        fill="currentColor"
        d="M12 .297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385.6.113.82-.258.82-.577 0-.285-.01-1.04-.015-2.04-3.338.724-4.042-1.61-4.042-1.61C4.422 18.07 3.633 17.7 3.633 17.7c-1.087-.744.084-.729.084-.729 1.205.084 1.838 1.236 1.838 1.236 1.07 1.835 2.809 1.305 3.495.998.108-.776.417-1.305.76-1.605-2.665-.3-5.466-1.332-5.466-5.93 0-1.31.465-2.38 1.235-3.22-.135-.303-.54-1.523.105-3.176 0 0 1.005-.322 3.3 1.23.96-.267 1.98-.399 3-.405 1.02.006 2.04.138 3 .405 2.28-1.552 3.285-1.23 3.285-1.23.645 1.653.24 2.873.12 3.176.765.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92.42.36.81 1.096.81 2.22 0 1.606-.015 2.896-.015 3.286 0 .315.21.69.825.57C20.565 22.092 24 17.592 24 12.297c0-6.627-5.373-12-12-12"
      />
    </svg>
  );
}

export function DiscordIcon() {
  return (
    <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
      <path
        fill="currentColor"
        d="M20.317 4.37a19.791 19.791 0 0 0-4.885-1.515.074.074 0 0 0-.079.037c-.21.375-.444.864-.608 1.25a18.27 18.27 0 0 0-5.487 0 12.64 12.64 0 0 0-.617-1.25.077.077 0 0 0-.079-.037A19.736 19.736 0 0 0 3.677 4.37a.07.07 0 0 0-.032.027C.533 9.046-.32 13.58.099 18.057a.082.082 0 0 0 .031.057 19.9 19.9 0 0 0 5.993 3.03.078.078 0 0 0 .084-.028c.462-.63.874-1.295 1.226-1.994a.076.076 0 0 0-.041-.106 13.107 13.107 0 0 1-1.872-.892.077.077 0 0 1-.008-.128 10.2 10.2 0 0 0 .372-.292.074.074 0 0 1 .077-.01c3.928 1.793 8.18 1.793 12.062 0a.074.074 0 0 1 .078.01c.12.098.246.198.373.292a.077.077 0 0 1-.006.127 12.299 12.299 0 0 1-1.873.892.077.077 0 0 0-.041.107c.36.698.772 1.362 1.225 1.993a.076.076 0 0 0 .084.028 19.839 19.839 0 0 0 6.002-3.03.077.077 0 0 0 .032-.054c.5-5.177-.838-9.674-3.549-13.66a.061.061 0 0 0-.031-.028zM8.02 15.33c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.956-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.956 2.418-2.157 2.418zm7.975 0c-1.183 0-2.157-1.085-2.157-2.419 0-1.333.955-2.419 2.157-2.419 1.21 0 2.176 1.096 2.157 2.42 0 1.333-.946 2.418-2.157 2.418z"
      />
    </svg>
  );
}
