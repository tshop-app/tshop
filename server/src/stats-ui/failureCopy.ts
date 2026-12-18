import type { FailureReasonFamily } from "@tshop/shared/stats";
import type { InstallFailureReason } from "@tshop/shared/types";
import { fbs, fbt } from "fbtee";

/**
 * Localized short label for an install-failure reason on the public stats
 * dashboard. Source-of-truth identifiers stay in `@tshop/shared`; this wrapper
 * is the user-visible copy.
 */
export function localizedFailureReasonLabel(
  reason: InstallFailureReason,
): string {
  switch (reason) {
    case "other_source":
      return String(
        fbs(
          "Installed from another source",
          "Stats failure-reason label when the existing app was installed from Play Store, Obtainium, or a sideload rather than tShop",
        ),
      );
    case "conflict":
      return String(
        fbs(
          "App conflict",
          "Stats failure-reason label when Android reports a package or permission conflict with another app",
        ),
      );
    case "version_downgrade":
      return String(
        fbs(
          "Newer version installed",
          "Stats failure-reason label when the device already has a higher version code than the APK tShop tried to install",
        ),
      );
    case "user_cancelled":
      return String(
        fbs(
          "Cancelled by user",
          "Stats failure-reason label when the user dismissed Android's install confirmation prompt",
        ),
      );
    case "permission_required":
      return String(
        fbs(
          "Install permission needed",
          "Stats failure-reason label when tShop does not have permission to install unknown apps",
        ),
      );
    case "incompatible":
      return String(
        fbs(
          "Incompatible device/OS",
          "Stats failure-reason label when the APK ABI or minSdk does not match the device. OS means the Android operating system.",
        ),
      );
    case "storage":
      return String(
        fbs(
          "Insufficient storage",
          "Stats failure-reason label when the device does not have enough free storage to install the APK",
        ),
      );
    case "invalid_apk":
      return String(
        fbs(
          "Invalid APK",
          "Stats failure-reason label when Android PackageInstaller rejects the APK as malformed. Keep APK as the Android package format.",
        ),
      );
    case "blocked":
      return String(
        fbs(
          "Blocked by Android",
          "Stats failure-reason label when Play Protect or device policy blocked the install. Keep Android as the platform name.",
        ),
      );
    case "timeout":
      return String(
        fbs(
          "Installer timed out",
          "Stats failure-reason label when the Android PackageInstaller session did not respond in time",
        ),
      );
    case "verification_failed":
      return String(
        fbs(
          "APK verification failed",
          "Stats failure-reason label when the downloaded APK SHA-256 did not match the signed tShop catalog. Keep APK unchanged.",
        ),
      );
    case "download_failed":
      return String(
        fbs(
          "Download failed",
          "Stats failure-reason label when the HTTP APK download did not complete",
        ),
      );
    case "installer_error":
      return String(
        fbs(
          "Installer error",
          "Stats failure-reason label for a generic Android PackageInstaller error",
        ),
      );
    case "unknown":
      return String(
        fbs(
          "Unknown",
          "Stats failure-reason label for an unclassified install failure",
        ),
      );
    default:
      return assertNever(reason);
  }
}

/**
 * Localized one-sentence explanation of an install-failure reason shown under
 * the reason label on the public stats dashboard.
 */
export function localizedFailureReasonDescription(
  reason: InstallFailureReason,
): string {
  switch (reason) {
    case "other_source":
      return String(
        fbt(
          "Existing copy was signed with a different key (Play Store, Obtainium, or sideloaded).",
          "Stats failure-reason description. Play Store and Obtainium are product names. Sideloaded means installed from a file rather than a store.",
        ),
      );
    case "conflict":
      return String(
        fbt(
          "Package or permission conflict with another app on the device.",
          "Stats failure-reason description for an Android package/permission conflict",
        ),
      );
    case "version_downgrade":
      return String(
        fbt(
          "A newer version code is already installed.",
          "Stats failure-reason description. 'Version code' is the Android integer versionCode.",
        ),
      );
    case "user_cancelled":
      return String(
        fbt(
          "User dismissed the Android install confirmation prompt.",
          "Stats failure-reason description. Keep Android as the platform name.",
        ),
      );
    case "permission_required":
      return String(
        fbt(
          "Install unknown apps permission was not granted for tShop.",
          "Stats failure-reason description. 'Install unknown apps' is the Android permission name. Keep tShop unchanged.",
        ),
      );
    case "incompatible":
      return String(
        fbt(
          "APK ABI or minSdk does not match the device or Android build.",
          "Stats failure-reason description. ABI is the CPU architecture. minSdk is Android minSdkVersion. Keep APK and Android unchanged.",
        ),
      );
    case "storage":
      return String(
        fbt(
          "Not enough free storage space to unpack and install the APK.",
          "Stats failure-reason description. Keep APK as the Android package format.",
        ),
      );
    case "invalid_apk":
      return String(
        fbt(
          "Android PackageInstaller rejected the APK archive as malformed.",
          "Stats failure-reason description. PackageInstaller is the Android system installer. Keep APK unchanged.",
        ),
      );
    case "blocked":
      return String(
        fbt(
          "Blocked by Android policy, Play Protect, or device restrictions.",
          "Stats failure-reason description. Play Protect is Google's malware scanner. Keep Android unchanged.",
        ),
      );
    case "timeout":
      return String(
        fbt(
          "PackageInstaller session did not respond in time.",
          "Stats failure-reason description. PackageInstaller is the Android system installer.",
        ),
      );
    case "verification_failed":
      return String(
        fbt(
          "Downloaded APK SHA-256 did not match the signed catalog.",
          "Stats failure-reason description. SHA-256 is the checksum algorithm. Keep APK unchanged.",
        ),
      );
    case "download_failed":
      return String(
        fbt(
          "HTTP download did not complete before install could begin.",
          "Stats failure-reason description. Keep HTTP as the protocol name.",
        ),
      );
    case "installer_error":
      return String(
        fbt(
          "Generic PackageInstaller error reported by Android.",
          "Stats failure-reason description. PackageInstaller is the Android system installer. Keep Android unchanged.",
        ),
      );
    case "unknown":
      return String(
        fbt(
          "Unclassified install failure.",
          "Stats failure-reason description for an unknown/unclassified failure",
        ),
      );
    default:
      return assertNever(reason);
  }
}

/** Localized grouping label for a failure-reason family on stats charts and tables. */
export function localizedFailureFamilyLabel(
  family: FailureReasonFamily,
): string {
  switch (family) {
    case "source":
      return String(
        fbs(
          "Source / conflict",
          "Failure-reason family covering installs that conflict with another source or package",
        ),
      );
    case "user":
      return String(
        fbs(
          "User / permission",
          "Failure-reason family covering user cancellation and missing install permission",
        ),
      );
    case "compat":
      return String(
        fbs(
          "Compat / storage",
          "Failure-reason family covering device incompatibility and insufficient storage. Compat is short for compatibility.",
        ),
      );
    case "installer":
      return String(
        fbs(
          "Installer / network",
          "Failure-reason family covering PackageInstaller errors, timeouts, verification, and download failures",
        ),
      );
    default:
      return assertNever(family);
  }
}

function assertNever(value: never): never {
  throw new Error(`Unexpected value: ${String(value)}`);
}
