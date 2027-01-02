import { describe, expect, it } from "bun:test";
import type {
  AdminReleaseVariant,
  AdminReleaseWithVariants,
} from "../../../shared/src/index";
import {
  evaluateUpstreamApp,
  fetchGitlabReleases,
  normalizeGitlabReleases,
  parseGitlabDownloadAsset,
  parseGitlabRepoFromUrl,
  parseGitlabRepoValue,
  resolveReleaseSource,
  summarizeApprovedRelease,
  type BaseAppReport,
  type GitlabRelease,
} from "./check-updates";

function makeVariant(upstreamUrl: string): AdminReleaseVariant {
  return {
    id: 1,
    releaseId: 10,
    sha256: "a".repeat(64),
    sizeBytes: 125_000_000,
    abis: ["arm64-v8a"],
    minSdk: 26,
    targetSdk: 34,
    label: null,
    note: null,
    upstreamUrl,
    r2Key: `${"a".repeat(64)}.apk`,
    r2Present: true,
    r2GcAfter: null,
  };
}

function makeRelease(
  overrides: Partial<AdminReleaseWithVariants> & {
    variants: Array<AdminReleaseVariant>;
  },
): AdminReleaseWithVariants {
  return {
    id: 10,
    packageName: "com.droiddeck.launcher",
    versionCode: 23,
    versionName: "0.9.0",
    releasedAt: "2026-12-24T20:51:06Z",
    changelog: { en: ["Initial release"] },
    state: "approved",
    variantsAreUserChoice: false,
    validationReport: {},
    quarantineReasons: null,
    promotedBy: "admin@example.com",
    supersededAt: null,
    createdAt: "2026-12-24T23:53:28Z",
    ...overrides,
  };
}

const DROIDDECK_RELEASES: Array<GitlabRelease> = [
  {
    name: "DroidDeck 0.9.3 (upcoming)",
    tag_name: "0.9.3",
    created_at: "2027-01-02T00:00:00Z",
    released_at: "2027-01-10T00:00:00Z",
    upcoming_release: true,
    assets: {
      links: [
        {
          name: "DroidDeck-0.9.3.apk",
          url: "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.3/DroidDeck-0.9.3.apk",
          direct_asset_url:
            "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.3/downloads/DroidDeck-0.9.3.apk",
        },
      ],
    },
    _links: {
      self: "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.3",
    },
  },
  {
    name: "DroidDeck 0.9.2",
    tag_name: "0.9.2",
    created_at: "2026-12-31T20:21:36.796Z",
    released_at: "2026-12-31T20:21:36.796Z",
    upcoming_release: false,
    assets: {
      links: [
        {
          name: "SHA256SUMS.txt",
          url: "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.2/SHA256SUMS.txt",
          direct_asset_url:
            "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/SHA256SUMS.txt",
        },
        {
          name: "DroidDeck-0.9.2-ludashi.apk",
          url: "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.2/DroidDeck-0.9.2-ludashi.apk",
          direct_asset_url:
            "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2-ludashi.apk",
        },
        {
          name: "DroidDeck-0.9.2.apk",
          url: "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.2/DroidDeck-0.9.2.apk",
          direct_asset_url:
            "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2.apk",
        },
      ],
    },
    _links: {
      self: "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2",
    },
  },
  {
    name: "0.9.0",
    tag_name: "0.9.0",
    created_at: "2026-12-28T22:38:08.197Z",
    released_at: "2026-12-28T22:38:08.197Z",
    upcoming_release: false,
    assets: {
      links: [
        {
          name: "DroidDeck-0.9.0.apk",
          url: "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.0/DroidDeck-0.9.0.apk",
          direct_asset_url:
            "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.0/downloads/DroidDeck-0.9.0.apk",
        },
      ],
    },
    _links: {
      self: "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.0",
    },
  },
];

