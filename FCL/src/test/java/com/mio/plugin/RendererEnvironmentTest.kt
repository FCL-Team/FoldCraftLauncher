package com.mio.plugin

import com.mio.data.RendererEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RendererEnvironmentTest {
    @Test
    fun pluginSelectionOverridesItsPreviousDriver() {
        val env = mutableMapOf(
            "POJAV_RENDERER" to "mesa_custom",
            "GALLIUM_DRIVER_PLUGIN" to "freedreno",
            "GALLIUM_DRIVER" to "zink",
            "POJAVEXEC_EGL" to "/plugin/lib/libEGL_mesa.so"
        )
        RendererEnvironment.configure(env, true)
        assertEquals("mesa_custom", env["POJAV_RENDERER"])
        assertEquals("freedreno", env["GALLIUM_DRIVER"])
        assertEquals("/plugin/lib/libEGL_mesa.so", env["POJAVEXEC_EGL"])
    }

    @Test
    fun legacyPluginsKeepTheirBackend() {
        val cases = listOf(
            Triple("opengles3_desktopgl_zink_kopper", "mesa_custom", "zink"),
            Triple("vulkan_zink", "osmesa_custom", "zink"),
            Triple("gallium_virgl", "osmesa_custom", "virpipe"),
            Triple("gallium_freedreno", "osmesa_custom", "freedreno"),
            Triple("mesa_gallium_virgl", "mesa_custom", "virpipe")
        )
        cases.forEach { (legacy, backend, driver) ->
            val env = mutableMapOf("POJAV_RENDERER" to legacy)
            RendererEnvironment.configure(env, true)
            assertEquals(backend, env["POJAV_RENDERER"])
            assertEquals(driver, env["GALLIUM_DRIVER"])
        }
    }

    @Test
    fun legacyCustomPluginKeepsItsDriver() {
        val env = mutableMapOf("POJAV_RENDERER" to "custom_gallium", "GALLIUM_DRIVER" to "softpipe")
        RendererEnvironment.configure(env, true)
        assertEquals("osmesa_custom", env["POJAV_RENDERER"])
        assertEquals("softpipe", env["GALLIUM_DRIVER_PLUGIN"])
    }

    @Test
    fun virglUsesItsBridgeDefaultsAndKeepsPluginOverrides() {
        val env = mutableMapOf(
            "POJAV_RENDERER" to "mesa_custom", "GALLIUM_DRIVER_PLUGIN" to "virgl",
            "MESA_GL_VERSION_OVERRIDE" to "4.1"
        )
        RendererEnvironment.configure(env, true)
        assertEquals("virpipe", env["GALLIUM_DRIVER"])
        assertEquals("true", env["LIBGL_ALWAYS_SOFTWARE"])
        assertEquals("true", env["SWRAST_NO_PRESENT"])
        assertEquals("4.1", env["MESA_GL_VERSION_OVERRIDE"])
    }

    @Test
    fun customPluginRequiresDriver() {
        assertThrows(IllegalArgumentException::class.java) {
            RendererEnvironment.configure(mutableMapOf("POJAV_RENDERER" to "mesa_custom"), true)
        }
    }

    @Test
    fun builtinsKeepRuntimeIdsAndIgnorePluginSelection() {
        val env = mutableMapOf("POJAV_RENDERER" to "mesa_gallium_zink", "GALLIUM_DRIVER_PLUGIN" to "virgl")
        RendererEnvironment.configure(env, false)
        assertEquals("mesa_gallium_zink", env["POJAV_RENDERER"])
    }

    @Test
    fun nonMesaPluginRemainsUnchanged() {
        val env = mutableMapOf("POJAV_RENDERER" to "opengles3", "LIBGL_ES" to "3")
        val expected = env.toMap()
        RendererEnvironment.configure(env, true)
        assertEquals(expected, env)
    }
}
