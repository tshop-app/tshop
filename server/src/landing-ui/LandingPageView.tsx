import { fbs } from "fbtee";
import type { ReactNode } from "react";
import {
  AppIcon,
  DownloadIcon,
  SiteFooter,
  SiteNav,
} from "../site-ui/SiteChrome";
import { SITE_LINKS } from "../site-ui/siteConfig";
import { DemoPlayer } from "./DemoPlayer";
import type { ShowcaseCategory } from "./landingData";
import { HANDHELD_DEVICES, SHOWCASE_TILES } from "./landingData";

type FeatureIconKind = "shield" | "refresh" | "chart";

interface FeatureCard {
  id: "curated" | "updates" | "privacy";
  kind: FeatureIconKind;
  eyebrow: ReactNode;
  title: ReactNode;
  body: ReactNode;
}

/**
 * Main tShop landing page ("eShop Sunburst").
 * Full-bleed tShop Orange hero above the fold featuring the official app icon
 * front-and-center, with the interactive `/app` player bridging the orange
 * hero and the pinstriped Day/Night canvas below.
 */
export function LandingPageView() {
  const featureCards = getFeatureCards();

  return (
    <div className="ts-root ts-landing">
      <div className="ts-hero">
        <div className="ts-hero__glow" aria-hidden="true" />
        <div className="ts-hero__inner">
          <SiteNav activePage="home" />

          <div className="ts-sb-hero__center">
            <div className="ts-sb-icon-stage">
              <AppIcon size={148} className="ts-sb-hero-icon" />
            </div>

            <h1 className="ts-sb-title">
              <fbt desc="Landing-page hero headline. 'Android handhelds' sits on the second line after a line break. Refers to gaming handhelds that run Android (AYN, Retroid, Anbernic, etc.), not phones in general.">
                The app store for
                <br />
                Android handhelds
              </fbt>
            </h1>

            <p className="ts-sb-lead">
              <fbt desc="Landing-page hero lead paragraph under the headline. '3DS-inspired' refers to the Nintendo 3DS eShop visual language. Keep product categories (emulators, launchers, homebrew) recognizable to handheld gaming users.">
                A 3DS-inspired storefront for emulators, launchers, homebrew
                games, and console utilities. Verified releases, proper artwork,
                and controller-first browsing - all in one place.
              </fbt>
            </p>

            <div className="ts-sb-actions">
              <a className="ts-btn ts-btn--primary" href={SITE_LINKS.download}>
                <DownloadIcon />
                <span>
                  <fbt desc="Primary download button label in the landing page hero">
                    Download the App
                  </fbt>
                </span>
              </a>
            </div>
          </div>
        </div>
      </div>

      <main className="ts-sb-body">
        <section
          className="ts-sb-demo-wrap"
          aria-label={fbs(
            "Interactive tShop demo",
            "Accessibility label for the landing-page section that embeds or launches the interactive /app web demo. Keep 'tShop' unchanged.",
          )}
        >
          <DemoPlayer />
        </section>

        <section
          className="ts-sb-devices"
          aria-label={fbs(
            "Supported handhelds",
            "Accessibility label for the row of Android handheld device names the store is built for",
          )}
        >
          <span className="ts-sb-devices__label">
            <fbt desc="Label preceding a list of handheld device brand names (AYN Thor, Retroid Pocket, etc.) on the landing page. Reads as 'Built for [device], [device], …'.">
              Built for
            </fbt>
          </span>
          <div className="ts-sb-devices__list">
            {HANDHELD_DEVICES.map((device) => (
              <span className="ts-sb-device-pill" key={device}>
                {device}
              </span>
            ))}
            <span className="ts-sb-device-pill ts-sb-device-pill--muted">
              <fbt desc="Catch-all pill after named handheld brands, indicating tShop also works on other Android handhelds and devices not listed">
                other Android handhelds or devices
              </fbt>
            </span>
          </div>
        </section>

        <section
          className="ts-shelf-card ts-sb-shelf-card"
          aria-label={fbs(
            "Curated catalog preview",
            "Accessibility label for the landing-page shelf of example catalog app tiles (Dolphin, PPSSPP, etc.)",
          )}
        >
          <div className="ts-sb-shelf-card__head">
            <h2>
              <fbt desc="Heading above the landing-page catalog preview tiles. 'Shelf' is the storefront metaphor for the app grid. Em dashes or hyphens may be localized.">
                Emulators, PC launchers, native ports, and tools - all in one
                shelf.
              </fbt>
            </h2>
          </div>

          <div className="ts-lp-tiles">
            {SHOWCASE_TILES.map((entry) => (
              <div className="ts-lp-tiles__item" key={entry.id}>
                <span
                  className="ts-lp-tile"
                  style={{ background: entry.backdrop }}
                  title={showcaseTileTitle(entry.name, entry.category)}
                >
                  <span className="ts-lp-tile__clip">
                    <img
                      className="ts-lp-tile__art"
                      src={entry.icon}
                      alt={entry.name}
                      loading="lazy"
                      decoding="async"
                      style={{ transform: `scale(${entry.scale})` }}
                    />
                  </span>
                </span>
                <span className="ts-lp-tiles__name">{entry.name}</span>
              </div>
            ))}
          </div>
        </section>

        <section
          className="ts-sb-features"
          aria-label={fbs(
            "Key features",
            "Accessibility label for the three landing-page feature cards (curated catalog, updates, privacy)",
          )}
        >
          {featureCards.map((card) => (
            <article className="ts-card ts-sb-feature" key={card.id}>
              <div className="ts-sb-feature__top">
                <FeatureBadge kind={card.kind} />
                <span className="ts-kicker">{card.eyebrow}</span>
              </div>
              <h3>{card.title}</h3>
              <p>{card.body}</p>
              {card.id === "curated" ? (
                <a className="ts-inline-link" href={SITE_LINKS.securityFaq}>
                  <fbt desc="Inline link on the curated-catalog feature card to the Security FAQ explaining APK verification. Keep the trailing arrow as a visual cue that the link goes to another page.">
                    How we verify every APK →
                  </fbt>
                </a>
              ) : null}
              {card.id === "privacy" ? (
                <a className="ts-inline-link" href={SITE_LINKS.stats}>
                  <fbt desc="Inline link on the privacy feature card to the public stats dashboard. Keep the trailing arrow as a visual cue that the link goes to another page.">
                    Inspect the public stats dataset →
                  </fbt>
                </a>
              ) : null}
            </article>
          ))}
        </section>

        <section
          className="ts-sb-closing"
          aria-label={fbs(
            "Download tShop",
            "Accessibility label for the landing-page closing call-to-action that repeats the APK download. Keep 'tShop' unchanged.",
          )}
        >
          <div className="ts-sb-closing__copy">
            <AppIcon size={58} decorative />
            <div>
              <h2>
                <fbt desc="Closing-section heading on the landing page inviting the visitor to install tShop on their Android handheld">
                  Ready to set up your handheld?
                </fbt>
              </h2>
              <p>
                <fbt desc="Closing-section body on the landing page. AGPL-3.0 is the SPDX license identifier and should stay recognizable. APK is the Android package format.">
                  Free Software under AGPL-3.0. Grab the APK directly and start
                  browsing in seconds.
                </fbt>
              </p>
            </div>
          </div>
          <div className="ts-sb-closing__actions">
            <a className="ts-btn ts-btn--primary" href={SITE_LINKS.download}>
              <DownloadIcon />
              <span>
                <fbt desc="Primary download button label in the landing page hero">
                  Download the App
                </fbt>
              </span>
            </a>
            <a className="ts-btn ts-btn--ghost" href={SITE_LINKS.faq}>
              <fbt desc="Secondary ghost button in the landing-page closing section linking to the FAQ. FAQ may stay abbreviated if that is conventional in the locale.">
                FAQ
              </fbt>
            </a>
          </div>
        </section>

        <SiteFooter />
      </main>
    </div>
  );
}

