package com.mio.manager

import android.content.Context
import com.mio.data.Renderer
import com.mio.plugin.DriverPlugin
import com.mio.plugin.RendererPlugin
import com.tungsten.fcl.FCLApp
import com.tungsten.fcl.R
import android.os.Build

object RendererManager {
    lateinit var RENDERER_GL4ES: Renderer
    lateinit var RENDERER_VGPU: Renderer
    lateinit var RENDERER_ZINK: Renderer
    lateinit var RENDERER_VIRGL: Renderer
    lateinit var RENDERER_FREEDRENO: Renderer
    lateinit var RENDERER_NGGL4ES: Renderer
    lateinit var RENDERER_MOBILEGLUES: Renderer
    private var isInit = false

    @JvmStatic
    val rendererList: MutableList<Renderer> = mutableListOf()
        get() {
            if (!isInit) {
                init(FCLApp.getAppContext())
            }
            return field
        }

    fun init(context: Context) {
        if (isInit) return
        isInit = true
        rendererList.clear()
        RENDERER_GL4ES = Renderer(
            "Holy-GL4ES",
            context.getString(R.string.settings_fcl_renderer_gl4es),
            "libgl4es_114.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_GL4ES,
            "",
            "1.21.4"
        )

        RENDERER_VGPU = Renderer(
            "VGPU",
            context.getString(R.string.settings_fcl_renderer_vgpu),
            "libvgpu.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_VGPU,
            "",
            "1.16.5"
        )

        RENDERER_ZINK = Renderer(
            "Zink",
            context.getString(R.string.settings_fcl_renderer_zink),
            "libglxshim.so",
            "libEGL_mesa.so",
            "",
            null,
            null,
            Renderer.ID_ZINK,
            "",
            "26.3-snapshot-3",
            pojavRendererId = "mesa_gallium_zink",
            displayMaxMCver = "26.2"
        )

        RENDERER_NGGL4ES = Renderer(
            "Krypton Wrapper",
            context.getString(R.string.settings_fcl_renderer_nggl4es),
            "libng_gl4es.so",
            "libEGL.so",
            "",
            null,
            null,
            Renderer.ID_NGGL4ES,
            "",
            "26.3-snapshot-3",
            displayMaxMCver = "26.2"
        )

        RENDERER_VIRGL = Renderer(
            "VirGL", "Mesa 26.3.2 VirGL (EGL)", "libglxshim.so", "libEGL_mesa.so",
            "", null, null, Renderer.ID_VIRGL,
            minMCver = RENDERER_ZINK.minMCver,
            maxMCver = RENDERER_ZINK.maxMCver,
            pojavRendererId = "mesa_gallium_virgl",
            displayMaxMCver = RENDERER_ZINK.displayMaxMCver
        )
        RENDERER_FREEDRENO = Renderer(
            "Freedreno", "Mesa 26.3.2 Freedreno (EGL)", "libglxshim.so", "libEGL_mesa.so",
            "", null, null, Renderer.ID_FREEDRENO,
            minMCver = RENDERER_ZINK.minMCver,
            maxMCver = RENDERER_ZINK.maxMCver,
            pojavRendererId = "mesa_gallium_freedreno",
            displayMaxMCver = RENDERER_ZINK.displayMaxMCver
        )

        // SFPEW 兼容层对内置 MG 硬编码启用，组合后无 MC 版本下界（旧版固定管线由层补齐），
        // 故注册信息不再声明 minMCver（版本门控与列表展示均按无下界处理）
        RENDERER_MOBILEGLUES = Renderer(
            "MobileGlues",
            context.getString(R.string.settings_fcl_renderer_mobileglues),
            "libmobileglues.so",
            "libmobileglues.so",
            "",
            null,
            null,
            Renderer.ID_MOBILEGLUES,
            "",
            ""
        )

        RendererPlugin.init(context)
        addRenderer()
        DriverPlugin.init(context)
    }

    private fun addRenderer() {
        rendererList.add(RENDERER_NGGL4ES)
        rendererList.add(RENDERER_GL4ES)
        rendererList.add(RENDERER_VGPU)
        if (Build.VERSION.SDK_INT >= 29) {
            rendererList.add(RENDERER_ZINK)
            rendererList.add(RENDERER_VIRGL)
            rendererList.add(RENDERER_FREEDRENO)
        }
        rendererList.add(RENDERER_MOBILEGLUES)
        rendererList.addAll(RendererPlugin.rendererList)
    }

    fun refresh(context: Context) {
        RendererPlugin.refresh(context)
        rendererList.clear()
        addRenderer()
    }

    /** 原位替换同 id 的插件渲染器实例（v2 环境变量配置变化后调用），已初始化时才生效 */
    fun replaceRenderer(renderer: Renderer) {
        if (!isInit) return
        rendererList.removeIf { it.id == renderer.id }
        rendererList.add(renderer)
    }

    /** 按 id 查找渲染器，不存在时返回 null（区别于 [getRenderer] 的 NGGL4ES 兜底） */
    @JvmStatic
    fun findRenderer(id: String): Renderer? = rendererList.find { it.id == id }

    @JvmStatic
    fun getRenderer(id: String): Renderer {
        return rendererList.find { it.id == id } ?: RENDERER_NGGL4ES
    }

}
