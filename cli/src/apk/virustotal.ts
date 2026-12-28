import { setTimeout as sleep } from "node:timers/promises";
import { isUnknownJsonObject } from "../args";

const API = "https://www.virustotal.com/api/v3";

export interface VirusTotalOptions {
  apiKey: string | undefined;
  fetchFn: (url: string, init: RequestInit) => Promise<Response>;
}

function unavailable(message: string) {
  return { reason: "virustotal_unavailable", message };
}

function object(value: unknown) {
  if (!isUnknownJsonObject(value)) {
    throw new Error("Invalid VirusTotal response");
  }
  return value;
}

function count(value: unknown) {
  if (typeof value !== "number" || !Number.isSafeInteger(value) || value < 0) {
    throw new Error("Invalid engine count");
  }
  return value;
}

function verdict(value: unknown) {
  const stats = object(value);
  const malicious = count(stats.malicious);
  const suspicious = count(stats.suspicious);
  const harmless = count(stats.harmless);
  const undetected = count(stats.undetected);
  const total = malicious + suspicious + harmless + undetected;
  if (total === 0) {
    return unavailable("No usable engine results");
  }
  return {
    malicious,
    suspicious,
    total,
    reason: malicious + suspicious >= 3 ? "virustotal_detections" : null,
    message: `${malicious} malicious, ${suspicious} suspicious out of ${total} engines`,
  };
}

export async function scanVirusTotal(
  { apiKey, fetchFn }: VirusTotalOptions,
  sha256: string,
  bytes: Uint8Array<ArrayBuffer>,
) {
  const key = apiKey?.trim() ?? "";
  if (!key) {
    return unavailable("VIRUSTOTAL_API_KEY not configured");
  }

  const signal = AbortSignal.timeout(300_000);
  async function request(url: string, body?: FormData) {
    const init: RequestInit = {
      method: body ? "POST" : "GET",
      headers: { "x-apikey": key },
      redirect: "error",
      signal,
      body,
    };
    let response = await fetchFn(url, init);
    // A lookup, large-file URL, upload and first poll can use a whole
    // minute's quota. Retry only analysis reads, never the submission.
    if (response.status === 429 && url.startsWith(`${API}/analyses/`)) {
      await sleep(60_000, undefined, { signal });
      response = await fetchFn(url, init);
    }
    if (response.status === 404 && url === `${API}/files/${sha256}`) {
      return undefined;
    }
    if (!response.ok) {
      throw new Error(`HTTP ${response.status}`);
    }
    return object(await response.json());
  }

  try {
    const report = await request(`${API}/files/${sha256}`);
    if (report !== undefined) {
      const file = object(report.data);
      if (file.id !== sha256) {
        return unavailable("Report hash mismatch");
      }
      return verdict(object(file.attributes).last_analysis_stats);
    }

    if (bytes.length > 650_000_000) {
      return unavailable("APK exceeds VirusTotal upload limit");
    }
    let uploadUrl = `${API}/files`;
    if (bytes.length >= 32_000_000) {
      const result = await request(`${API}/files/upload_url`);
      if (typeof result?.data !== "string") {
        return unavailable("Missing upload URL");
      }
      const url = new URL(result.data);
      if (
        url.protocol !== "https:" ||
        !url.hostname.endsWith(".virustotal.com")
      ) {
        return unavailable("Invalid VirusTotal upload URL");
      }
      uploadUrl = url.href;
    }

    const form = new FormData();
    form.set(
      "file",
      new Blob([bytes], { type: "application/vnd.android.package-archive" }),
      `${sha256}.apk`,
    );
    const submission = await request(uploadUrl, form);
    const id = object(submission?.data).id;
    if (typeof id !== "string" || !id) {
      return unavailable("Missing analysis ID");
    }

    while (!signal.aborted) {
      const analysis = await request(
        `${API}/analyses/${encodeURIComponent(id)}`,
      );
      const { status, stats } = object(object(analysis?.data).attributes);
      if (status === "completed") {
        if (object(object(analysis?.meta).file_info).sha256 !== sha256) {
          return unavailable("Analysis hash mismatch");
        }
        return verdict(stats);
      }
      if (status !== "queued" && status !== "in-progress") {
        return unavailable("Unexpected analysis status");
      }
      await sleep(16_000, undefined, { signal });
    }
    return unavailable("Scan timed out");
  } catch (error) {
    // Never persist request headers, signed upload URLs, or raw provider errors.
    if (signal.aborted) {
      return unavailable("Scan timed out");
    }
    return unavailable(
      error instanceof Error && /^HTTP \d{3}$/.test(error.message)
        ? error.message
        : "Request failed or report incomplete",
    );
  }
}
