import { useShared } from "@void/react";
import type { ReactNode } from "react";
import { ClientLocaleProvider } from "../src/i18n/runtime";
import "../src/site-ui/site.css";

export default function RootLayout({ children }: { children: ReactNode }) {
  const shared = useShared();
  return (
    <ClientLocaleProvider initial={shared?.i18n}>
      {children}
    </ClientLocaleProvider>
  );
}
