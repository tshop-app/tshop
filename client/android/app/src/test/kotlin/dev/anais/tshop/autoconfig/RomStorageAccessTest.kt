package dev.anais.tshop.autoconfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RomStorageAccessTest {
    @Test
    fun constructionDoesNotGrantAccessBeforeStorageAction() {
        val root = RecordingRootFs()
        RomStorageAccess(36, "dev.anais.tshop.dev", root) { false }

        assertTrue(root.allowedAppOps.isEmpty())
        assertTrue(root.grantedPermissions.isEmpty())
    }

    @Test
    fun existingAccessNeverRequiresRoot() {
        for (sdk in listOf(24, 29, 30, 36)) {
            val root = RecordingRootFs()
            val access = RomStorageAccess(sdk, "dev.anais.tshop", root) { true }

            access.ensureAccess()

            assertTrue(root.allowedAppOps.isEmpty())
            assertTrue(root.grantedPermissions.isEmpty())
        }
    }

    @Test
    fun androidRAndLaterGrantAllFilesAppOpToActualApplicationPackage() {
        for (pkg in listOf("dev.anais.tshop", "dev.anais.tshop.dev", "dev.anais.tshop.staging")) {
            for (sdk in listOf(30, 36)) {
                val root = RecordingRootFs()
                val access = RomStorageAccess(sdk, pkg, root) { root.allowedAppOps.isNotEmpty() }

                access.ensureAccess()

                assertEquals(listOf(pkg to "MANAGE_EXTERNAL_STORAGE"), root.allowedAppOps)
                assertTrue(root.grantedPermissions.isEmpty())
            }
        }
    }

    @Test
    fun olderAndroidGrantsReadAndWritePermissions() {
        for (sdk in listOf(24, 28, 29)) {
            val root = RecordingRootFs()
            val access = RomStorageAccess(sdk, "dev.anais.tshop.dev", root) {
                root.grantedPermissions.size == 2
            }

            access.ensureAccess()

            assertEquals(
                listOf(
                    "dev.anais.tshop.dev" to "android.permission.READ_EXTERNAL_STORAGE",
                    "dev.anais.tshop.dev" to "android.permission.WRITE_EXTERNAL_STORAGE",
                ),
                root.grantedPermissions,
            )
            assertTrue(root.allowedAppOps.isEmpty())
        }
    }

    @Test
    fun unavailableRootGrantFailsWithStorageError() {
        val root = object : RootFs by RecordingRootFs() {
            override fun allowAppOp(packageName: String, op: String): Boolean = false
        }
        val access = RomStorageAccess(36, "dev.anais.tshop.dev", root) { false }

        val error = assertThrows(IOException::class.java) { access.ensureAccess() }

        assertTrue(error.message.orEmpty().contains("ROM storage access is unavailable"))
    }

    @Test
    fun successfulRootCommandMustStillResultInActualOsAccess() {
        val root = RecordingRootFs()
        val access = RomStorageAccess(36, "dev.anais.tshop.dev", root) { false }

        assertThrows(IOException::class.java) { access.ensureAccess() }
        assertEquals(1, root.allowedAppOps.size)
    }

    @Test
    fun failedLegacyWriteGrantDoesNotReturnSuccess() {
        val recording = RecordingRootFs()
        val root = object : RootFs by recording {
            override fun grantPermission(packageName: String, permission: String): Boolean {
                recording.grantPermission(packageName, permission)
                return permission.endsWith("READ_EXTERNAL_STORAGE")
            }
        }
        val access = RomStorageAccess(29, "dev.anais.tshop.dev", root) { false }

        assertThrows(IOException::class.java) { access.ensureAccess() }
        assertEquals(2, recording.grantedPermissions.size)
    }

    @Test
    fun revocationsAreRecheckedAndFailedAttemptsCanBeRetried() {
        var permissionGranted = false
        var grantAllowed = false
        val recording = RecordingRootFs()
        val root = object : RootFs by recording {
            override fun allowAppOp(packageName: String, op: String): Boolean {
                recording.allowAppOp(packageName, op)
                permissionGranted = grantAllowed
                return grantAllowed
            }
        }
        val access = RomStorageAccess(36, "dev.anais.tshop.dev", root) { permissionGranted }
        assertThrows(IOException::class.java) { access.ensureAccess() }

        grantAllowed = true
        access.ensureAccess()
        access.ensureAccess()
        assertEquals(2, recording.allowedAppOps.size)

        permissionGranted = false
        access.ensureAccess()
        assertEquals(3, recording.allowedAppOps.size)
    }
}
