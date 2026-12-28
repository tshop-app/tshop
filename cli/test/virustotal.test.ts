import { expect, it } from "bun:test";
import { sha256Hex } from "@tshop/shared";
import { scanVirusTotal } from "../src/apk/virustotal";

const api = "https://www.virustotal.com/api/v3";
const bytes = new Uint8Array([0x50, 0x4b, 3, 4]);
const hash = sha256Hex(bytes);

it("submits only an unknown APK and checks the completed analysis against its digest", async () => {
  const calls: Array<string> = [];
  let upload: FormData | undefined;
  const result = await scanVirusTotal(
    {
      apiKey: "test",
      fetchFn: async (url, init) => {
        calls.push(`${init.method} ${url}`);
        expect(new Headers(init.headers).get("x-apikey")).toBe("test");
        expect(init.redirect).toBe("error");
        if (calls.length === 1) {
          return new Response(null, { status: 404 });
        }
        if (init.method === "POST") {
          upload = await new Request(url, init).formData();
          return Response.json({ data: { id: "scan-id" } });
        }
        return Response.json({
          data: {
            attributes: {
              status: "completed",
              stats: {
                malicious: 0,
                suspicious: 3,
                harmless: 0,
                undetected: 62,
              },
            },
          },
          meta: { file_info: { sha256: hash } },
        });
      },
    },
    hash,
    bytes,
  );
  expect(calls).toEqual([
    `GET ${api}/files/${hash}`,
    `POST ${api}/files`,
    `GET ${api}/analyses/scan-id`,
  ]);
  const file = upload?.get("file");
  if (!file || typeof file === "string") {
    throw new Error("Missing file");
  }
  expect(new Uint8Array(await file.arrayBuffer())).toEqual(bytes);
  expect(result.reason).toBe("virustotal_detections");
});

it("does not submit APKs on rate limits, mismatched hashes or unusable reports", async () => {
  for (const response of [
    new Response(null, { status: 429 }),
    Response.json(null),
    Response.json({
      data: { id: hash, attributes: { last_analysis_stats: {} } },
    }),
    Response.json({
      data: {
        id: hash,
        attributes: {
          last_analysis_stats: {
            malicious: 0,
            suspicious: 0,
            harmless: 0,
            undetected: 0,
          },
        },
      },
    }),
    Response.json({
      data: {
        id: "wrong",
        attributes: {
          last_analysis_stats: {
            malicious: 0,
            suspicious: 0,
            harmless: 0,
            undetected: 65,
          },
        },
      },
    }),
  ]) {
    let calls = 0;
    const result = await scanVirusTotal(
      {
        apiKey: "test",
        fetchFn: async () => {
          calls++;
          return response;
        },
      },
      hash,
      bytes,
    );
    expect(calls).toBe(1);
    expect(result.reason).toBe("virustotal_unavailable");
  }
});

it("never sends large APKs or credentials to an untrusted upload URL", async () => {
  const calls: Array<string> = [];
  const result = await scanVirusTotal(
    {
      apiKey: "test",
      fetchFn: async (url) => {
        calls.push(url);
        return calls.length === 1
          ? new Response(null, { status: 404 })
          : Response.json({
              data: "https://www.virustotal.com.invalid/upload",
            });
      },
    },
    hash,
    new Uint8Array(32_000_001),
  );
  expect(calls).toEqual([`${api}/files/${hash}`, `${api}/files/upload_url`]);
  expect(result.reason).toBe("virustotal_unavailable");
});