function getFeatureCards(): ReadonlyArray<FeatureCard> {
  return [
    {
      id: "curated",
      kind: "shield",
      eyebrow: (
        <fbt desc="Eyebrow kicker above the first landing-page feature card, about the hand-vetted app catalog">
          Curated catalog
        </fbt>
      ),
      title: (
        <fbt desc="Title of the curated-catalog feature card. 'Shelf' is the storefront metaphor. 'Mystery manifests' means untrusted or unexplained Android package manifests.">
          One vetted shelf, zero mystery manifests
        </fbt>
      ),
      body: (
        <fbt desc="Body of the curated-catalog feature card explaining that every tShop listing is hand-verified, matched to its real upstream publisher, and shipped with square artwork and screenshots. Keep 'tShop' unchanged.">
          Every app in tShop is verified by hand, matched to its real upstream
          publisher, and shipped with proper square artwork and screenshots.
        </fbt>
      ),
    },
    {
      id: "updates",
      kind: "refresh",
      eyebrow: (
        <fbt desc="Eyebrow kicker above the updates feature card. 'Boring' is deliberately complimentary: updates should be uneventful and reliable.">
          Boring updates
        </fbt>
      ),
      title: (
        <fbt desc="Title of the updates feature card. 'Update All' is the in-app button/queue name in the tShop Library and should stay recognizable.">
          Background checks and one Update All queue
        </fbt>
      ),
      body: (
        <fbt desc="Body of the updates feature card. 'Library' is the in-app screen that lists installed apps. APK is the Android package format. Keep 'tShop' unchanged.">
          tShop tracks upstream releases server-side, checks APK signatures
          before publishing, and stages pending updates cleanly in your Library.
        </fbt>
      ),
    },
    {
      id: "privacy",
      kind: "chart",
      eyebrow: (
        <fbt desc="Eyebrow kicker above the privacy feature card. 'Open numbers' means public, inspectable download statistics.">
          Open numbers
        </fbt>
      ),
      title: (
        <fbt desc="Title of the privacy feature card. 'Privacy Mode' is the in-app setting name and should stay recognizable.">
          No accounts, no ads, and a Privacy Mode toggle
        </fbt>
      ),
      body: (
        <fbt desc="Body of the privacy feature card. Privacy Mode makes the client fetch APKs from upstream instead of tShop. Keep 'tShop' and 'Privacy Mode' recognizable.">
          The only data tShop collects is the anonymized download totals visible
          on the public stats page. Flip on Privacy Mode to fetch straight from
          upstream.
        </fbt>
      ),
    },
  ];
}

