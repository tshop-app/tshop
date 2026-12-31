import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vite-plus/test";
import FaqPage from "../pages/faq";
import ImpressumPage from "../pages/impressum";
import PrivacyPage from "../pages/privacy";
import SecurityFaqPage from "../pages/security-faq";
import {
  MarkdownPageView,
  sanitizeMarkdownHref,
} from "../src/faq-ui/MarkdownPageView";

describe("MarkdownPageView rendering with marked", () => {
  it("renders headings with unique slugs, TOC links, GFM tables, code blocks, lists, and blockquotes", () => {
    const html = renderToStaticMarkup(
      createElement(MarkdownPageView, {
        activePage: "faq",
        title: "Frequently Asked Questions",
        subtitle: "Subtitle copy.",
        markdown: `## What is **tShop**?

> Important security note.

- First item
- Second item

\`\`\`bash
sha256sum tshop.apk
\`\`\`

| Check | Status |
| :--- | ---: |
| Signature | Verified |

## What is tShop?

Use [Stats](/stats) or [GitHub](https://github.com/tshop-app/tshop) or [Bad](javascript:alert(1)).`,
      }),
    );

    expect(html).toContain('id="what-is-tshop"');
    expect(html).toContain('id="what-is-tshop-2"');
    expect(html).toContain('href="#what-is-tshop"');
    expect(html).toContain('href="#what-is-tshop-2"');
    expect(html).toContain("<blockquote");
    expect(html).toContain("<ul");
    expect(html).toContain("sha256sum tshop.apk");
    expect(html).toContain("<table");
    expect(html).toContain("text-align:right");
    expect(html).toContain('href="/stats"');
    expect(html).toContain(
      'href="https://github.com/tshop-app/tshop" target="_blank" rel="noreferrer"',
    );
    expect(html).not.toContain("javascript:");
    expect(html).toContain("Bad");
  });

  it("sanitizes link hrefs and rejects unsafe schemes", () => {
    expect(sanitizeMarkdownHref("/security-faq")).toBe("/security-faq");
    expect(sanitizeMarkdownHref("#section-1")).toBe("#section-1");
    expect(sanitizeMarkdownHref("https://example.com/a_(b)")).toBe(
      "https://example.com/a_(b)",
    );
    expect(sanitizeMarkdownHref("mailto:security@example.com")).toBe(
      "mailto:security@example.com",
    );
    expect(sanitizeMarkdownHref("javascript:alert(1)")).toBeNull();
    expect(sanitizeMarkdownHref("data:text/html,boom")).toBeNull();
    expect(sanitizeMarkdownHref("//evil.example/path")).toBeNull();
  });

  it("keeps a single h1 on the page even when markdown source contains an h1 heading", () => {
    const html = renderToStaticMarkup(
      createElement(MarkdownPageView, {
        activePage: "faq",
        title: "Frequently Asked Questions",
        subtitle: "Subtitle copy.",
        markdown:
          "# Top Heading\n\n## Sub Heading\n\nBody with [link](https://example.com).",
      }),
    );

    const h1Matches = html.match(/<h1\b/g) ?? [];
    expect(h1Matches).toHaveLength(1);
    expect(html).toContain('<h2 id="top-heading"');
    expect(html).toContain('<h3 id="sub-heading"');
    expect(html).toContain('target="_blank" rel="noreferrer"');
  });
});

describe("/faq, /security-faq, /privacy, and /impressum SSR pages", () => {
  it("renders /faq with imported faq.md, shared header/footer chrome, and active FAQ nav item", () => {
    const html = renderToStaticMarkup(createElement(FaqPage));

    expect(html).toContain("Frequently Asked Questions");
    expect(html).toContain("Quick Questions");
    expect(html).toContain("ROM Folders &amp; Frontends");
    expect(html).toContain("Cocoon");
    expect(html).toContain("tg-cd");
    expect(html).toContain(
      "What criteria does an app have to meet in order to be included in tShop?",
    );
    expect(html).toContain(
      "Which RetroArch systems and cores does tShop set up automatically?",
    );
    expect(html).toContain("stella_libretro_android.so");
    expect(html).toContain("opera_libretro_android.so");
    expect(html).toContain('href="/faq" class="is-active" aria-current="page"');
    expect(html).toContain('href="/security-faq"');
    expect(html).toContain('href="/suggest"');
    expect(html).toContain('href="/tshop.apk"');
    expect(html).toContain("On this page");
    expect(html).toContain('<footer class="ts-site-footer">');
    expect(html).not.toContain("Download APK");
    expect(html).not.toContain("Public Stats");
    expect(html).not.toContain("fonts.googleapis.com");
  });

  it("renders /security-faq with imported security.md, shared header/footer chrome, and active Security FAQ nav item", () => {
    const html = renderToStaticMarkup(createElement(SecurityFaqPage));

    expect(html).toContain("Security FAQ");
    expect(html).toContain("APK Verification");
    expect(html).toContain("Privacy &amp; Data Collection");
    expect(html).toContain(
      'href="/security-faq" class="is-active" aria-current="page"',
    );
    expect(html).toContain('href="/faq"');
    expect(html).toContain('href="/tshop.apk"');
    expect(html).toContain("On this page");
    expect(html).toContain('<footer class="ts-site-footer">');
    expect(html).not.toContain("Download APK");
    expect(html).not.toContain("Public Stats");
    expect(html).not.toContain("fonts.googleapis.com");
  });

  it("renders /impressum with imported impressum.md, shared header/footer chrome, and operator address", () => {
    const html = renderToStaticMarkup(createElement(ImpressumPage));

    expect(html).toContain("Impressum");
    expect(html).toContain("Anais Betts");
    expect(html).toContain("1887 Whitney Mesa Dr #1023");
    expect(html).toContain("Henderson NV 89014");
    expect(html).toContain("United States");
    expect(html).toContain('href="mailto:support@tshop.dev"');
    expect(html).toContain('href="/impressum"');
    expect(html).toContain('href="/licenses"');
    expect(html).toContain('href="/faq"');
    expect(html).toContain('href="/tshop.apk"');
    expect(html).toContain("On this page");
    expect(html).toContain('<footer class="ts-site-footer">');
    expect(html).not.toContain("Download APK");
    expect(html).not.toContain("Public Stats");
    expect(html).not.toContain("fonts.googleapis.com");
  });

  it("renders /privacy with imported privacy.md, shared header/footer chrome, and data handling disclosures", () => {
    const html = renderToStaticMarkup(createElement(PrivacyPage));

    expect(html).toContain("Privacy Policy");
    expect(html).toContain("Hosting and Operational Logs");
    expect(html).toContain(
      "These logs can include IP addresses, user-agent strings",
    );
    expect(html).toContain("Reports are uploaded only with your approval.");
    expect(html).toContain("first successful daily cleanup");
    expect(html).toContain("30 days");
    expect(html).toContain("Anais Betts");
    expect(html).toContain('href="mailto:support@tshop.dev"');
    expect(html).toContain('href="/privacy"');
    expect(html).toContain('href="/impressum"');
    expect(html).toContain('href="/security-faq"');
    expect(html).toContain('href="/stats"');
    expect(html).toContain('href="/tshop.apk"');
    expect(html).toContain("On this page");
    expect(html).toContain('<footer class="ts-site-footer">');
    expect(html).not.toContain("Download APK");
    expect(html).not.toContain("Public Stats");
    expect(html).not.toContain("fonts.googleapis.com");
  });
});
