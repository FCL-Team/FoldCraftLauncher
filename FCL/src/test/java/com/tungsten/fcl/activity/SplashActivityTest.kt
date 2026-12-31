package com.tungsten.fcl.activity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashActivityTest {

    @Test
    fun modpackExtensionsAccepted() {
        assertTrue(isSupportedModpackFileName("pack.zip"))
        assertTrue(isSupportedModpackFileName("pack.mrpack"))
        assertTrue(isSupportedModpackFileName("pack.7z"))
        assertTrue(isSupportedModpackFileName("PACK.ZIP"))
    }

    @Test
    fun otherFilesRejected() {
        // #657：mp3 等文件不应被当整合包导入
        assertFalse(isSupportedModpackFileName("song.mp3"))
        assertFalse(isSupportedModpackFileName("photo.jpg"))
        assertFalse(isSupportedModpackFileName("pack.zip.mp3"))
        assertFalse(isSupportedModpackFileName("pack"))
        assertFalse(isSupportedModpackFileName(""))
    }
}
