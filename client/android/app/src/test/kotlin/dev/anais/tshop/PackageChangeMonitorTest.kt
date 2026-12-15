package dev.anais.tshop

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PackageChangeMonitorTest {
    @Test
    fun emitsPackageChangedForUninstallAndFullyRemoved() {
        val removed =
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_REMOVED,
                packageName = "org.dolphinemu.dolphinemu",
                replacing = false,
            )
        assertEquals(
            mapOf(
                "type" to EVENT_TYPE_PACKAGE_CHANGED,
                "packageName" to "org.dolphinemu.dolphinemu",
                "sessionId" to 0,
            ),
            removed,
        )

        val fullyRemoved =
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_FULLY_REMOVED,
                packageName = "org.dolphinemu.dolphinemu",
                replacing = false,
            )
        assertEquals(removed, fullyRemoved)
    }

    @Test
    fun ignoresIntermediatePackageRemovedDuringInPlaceUpgrade() {
        val replacingRemoved =
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_REMOVED,
                packageName = "org.dolphinemu.dolphinemu",
                replacing = true,
            )
        assertNull(replacingRemoved)
    }

    @Test
    fun emitsPackageChangedForExternalInstallAndReplace() {
        val added =
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_ADDED,
                packageName = "com.retroarch",
                replacing = false,
            )
        assertEquals(
            mapOf(
                "type" to EVENT_TYPE_PACKAGE_CHANGED,
                "packageName" to "com.retroarch",
                "sessionId" to 0,
            ),
            added,
        )

        val replaced =
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_REPLACED,
                packageName = "com.retroarch",
                replacing = true,
            )
        assertEquals(added, replaced)
    }

    @Test
    fun ignoresMissingPackageNameAndUnrelatedActions() {
        assertNull(
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_REMOVED,
                packageName = null,
                replacing = false,
            ),
        )
        assertNull(
            resolvePackageChangeEvent(
                action = Intent.ACTION_PACKAGE_REMOVED,
                packageName = "   ",
                replacing = false,
            ),
        )
        assertNull(
            resolvePackageChangeEvent(
                action = Intent.ACTION_VIEW,
                packageName = "org.example.app",
                replacing = false,
            ),
        )
    }
}
