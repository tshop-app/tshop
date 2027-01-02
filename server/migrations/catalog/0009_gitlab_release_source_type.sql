-- Allow 'gitlab_release' in apps.source_type CHECK constraint.

PRAGMA defer_foreign_keys = ON;

CREATE TABLE apps_new (
  package_name TEXT PRIMARY KEY,
  slug TEXT NOT NULL UNIQUE,
  status TEXT NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'published', 'delisted')),
  rehost_mode TEXT NOT NULL CHECK (rehost_mode IN ('rehost', 'landing')),
  landing_reason_i18n TEXT,
  landing_url TEXT,
  name_i18n TEXT NOT NULL,
  summary_i18n TEXT NOT NULL,
  description_i18n TEXT NOT NULL,
  compat_notes_i18n TEXT,
  publisher TEXT NOT NULL,
  homepage_url TEXT NOT NULL,
  primary_category TEXT NOT NULL REFERENCES categories(id),
  search_tags TEXT NOT NULL DEFAULT '[]',
  capabilities TEXT NOT NULL DEFAULT '[]',
  backdrop_colors TEXT NOT NULL,
  backdrop_angle REAL NOT NULL DEFAULT 160,
  icon_scale REAL NOT NULL DEFAULT 1.0,
  seed_rank INTEGER NOT NULL,
  editorial_pin INTEGER,
  source_type TEXT NOT NULL CHECK (source_type IN ('github_release', 'gitlab_release', 'json_feed', 'html_links', 'direct_url', 'custom', 'none')),
  source_config TEXT NOT NULL DEFAULT '{}',
  license_spdx TEXT NOT NULL,
  license_notes TEXT,
  approved_release_id INTEGER REFERENCES releases(id),
  previous_release_id INTEGER REFERENCES releases(id),
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  github_stars INTEGER CHECK (github_stars IS NULL OR github_stars >= 0),
  github_stars_updated_at TEXT
);

INSERT INTO apps_new (
  package_name,
  slug,
  status,
  rehost_mode,
  landing_reason_i18n,
  landing_url,
  name_i18n,
  summary_i18n,
  description_i18n,
  compat_notes_i18n,
  publisher,
  homepage_url,
  primary_category,
  search_tags,
  capabilities,
  backdrop_colors,
  backdrop_angle,
  icon_scale,
  seed_rank,
  editorial_pin,
  source_type,
  source_config,
  license_spdx,
  license_notes,
  approved_release_id,
  previous_release_id,
  created_at,
  updated_at,
  github_stars,
  github_stars_updated_at
)
SELECT
  package_name,
  slug,
  status,
  rehost_mode,
  landing_reason_i18n,
  landing_url,
  name_i18n,
  summary_i18n,
  description_i18n,
  compat_notes_i18n,
  publisher,
  homepage_url,
  primary_category,
  search_tags,
  capabilities,
  backdrop_colors,
  backdrop_angle,
  icon_scale,
  seed_rank,
  editorial_pin,
  source_type,
  source_config,
  license_spdx,
  license_notes,
  approved_release_id,
  previous_release_id,
  created_at,
  updated_at,
  github_stars,
  github_stars_updated_at
FROM apps;

DROP TABLE apps;
ALTER TABLE apps_new RENAME TO apps;

CREATE INDEX IF NOT EXISTS idx_apps_status ON apps(status);
CREATE INDEX IF NOT EXISTS idx_apps_category_status ON apps(primary_category, status);

PRAGMA defer_foreign_keys = OFF;
