import faqMarkdown from "../content/faq.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function FaqPage() {
  return (
    <MarkdownPageView
      activePage="faq"
      title={
        <fbt desc="Hero title of the general frequently asked questions page about installing and using tShop">
          Frequently Asked Questions
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the general FAQ page. Keep 'tShop' unchanged. Android handhelds are gaming devices that run Android.">
          Common questions about installing, updating, and using tShop on
          Android handhelds.
        </fbt>
      }
      markdown={faqMarkdown}
      relatedLink={{
        label: (
          <fbt desc="Hero action link on the general FAQ page pointing to the Security FAQ. Keep the trailing arrow as a visual cue that the link goes to another page.">
            Security FAQ →
          </fbt>
        ),
        href: SITE_LINKS.securityFaq,
      }}
    />
  );
}
