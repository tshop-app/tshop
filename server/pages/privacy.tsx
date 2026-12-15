import privacyMarkdown from "../content/privacy.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function PrivacyPage() {
  return (
    <MarkdownPageView
      activePage="privacy"
      title="Privacy Policy"
      subtitle="What data tShop captures, how Cloudflare Observability is configured, and your privacy rights."
      markdown={privacyMarkdown}
      relatedLink={{
        label: "Security FAQ →",
        href: SITE_LINKS.securityFaq,
      }}
    />
  );
}
