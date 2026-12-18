import securityMarkdown from "../content/security.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function SecurityFaqPage() {
  return (
    <MarkdownPageView
      activePage="security-faq"
      title={
        <fbt desc="Hero title of the Security FAQ page about APK verification and privacy">
          Security FAQ
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the Security FAQ page. APK is the Android package format. Keep 'tShop' unchanged.">
          How tShop verifies APKs, handles updates, and protects your privacy.
        </fbt>
      }
      markdown={securityMarkdown}
      relatedLink={{
        label: (
          <fbt desc="Hero action link on the Security FAQ page pointing back to the general FAQ. Keep the trailing arrow as a visual cue that the link goes to another page.">
            General FAQ →
          </fbt>
        ),
        href: SITE_LINKS.faq,
      }}
    />
  );
}