describe("GitLab release parsing and resolution", () => {
  it("parses GitLab project URLs including subgroups, release paths, and custom hosts", () => {
    expect(
      parseGitlabRepoFromUrl("https://gitlab.com/droiddeck/DroidDeck"),
    ).toEqual({ host: "gitlab.com", repo: "droiddeck/DroidDeck" });
    expect(
      parseGitlabRepoFromUrl(
        "https://www.gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2",
      ),
    ).toEqual({ host: "gitlab.com", repo: "droiddeck/DroidDeck" });
    expect(
      parseGitlabRepoFromUrl("https://gitlab.com/group/subgroup/app.git"),
    ).toEqual({ host: "gitlab.com", repo: "group/subgroup/app" });
    expect(
      parseGitlabRepoFromUrl("https://gitlab.com/explore/projects"),
    ).toBeNull();
    expect(
      parseGitlabRepoFromUrl("https://gitlab.example.org/team/app"),
    ).toBeNull();
    expect(
      parseGitlabRepoFromUrl("https://gitlab.example.org/team/app/-/releases", {
        allowCustomHost: true,
      }),
    ).toEqual({ host: "gitlab.example.org", repo: "team/app" });
  });

  it("parses sourceConfig.repo values for gitlab.com and custom hosts", () => {
    expect(parseGitlabRepoValue("droiddeck/DroidDeck")).toEqual({
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
    });
    expect(
      parseGitlabRepoValue("team/sub/app", "https://code.example.org"),
    ).toEqual({
      host: "code.example.org",
      repo: "team/sub/app",
    });
    expect(
      parseGitlabRepoValue("https://gitlab.com/droiddeck/DroidDeck/-/releases"),
    ).toEqual({
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
    });
  });

  it("parses GitLab direct release downloads and generic package registry URLs", () => {
    const direct = parseGitlabDownloadAsset(
      makeVariant(
        "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2.apk",
      ),
    );
    expect(direct).toMatchObject({
      provider: "gitlab",
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
      tag: "0.9.2",
      assetName: "DroidDeck-0.9.2.apk",
    });

    const genericPkg = parseGitlabDownloadAsset(
      makeVariant(
        "https://gitlab.com/api/v4/projects/90847798/packages/generic/release-files/0.9.2/DroidDeck-0.9.2.apk",
      ),
    );
    expect(genericPkg).toMatchObject({
      provider: "gitlab",
      host: "gitlab.com",
      repo: null,
      tag: "0.9.2",
      assetName: "DroidDeck-0.9.2.apk",
    });
  });

  it("resolves gitlab_release sources and auto-detects gitlab.com for sourceType=none", () => {
    const migratedFromGithub = summarizeApprovedRelease(
      { approvedReleaseId: 10, sourceType: "gitlab_release" },
      [
        makeRelease({
          variants: [
            makeVariant(
              "https://github.com/Droid-Deck/DroidDeck/releases/download/0.9.0/DroidDeck-0.9.0.apk",
            ),
          ],
        }),
      ],
    );
    // Must not accidentally pick the old GitHub variant repo for gitlab_release.
    const resolved = resolveReleaseSource(
      {
        sourceType: "gitlab_release",
        sourceConfig: {
          assetRegex: "^DroidDeck-\\d+\\.\\d+\\.\\d+\\.apk$",
        },
        homepageUrl: "https://gitlab.com/droiddeck/DroidDeck",
      },
      migratedFromGithub,
    );
    expect(resolved.source).toEqual({
      provider: "gitlab",
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
      origin: "homepageUrl",
      includePrereleases: false,
      assetRegex: "^DroidDeck-\\d+\\.\\d+\\.\\d+\\.apk$",
    });

    const autoDetected = resolveReleaseSource(
      {
        sourceType: "none",
        sourceConfig: {},
        homepageUrl: "https://gitlab.com/droiddeck/DroidDeck",
      },
      null,
    );
    expect(autoDetected.source).toMatchObject({
      provider: "gitlab",
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
      origin: "homepageUrl",
    });
  });
});

