package com.mio.data

object RendererEnvironment {
    @JvmStatic
    fun configure(env: MutableMap<String, String>, plugin: Boolean) {
        val id = when (val raw = env["POJAV_RENDERER"] ?: return) {
            "opengles3_desktopgl_zink_kopper" -> "mesa_gallium_zink"
            "vulkan_zink" -> "osmesa_gallium_zink"
            "gallium_virgl" -> "osmesa_gallium_virgl"
            "gallium_freedreno" -> "osmesa_gallium_freedreno"
            "custom_gallium", "osmesa_gallium_custom" -> "osmesa_custom"
            "mesa_gallium_custom" -> "mesa_custom"
            else -> raw
        }
        val mesa = id == "mesa_custom" || id.startsWith("mesa_gallium_")
        val osmesa = id == "osmesa_custom" || id.startsWith("osmesa_gallium_")
        if (plugin && (mesa || osmesa)) {
            env["POJAV_RENDERER"] = if (mesa) "mesa_custom" else "osmesa_custom"
            val driver = env["GALLIUM_DRIVER_PLUGIN"]?.takeIf { it.isNotBlank() }
                ?: id.takeIf { it != "mesa_custom" && it != "osmesa_custom" }
                    ?.substringAfter("gallium_")
                ?: env["GALLIUM_DRIVER"]?.takeIf { it.isNotBlank() }
            requireNotNull(driver) { "${env["POJAV_RENDERER"]} requires GALLIUM_DRIVER_PLUGIN" }
            env["GALLIUM_DRIVER_PLUGIN"] = driver
            env["GALLIUM_DRIVER"] = if (driver == "virgl") "virpipe" else driver
            if (mesa && (driver == "virgl" || driver == "virpipe")) {
                env.putIfAbsent("LIBGL_ALWAYS_SOFTWARE", "true")
                env.putIfAbsent("SWRAST_NO_PRESENT", "true")
                env.putIfAbsent("allow_higher_compat_version", "true")
                env.putIfAbsent("MESA_GL_VERSION_OVERRIDE", "4.3")
                env.putIfAbsent("MESA_GLSL_VERSION_OVERRIDE", "430")
            }
        } else {
            env["POJAV_RENDERER"] = id
        }
    }
}
