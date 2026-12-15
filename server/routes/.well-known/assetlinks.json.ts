import { defineHandler } from "void";
import { jsonResponse } from "../../src/http";

// Both distributed APKs use the same release certificate (apksigner verify --print-certs).
const RELEASE_CERT_SHA256 =
  "5B:D4:BD:25:7B:71:F6:60:D7:7E:3E:50:06:9F:93:FA:FD:3D:CE:D9:9B:C8:19:74:7B:A9:9B:72:DB:E2:29:F6";

export const GET = defineHandler((c) => {
  const env = c.env.TSHOP_ENV;
  if (env !== "production" && env !== "staging") {
    return jsonResponse([]);
  }
  return jsonResponse(
    [
      {
        relation: ["delegate_permission/common.handle_all_urls"],
        target: {
          namespace: "android_app",
          package_name:
            env === "production"
              ? "dev.anais.tshop"
              : "dev.anais.tshop.staging",
          sha256_cert_fingerprints: [RELEASE_CERT_SHA256],
        },
      },
    ],
    200,
    { "Cache-Control": "public, max-age=3600" },
  );
});
