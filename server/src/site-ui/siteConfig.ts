import demoPreviewDayUrl from "./assets/demo-preview-day.webp";
import demoPreviewNightUrl from "./assets/demo-preview-night.webp";
import tshopIconUrl from "./assets/tshop-icon.png";

export const SITE_LINKS = {
  home: "/",
  download: "/tshop.apk",
  demo: "/app",
  faq: "/faq",
  securityFaq: "/security-faq",
  suggest: "/suggest",
  stats: "/stats",
  licenses: "/licenses",
  privacy: "/privacy",
  impressum: "/impressum",
  github: "https://github.com/tshop-app/tshop",
} as const;

export const TSHOP_ICON_URL = tshopIconUrl;
export const DEMO_PREVIEW_DAY_URL = demoPreviewDayUrl;
export const DEMO_PREVIEW_NIGHT_URL = demoPreviewNightUrl;

export type SiteNavId =
  | "home"
  | "faq"
  | "security-faq"
  | "suggest"
  | "stats"
  | "licenses"
  | "privacy"
  | "impressum";

export type SiteNavBarId = Exclude<SiteNavId, "home" | "privacy" | "impressum">;

export interface SiteNavItem {
  id: SiteNavBarId;
  href: string;
}

export const SITE_NAV_ITEMS: ReadonlyArray<SiteNavItem> = [
  { id: "faq", href: SITE_LINKS.faq },
  { id: "security-faq", href: SITE_LINKS.securityFaq },
  { id: "suggest", href: SITE_LINKS.suggest },
  { id: "stats", href: SITE_LINKS.stats },
  { id: "licenses", href: SITE_LINKS.licenses },
];
