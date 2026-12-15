import { isValidSlug } from "@tshop/shared";
import { defineHandler } from "void";
import { jsonResponse } from "../../src/http";

// Only rewrite Flutter routes. Other requests go to the original static
// asset path, so a missing script or image never returns HTML.
export const GET = defineHandler((c) => {
  const url = URL.parse(c.req.url);
  if (!url) {
    return jsonResponse({ error: "invalid_url" }, 400);
  }
  const path = url.pathname.slice("/demo/".length);
  if (
    !isValidSlug(path) &&
    !/^app\/[\w.]+(?:\/screenshots\/\d+)?$/.test(path)
  ) {
    return c.env.ASSETS.fetch(c.req.raw);
  }

  url.pathname = "/demo/";
  return c.env.ASSETS.fetch(new Request(url, c.req.raw));
});
