import { readFileSync } from "node:fs";
import { describe, expect, it, vi } from "vite-plus/test";
import retention, { cron } from "../crons/retention";
import { handleRunGc } from "../src/admin/routes/gc";
import { createTestHarness } from "./mocks";
import type { TestHarness } from "./mocks";

const NOW = new Date("2026-12-27T00:00:00.000Z");
const CUTOFF = new Date("2026-11-27T00:00:00.000Z");
const CONTROLLER: ScheduledController = {
  cron,
  scheduledTime: NOW.getTime(),
  noRetry() {},
};

describe("scheduled data retention", () => {
  it("deletes reports at 30 days since receipt without publishing or catalog GC", async () => {
    const harness = createTestHarness();
    seedCrash(harness, "expired", "2026-11-01T00:00:00.000Z");
    seedCrash(harness, "boundary", CUTOFF.toISOString());
    seedCrash(harness, "recent", "2026-11-27T00:00:00.001Z");
    seedCrash(harness, "received today", NOW.toISOString());
    const apkListing = vi.spyOn(harness.apksBucket, "list");

    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());

    expect(crashSummaries(harness)).toEqual(["recent", "received today"]);
    expect(apkListing).not.toHaveBeenCalled();
    expect(
      harness.catalogDb.queryRows("SELECT * FROM publish_history"),
    ).toEqual([]);

    // Repeated invocations are harmless; the original occurrence date is not the cutoff.
    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());
    expect(crashSummaries(harness)).toEqual(["recent", "received today"]);
  });

  it("removes legacy diagnostic copies from deletion audits, including restored rows", async () => {
    const harness = createTestHarness();
    harness.catalogDb.exec(`
      INSERT INTO audit_log (actor, action, target_type, target_id, diff_json, created_at)
      VALUES
        ('operator', 'crash_report.delete', 'crash_report', '1',
          '{"errorSummary":"private folder","crashKind":"dart","appVersionCode":1}',
          '2026-10-01T00:00:00.000Z'),
        ('operator', 'app.update', 'app', 'example',
          '{"name":"Keep this unrelated audit"}', '2026-10-01T00:00:00.000Z');
    `);

    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());
    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());

    expect(
      harness.catalogDb.queryRows(
        "SELECT actor, action, target_id, diff_json FROM audit_log ORDER BY id",
      ),
    ).toEqual([
      {
        actor: "operator",
        action: "crash_report.delete",
        target_id: "1",
        diff_json: "{}",
      },
      {
        actor: "operator",
        action: "app.update",
        target_id: "example",
        diff_json: '{"name":"Keep this unrelated audit"}',
      },
    ]);
  });

  it("expires even sparse backups by actual upload age and preserves newer objects", async () => {
    const harness = createTestHarness();
    harness.assetsBucket.seed(
      "backups/2026-11-01/catalog.sql",
      "old audit copy",
      undefined,
      {},
      new Date("2026-11-01T00:00:00.000Z"),
    );
    harness.assetsBucket.seed(
      "backups/2026-11-27/analytics.json",
      "boundary",
      undefined,
      {},
      CUTOFF,
    );
    harness.assetsBucket.seed(
      "backups/2026-11-27/catalog.json",
      "not yet expired",
      undefined,
      {},
      new Date(CUTOFF.getTime() + 1),
    );
    // A replacement upload has its own age, independent of the directory name.
    harness.assetsBucket.seed(
      "backups/2026-10-01/catalog.sql",
      "new upload",
      undefined,
      {},
      NOW,
    );
    harness.assetsBucket.seed("public/catalog/catalog-live.json", "keep");

    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());

    expect(harness.assetsBucket.keys()).toEqual([
      "backups/2026-10-01/catalog.sql",
      "backups/2026-11-27/catalog.json",
      "public/catalog/catalog-live.json",
    ]);
  });

  it("still deletes crashes if backup cleanup fails, reports failure and succeeds on retry", async () => {
    const harness = createTestHarness();
    seedCrash(harness, "expired", CUTOFF.toISOString());
    harness.assetsBucket.seed("backups/2026-01-01/catalog.sql", "old");
    const listing = vi
      .spyOn(harness.assetsBucket, "list")
      .mockRejectedValueOnce(new Error("R2 unavailable"));

    await expect(
      retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext()),
    ).rejects.toThrow("R2 unavailable");
    expect(crashSummaries(harness)).toEqual([]);
    expect(harness.assetsBucket.keys()).toHaveLength(1);

    await retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext());
    expect(harness.assetsBucket.keys()).toEqual([]);
    listing.mockRestore();
  });

  it("does not swallow database cleanup failures", async () => {
    const harness = createTestHarness();
    const prepare = vi
      .spyOn(harness.catalogDb, "prepare")
      .mockImplementationOnce(() => {
        throw new Error("D1 unavailable");
      });

    await expect(
      retention(CONTROLLER, harness.env, harness.ctx.asExecutionContext()),
    ).rejects.toThrow("D1 unavailable");
    prepare.mockRestore();
  });

  it("manual GC also deletes expired crashes before unrelated R2 work can fail", async () => {
    const harness = createTestHarness();
    seedCrash(harness, "expired", "2000-01-01T00:00:00.000Z");
    const listing = vi
      .spyOn(harness.apksBucket, "list")
      .mockRejectedValue(new Error("APK bucket unavailable"));
    const request = new Request("https://tshop.example/api/admin/gc", {
      method: "POST",
      body: JSON.stringify({ dryRun: true }),
    });
    const auth = {
      actor: "operator",
      authKind: "ci_client_release" as const,
      expiresAt: null,
    };

    await expect(handleRunGc(request, harness.env, auth)).rejects.toThrow(
      "APK bucket unavailable",
    );
    expect(crashSummaries(harness)).toEqual(["expired"]);

    await expect(
      handleRunGc(
        new Request("https://tshop.example/api/admin/gc", { method: "POST" }),
        harness.env,
        auth,
      ),
    ).rejects.toThrow("APK bucket unavailable");
    expect(crashSummaries(harness)).toEqual([]);
    listing.mockRestore();
  });

  it("configures the same daily midnight UTC schedule in both deploy targets", () => {
    expect(cron).toBe("0 0 * * *");
    for (const config of ["wrangler.prod.jsonc", "wrangler.staging.jsonc"]) {
      const source = readFileSync(
        new URL(`../${config}`, import.meta.url),
        "utf8",
      );
      expect(source).toContain(`"crons": ["${cron}"]`);
    }
  });
});

function seedCrash(
  harness: TestHarness,
  summary: string,
  createdAt: string,
): void {
  harness.catalogDb.exec(`
    INSERT INTO crash_reports
      (crash_kind, error_summary, error_message, logcat_source, platform, occurred_at, created_at)
    VALUES ('dart', '${summary}', '${summary}', 'talker', 'android',
      '2000-01-01T00:00:00.000Z', '${createdAt}');
  `);
}

function crashSummaries(harness: TestHarness): Array<string> {
  return harness.catalogDb
    .queryRows<{ error_summary: string }>(
      "SELECT error_summary FROM crash_reports ORDER BY id",
    )
    .map((row) => row.error_summary);
}
