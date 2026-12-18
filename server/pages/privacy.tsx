import privacyMarkdown from "../content/privacy.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function PrivacyPage() {
  return (
    <MarkdownPageView
      activePage="privacy"
      title={
        <fbt desc="Hero title of the privacy policy page covering telemetry, crash reports, and Cloudflare Observability">
          Privacy Policy
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the privacy policy page. 'Cloudflare Observability' is a product name and should stay recognizable. Keep 'tShop' unchanged.">
          What data tShop captures, how Cloudflare Observability is configured,
          and your privacy rights.
        </fbt>
      }
      markdown={privacyMarkdown}
      relatedLink={{
        label: (
          <fbt desc="Hero action link on the privacy policy page pointing to the Security FAQ. Keep the trailing arrow as a visual cue that the link goes to another page.">
            Security FAQ →
          </fbt>
        ),
        href: SITE_LINKS.securityFaq,
      }}
    />
  );
}
