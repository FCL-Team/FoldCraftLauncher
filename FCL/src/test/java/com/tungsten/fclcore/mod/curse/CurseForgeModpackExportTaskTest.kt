package com.tungsten.fclcore.mod.curse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CurseForgeModpackExportTaskTest {

    private fun remoteFile(gameVersions: List<String>, fileLength: Int) = CurseAddon.LatestFile(
        1, 432, 2, true, "test", "test.jar", 1, 4,
        emptyList(), Instant.EPOCH, fileLength, 0, null,
        gameVersions, emptyList(), 0, false, 123L
    )

    @Test
    fun matchingVersionAndSizePasses() {
        assertTrue(
            CurseForgeModpackExportTask.isFingerprintMatch(
                remoteFile(listOf("1.21.1", "Fabric"), 1024), "1.21.1", 1024
            )
        )
    }

    @Test
    fun fingerprintCollisionWithOtherGameVersionRejected() {
        // #2112：1.21.1 实例的本地文件指纹撞上 1.21.9+ 的远程文件
        assertFalse(
            CurseForgeModpackExportTask.isFingerprintMatch(
                remoteFile(listOf("1.21.9", "1.21.10"), 1024), "1.21.1", 1024
            )
        )
    }

    @Test
    fun sizeMismatchRejected() {
        assertFalse(
            CurseForgeModpackExportTask.isFingerprintMatch(
                remoteFile(listOf("1.21.1"), 2048), "1.21.1", 1024
            )
        )
    }

    @Test
    fun emptyGameVersionsFallsBackToSizeCheck() {
        assertTrue(
            CurseForgeModpackExportTask.isFingerprintMatch(
                remoteFile(emptyList(), 1024), "1.21.1", 1024
            )
        )
        assertFalse(
            CurseForgeModpackExportTask.isFingerprintMatch(
                remoteFile(emptyList(), 2048), "1.21.1", 1024
            )
        )
    }
}