function showcaseTileTitle(
  appName: string,
  category: ShowcaseCategory,
): string {
  return String(
    fbs(
      fbs.param("appName", appName) +
        " - " +
        fbs.param("category", showcaseCategoryLabel(category)),
      "Native tooltip on a landing-page catalog preview tile. {appName} is the app's proper name (do not translate). {category} is the already-translated category label.",
    ),
  );
}

function showcaseCategoryLabel(category: ShowcaseCategory): string {
  switch (category) {
    case "Emulators":
      return String(
        fbs(
          "Emulators",
          "Landing-page showcase tile category for console/handheld emulator apps",
        ),
      );
    case "PC Gaming":
      return String(
        fbs(
          "PC Gaming",
          "Landing-page showcase tile category for PC game launchers and Windows compatibility layers",
        ),
      );
    case "Cloud Gaming":
      return String(
        fbs(
          "Cloud Gaming",
          "Landing-page showcase tile category for cloud-streaming game clients",
        ),
      );
    case "Recomps":
      return String(
        fbs(
          "Recomps",
          "Landing-page showcase tile category for static recompilation (recomp) game ports. Keep 'Recomps' recognizable to handheld gaming users if the locale has no established equivalent.",
        ),
      );
    default:
      return assertNever(category);
  }
}

function FeatureBadge({ kind }: { kind: FeatureIconKind }) {
  switch (kind) {
    case "shield":
      return (
        <span
          className="ts-sb-icon-pill ts-sb-icon-pill--orange"
          aria-hidden="true"
        >
          <ShieldIcon />
        </span>
      );
    case "refresh":
      return (
        <span
          className="ts-sb-icon-pill ts-sb-icon-pill--green"
          aria-hidden="true"
        >
          <RefreshIcon />
        </span>
      );
    case "chart":
      return (
        <span
          className="ts-sb-icon-pill ts-sb-icon-pill--blue"
          aria-hidden="true"
        >
          <ChartIcon />
        </span>
      );
    default:
      return assertNever(kind);
  }
}

function ShieldIcon() {
  return (
    <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
      <path
        d="M10 2.5 16 5v4.6c0 3.7-2.55 6.85-6 7.9-3.45-1.05-6-4.2-6-7.9V5l6-2.5Z"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinejoin="round"
      />
      <path
        d="m7.4 10.1 1.8 1.8 3.6-3.8"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function RefreshIcon() {
  return (
    <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
      <path
        d="M15.8 8.2A6.2 6.2 0 0 0 5.3 5.8L4 7m0 0V3.8M4 7h3.2M4.2 11.8a6.2 6.2 0 0 0 10.5 2.4L16 13m0 0v3.2M16 13h-3.2"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.8"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function ChartIcon() {
  return (
    <svg viewBox="0 0 20 20" width="18" height="18" aria-hidden="true">
      <path
        d="M4 15.5h12M6.2 13V9.5m3.8 3.5V5.5m3.8 7.5V7.8"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
      />
    </svg>
  );
}

function assertNever(value: never): never {
  throw new Error(`Unexpected feature badge kind: ${String(value)}`);
}
