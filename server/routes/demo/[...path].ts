import { defineHandler } from "void";
import { jsonResponse } from "../../src/http";

export const GET = defineHandler((c) => {
  const url = URL.parse(c.req.url);
  if (!url) {
    return jsonResponse({ error: "invalid_url" }, 400);
  }
  const rest = url.pathname.slice("/demo/".length);
  return c.redirect(`/app/${rest}${url.search}`, 301);
});