describe("GitLab release fetching and evaluation", () => {
  it("fetches releases with encoded project path and optional PRIVATE-TOKEN", async () => {
    let seenUrl = "";
    let seenToken: string | null = null;
    const mockFetch: typeof fetch = (async (input, init) => {
      seenUrl = String(input);
      seenToken = new Headers(init?.headers).get("PRIVATE-TOKEN");
      return new Response(JSON.stringify(DROIDDECK_RELEASES), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }) as typeof fetch;

    const result = await fetchGitlabReleases(
      "gitlab.com",
      "droiddeck/DroidDeck",
      mockFetch,
      "glpat-test",
    );
    expect(seenUrl).toBe(
      "https://gitlab.com/api/v4/projects/droiddeck%2FDroidDeck/releases?per_page=15",
    );
    expect(seenToken).toBe("glpat-test");
    expect(result.ok).toBe(true);
    if (result.ok) {
      expect(result.releases).toHaveLength(3);
      expect(result.releases[0]?.draft).toBe(true);
      expect(result.releases[1]?.tagName).toBe("0.9.2");
      expect(result.releases[1]?.assets.map((a) => a.name)).toEqual([
        "SHA256SUMS.txt",
        "DroidDeck-0.9.2-ludashi.apk",
        "DroidDeck-0.9.2.apk",
      ]);
    }
  });

  it("reports HTTP error details cleanly from GitLab", async () => {
    const mockFetch: typeof fetch = (async () =>
      new Response(JSON.stringify({ message: "404 Project Not Found" }), {
        status: 404,
      })) as typeof fetch;

    const result = await fetchGitlabReleases(
      "gitlab.com",
      "missing/project",
      mockFetch,
      "",
    );
    expect(result).toEqual({
      ok: false,
      provider: "gitlab",
      host: "gitlab.com",
      repo: "missing/project",
      error: "HTTP 404: 404 Project Not Found",
    });
  });

  it("skips upcoming releases, applies assetRegex, and flags newer_tag vs tag_match", () => {
    const normalized = normalizeGitlabReleases(
      DROIDDECK_RELEASES,
      "gitlab.com",
      "droiddeck/DroidDeck",
    );
    const source = {
      provider: "gitlab" as const,
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
      origin: "sourceConfig" as const,
      includePrereleases: false,
      assetRegex: "^DroidDeck-\\d+\\.\\d+\\.\\d+\\.apk$",
    };
    const repoResult = {
      ok: true as const,
      provider: "gitlab" as const,
      host: "gitlab.com",
      repo: "droiddeck/DroidDeck",
      releases: normalized,
    };

    const oldStoreRelease = summarizeApprovedRelease(
      { approvedReleaseId: 10, sourceType: "gitlab_release" },
      [
        makeRelease({
          versionName: "0.9.0",
          variants: [
            makeVariant(
              "https://github.com/Droid-Deck/DroidDeck/releases/download/0.9.0/DroidDeck-0.9.0.apk",
            ),
          ],
        }),
      ],
    );
    const baseOutdated: BaseAppReport = {
      packageName: "com.droiddeck.launcher",
      slug: "droiddeck",
      name: "DroidDeck",
      status: "published",
      sourceType: "gitlab_release",
      homepageUrl: "https://gitlab.com/droiddeck/DroidDeck",
      currentRelease: oldStoreRelease,
    };

    const outdatedEval = evaluateUpstreamApp(baseOutdated, source, repoResult);
    expect(outdatedEval.kind).toBe("outOfDate");
    if (outdatedEval.kind === "outOfDate") {
      expect(outdatedEval.report.reason).toBe("newer_tag");
      expect(outdatedEval.report.latestRelease.tagName).toBe("0.9.2");
      expect(outdatedEval.report.latestRelease.matchingAssets).toEqual([
        "DroidDeck-0.9.2.apk",
      ]);
      expect(outdatedEval.report.latestRelease.htmlUrl).toBe(
        "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2",
      );
    }

    const currentStoreRelease = summarizeApprovedRelease(
      { approvedReleaseId: 10, sourceType: "gitlab_release" },
      [
        makeRelease({
          versionName: "0.9.2",
          releasedAt: "2026-12-31T20:21:36.796Z",
          variants: [
            makeVariant(
              "https://gitlab.com/droiddeck/DroidDeck/-/releases/0.9.2/downloads/DroidDeck-0.9.2.apk",
            ),
          ],
        }),
      ],
    );
    const upToDateEval = evaluateUpstreamApp(
      { ...baseOutdated, currentRelease: currentStoreRelease },
      source,
      repoResult,
    );
    expect(upToDateEval.kind).toBe("upToDate");
    if (upToDateEval.kind === "upToDate") {
      expect(upToDateEval.report.reason).toBe("tag_match");
    }
  });
});
