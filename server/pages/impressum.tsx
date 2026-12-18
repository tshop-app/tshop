import impressumMarkdown from "../content/impressum.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function ImpressumPage() {
  return (
    <MarkdownPageView
      activePage="impressum"
      title={
        <fbt desc="Hero title of the German legal notice page. Keep 'Impressum' untranslated; it is the legally recognized name of this page.">
          Impressum
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the Impressum (legal notice) page. Keep 'tShop' unchanged.">
          Legal notice identifying the operator of tShop.
        </fbt>
      }
      markdown={impressumMarkdown}
      relatedLink={{
        label: (
          <fbt desc="Hero action link on the Impressum page pointing to the open-source licenses page. Keep the trailing arrow as a visual cue that the link goes to another page.">
            Licenses →
          </fbt>
        ),
        href: SITE_LINKS.licenses,
      }}
    />
  );
}
