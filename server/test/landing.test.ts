import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vite-plus/test";
import { DemoPlayer } from "../src/landing-ui/DemoPlayer";
import { isSafariUserAgent } from "../src/landing-ui/landingData";
import { LandingPageView } from "../src/landing-ui/LandingPageView";

describe("landing page SSR and Safari detection", () => {
  it("detects desktop and mobile Safari while excluding Chromium and Firefox UAs", () => {
    expect(
      isSafariUserAgent(
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
      ),
    ).toBe(true);
    expect(
      isSafariUserAgent(
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1",
      ),
    ).toBe(true);
    expect(
      isSafariUserAgent(
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
      ),
    ).toBe(false);
    expect(
      isSafariUserAgent(
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:135.0) Gecko/20100101 Firefox/135.0",
      ),
    ).toBe(false);
  });

  it("renders the Sunburst landing page cleanly via SSR with shared nav, demo player, and zero external fonts", () => {
    const html = renderToStaticMarkup(createElement(LandingPageView));

    expect(html).toContain("The app store for");
    expect(html).toContain("Android handhelds");
    expect(html).toContain("Download the App");
    expect(html).toContain('href="/tshop.apk"');
    expect(html).toContain(
      'class="ts-site-nav__icon-btn" href="https://github.com/tshop-app/tshop" target="_blank" rel="noreferrer" aria-label="GitHub repository" title="GitHub"',
    );
    expect(html).toContain(
      'class="ts-site-nav__icon-btn" href="https://tshop.dev/discord" target="_blank" rel="noreferrer" aria-label="Discord community" title="Discord"',
    );
    const navHtml = html.slice(
      html.indexOf('<header class="ts-site-nav">'),
      html.indexOf("</header>"),
    );
    expect(navHtml.indexOf("https://github.com/tshop-app/tshop")).toBeLessThan(
      navHtml.indexOf("https://tshop.dev/discord"),
    );
    expect(navHtml.indexOf("https://tshop.dev/discord")).toBeLessThan(
      navHtml.indexOf('href="/tshop.apk"'),
    );
    const footerHtml = html.slice(
      html.indexOf('<footer class="ts-site-footer">'),
      html.indexOf("</footer>"),
    );
    expect(footerHtml).toContain(
      '<a href="https://github.com/tshop-app/tshop" target="_blank" rel="noreferrer">GitHub ↗</a>',
    );
    expect(footerHtml).toContain(
      '<a href="https://tshop.dev/discord" target="_blank" rel="noreferrer">Discord ↗</a>',
    );
    expect(
      footerHtml.indexOf("https://github.com/tshop-app/tshop"),
    ).toBeLessThan(footerHtml.indexOf("https://tshop.dev/discord"));
    expect(html).toContain('href="/stats"');
    expect(html).toContain('href="/licenses"');
    expect(html).toContain('href="/faq"');
    expect(html).toContain('href="/security-faq"');
    expect(html).toContain('href="/privacy"');
    expect(html).toContain('href="/impressum"');
    expect(html).toContain('href="/suggest"');
    expect(html).toContain("Try it out");
    expect(html).toContain("Launch demo");
    expect(html).not.toContain("Launch /app");
    expect(html).toContain("other Android handhelds or devices");
    expect(html).toContain("GameNative");
    expect(html).toContain("DuckStation");
    expect(html).toContain("Winlator");
    expect(html).toContain("Dusklight");
    expect(html).not.toContain("2 Ship 2 Harkinian");
    expect(html).not.toContain("SuperTuxKart");
    expect(html).not.toContain("Obtainium");
    expect(html).not.toContain("fonts.googleapis.com");
  });

  it("renders inline demo buttons on large screens and direct /app links on small screens", () => {
    const desktopHtml = renderToStaticMarkup(
      createElement(DemoPlayer, { forceSmallScreen: false }),
    );
    expect(desktopHtml).toContain(
      '<button type="button" class="ts-lp-player__play-btn">',
    );
    expect(desktopHtml).toContain(
      '<button type="button" class="ts-lp-player__bar-link">',
    );
    expect(desktopHtml).not.toContain('href="/app"');

    const smallScreenHtml = renderToStaticMarkup(
      createElement(DemoPlayer, { forceSmallScreen: true }),
    );
    expect(smallScreenHtml).toContain(
      '<a class="ts-lp-player__play-btn" href="/app">',
    );
    expect(smallScreenHtml).toContain(
      '<a class="ts-lp-player__bar-link" href="/app">',
    );
    expect(smallScreenHtml).not.toContain("<button");
    expect(smallScreenHtml).not.toContain("<iframe");
  });
});
