import impressumMarkdown from "../content/impressum.md?raw";
import "../src/faq-ui/faq.css";
import { MarkdownPageView } from "../src/faq-ui/MarkdownPageView";
import { SITE_LINKS } from "../src/site-ui/siteConfig";

export default function ImpressumPage() {
  return (
    <MarkdownPageView
      activePage="impressum"
      title="Impressum"
      subtitle="Legal notice identifying the operator of tShop."
      markdown={impressumMarkdown}
      relatedLink={{
        label: "Licenses →",
        href: SITE_LINKS.licenses,
      }}
    />
  );
}
