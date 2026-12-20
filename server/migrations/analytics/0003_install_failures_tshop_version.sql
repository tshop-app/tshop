-- Add tshop_version to install_failures so operators can see whether newer
-- tShop releases resolve specific install failure modes.
-- SQLite requires recreating the table to include the new column in the
-- composite PRIMARY KEY used by the daily UPSERT.

CREATE TABLE install_failures_new (
  package_name TEXT NOT NULL,
  sha256 TEXT NOT NULL DEFAULT '',
  utc_day TEXT NOT NULL,
  intent TEXT NOT NULL CHECK(intent IN ('install', 'update', 'unknown')),
  reason TEXT NOT NULL,
  android_release TEXT NOT NULL DEFAULT '',
  sdk_int INTEGER NOT NULL DEFAULT 0,
  build_info TEXT NOT NULL DEFAULT '',
  tshop_version TEXT NOT NULL DEFAULT '',
  n INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (
    package_name,
    sha256,
    utc_day,
    intent,
    reason,
    android_release,
    sdk_int,
    build_info,
    tshop_version
  )
);

INSERT INTO install_failures_new (
  package_name,
  sha256,
  utc_day,
  intent,
  reason,
  android_release,
  sdk_int,
  build_info,
  tshop_version,
  n
)
SELECT
  package_name,
  sha256,
  utc_day,
  intent,
  reason,
  android_release,
  sdk_int,
  build_info,
  '',
  n
FROM install_failures;

DROP TABLE install_failures;
ALTER TABLE install_failures_new RENAME TO install_failures;

CREATE INDEX IF NOT EXISTS idx_install_failures_utc_day ON install_failures(utc_day);
