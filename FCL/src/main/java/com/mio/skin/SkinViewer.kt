package com.mio.skin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import com.tungsten.fclcore.util.Logging
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * 皮肤 3D 预览容器（TextureView + EGL14 + 独立渲染线程），
 * 替代旧 GLSurfaceView 实现：setOpaque(false) 参与视图层级透明合成，
 * Choreographer 驱动 vsync 步进的连续渲染（等价 RENDERMODE_CONTINUOUSLY）。
 *
 * 生命周期：onResume/onPause 控制帧循环（surface 未就绪时记忆状态）；
 * surface 销毁时在 UI 线程同步等待渲染线程释放 EGL，避免SurfaceTexture 过早释放。
 * 手势：单指拖动旋转、双指捏合缩放（0.7~2.0）、单击压扁（带音效）、松手回正、双指点击弹设置；
 */
class SkinViewer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    private var renderer: SkinRenderer? = null
    private var density = 1f

    /** 双指点击模型回调（UI 线程，SAM 接口便于 Java 侧 lambda 调用） */
    fun interface OnTwoFingerTapListener {
        fun onTwoFingerTap()
    }

    var onTwoFingerTap: OnTwoFingerTapListener? = null

    // 触摸状态（仅 UI 线程访问）
    private var previousX = 0f
    private var previousY = 0f

    /** 多指手势刚结束（第二指抬起）后的首个 MOVE 仅作基准复位，不参与旋转，避免 dx 跳变导致模型猛转 */
    private var skipNextRotate = false
    private var primaryPointerId = 0
    private var secondaryPointerId = 0
    private var pinchStartDistance = 0.0
    private var pinchStartScale = 1f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // 双指点击检测：双指按下后短时间抬起且未移动即视为点击（与捏合缩放共存）
    private var twoFingerGesture = false
    private var twoFingerMoved = false
    private var twoFingerDownTime = 0L
    private var heldPointerStartX = 0f
    private var heldPointerStartY = 0f
    private var newPointerStartX = 0f
    private var newPointerStartY = 0f

    // 本次按下的起点（单击压扁的位移判定）
    private var downX = 0f
    private var downY = 0f

    // 渲染线程（仅 UI 线程读写）；EGL 与帧循环状态由 RenderWorker 独占
    private var renderWorker: RenderWorker? = null

    @Volatile
    private var resumeRequested = false

    // 当前可用的 surface（UI 线程维护），窗口/可见性恢复时据此重建渲染线程
    private var surfaceTexture: SurfaceTexture? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    init {
        isOpaque = false
        isClickable = true
        surfaceTextureListener = this
        SkinTapSound.preload(context)
    }

    /** 绑定渲染器与手势密度（须在 surface 可用前调用） */
    fun setRenderer(renderer: SkinRenderer, density: Float) {
        this.renderer = renderer
        this.density = density
    }

    /**
     * 请求恢复出帧：surface 未就绪时由 onSurfaceTextureAvailable 重放该请求；
     * 就绪后确保渲染线程存在，并在 EGL 失效时于渲染线程内重建。
     */
    fun onResume() {
        resumeRequested = true
        ensureRendering()
    }

    fun onPause() {
        resumeRequested = false
        renderWorker?.pause()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == View.VISIBLE) ensureRendering()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // 熄屏/切后台期间 surface 可能被销毁且渲染线程已退出，窗口重新可见时兜底重建
        if (visibility == View.VISIBLE) ensureRendering()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        try {
            if (event.pointerCount == 1) {
                val x = event.x
                val y = event.y
                if (event.action == MotionEvent.ACTION_DOWN) {
                    downX = x
                    downY = y
                }
                if (event.action == MotionEvent.ACTION_MOVE) {
                    if (skipNextRotate) {
                        skipNextRotate = false
                    } else {
                        renderer?.rotateStep((x - previousX) / density, (y - previousY) / density)
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (twoFingerGesture) {
                        // 双指手势收尾：短按且未移动判定为双指点击，不触发单击压扁
                        if (!twoFingerMoved && event.eventTime - twoFingerDownTime < TAP_INTERVAL) {
                            onTwoFingerTap?.onTwoFingerTap()
                        }
                        twoFingerGesture = false
                    } else {
                        // 单击（短按未拖动）触发点按压扁与音效；无论是否拖动，手势结束都开始回正
                        val dx = x - downX
                        val dy = y - downY
                        if (event.eventTime - event.downTime < TAP_INTERVAL &&
                            dx * dx + dy * dy < touchSlop * touchSlop
                        ) {
                            renderer?.squashTap()
                            SkinTapSound.play()
                        }
                    }
                    renderer?.onDragEnd()
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    twoFingerGesture = false
                }
                previousX = x
                previousY = y
            } else if (event.pointerCount == 2) {
                if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
                    // 第二指抬起后恢复单指旋转时，previous 基准已过期
                    skipNextRotate = true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        primaryPointerId = event.getPointerId(event.actionIndex)

                    MotionEvent.ACTION_POINTER_DOWN -> {
                        secondaryPointerId = event.getPointerId(event.actionIndex)
                        // 进入双指手势：记录按压时刻与两指起点，供双指点击判定
                        twoFingerGesture = true
                        twoFingerMoved = false
                        twoFingerDownTime = event.eventTime
                        newPointerStartX = event.getX(event.actionIndex)
                        newPointerStartY = event.getY(event.actionIndex)
                        val heldIndex = event.findPointerIndex(primaryPointerId)
                        heldPointerStartX = event.getX(heldIndex)
                        heldPointerStartY = event.getY(heldIndex)
                        val deltaX = event.getX(heldIndex) - newPointerStartX
                        val deltaY = event.getY(heldIndex) - newPointerStartY
                        pinchStartDistance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        pinchStartScale = renderer?.getScale() ?: 1f
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val heldIndex = event.findPointerIndex(primaryPointerId)
                        val newIndex = event.findPointerIndex(secondaryPointerId)
                        if (!twoFingerMoved && heldIndex >= 0 && newIndex >= 0) {
                            // 任一指相对起点位移超 touchSlop 即视为捏合/双指平移，取消双指点击判定
                            val dx0 = event.getX(heldIndex) - heldPointerStartX
                            val dy0 = event.getY(heldIndex) - heldPointerStartY
                            val dx1 = event.getX(newIndex) - newPointerStartX
                            val dy1 = event.getY(newIndex) - newPointerStartY
                            val slopSq = touchSlop * touchSlop
                            if (dx0 * dx0 + dy0 * dy0 > slopSq || dx1 * dx1 + dy1 * dy1 > slopSq) {
                                twoFingerMoved = true
                            }
                        }
                        val deltaX = event.getX(heldIndex) -
                                event.getX(newIndex)
                        val deltaY = event.getY(heldIndex) -
                                event.getY(newIndex)
                        val distance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        val delta = (distance - pinchStartDistance).toFloat()
                        val diagonal = sqrt((width * width + height * height).toDouble()).toFloat()
                        renderer?.setScale(pinchStartScale + delta / diagonal)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return true
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceTexture = surface
        surfaceWidth = width
        surfaceHeight = height
        startRenderThread(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceTexture = surface
        surfaceWidth = width
        surfaceHeight = height
        val worker = renderWorker
        if (worker == null) {
            startRenderThread(surface, width, height)
        } else {
            worker.onSurfaceChanged(width, height)
            // 尺寸变化可能伴随 surface 恢复，给 EGL 重建/帧循环一个入口
            ensureRendering()
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        surfaceTexture = null
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
    }

    // ---- 渲染线程管理 ----

    /** surface 就绪时确保渲染线程存在并出帧（可重复调用，surface 未就绪时什么都不做） */
    private fun ensureRendering() {
        val surface = surfaceTexture ?: return
        val worker = renderWorker
        if (worker == null) {
            startRenderThread(surface, surfaceWidth, surfaceHeight)
        } else {
            worker.ensureFrameLoop()
        }
    }

    private fun startRenderThread(surface: SurfaceTexture, width: Int, height: Int) {
        if (renderWorker != null) {
            return
        }
        renderWorker = RenderWorker(surface, width, height).also { it.start() }
    }

    private fun stopRenderThread() {
        val worker = renderWorker ?: return
        renderWorker = null
        worker.dispose()
    }

    /**
     * 渲染线程：独占 EGL 资源与 Choreographer 帧循环状态；
     * 外部方法由 UI 线程投递到渲染线程执行。
     */
    private inner class RenderWorker(
        private val surface: SurfaceTexture,
        width: Int,
        height: Int
    ) {
        private val thread = HandlerThread("SkinRenderThread")
        private lateinit var handler: Handler

        private var width = width
        private var height = height

        private var eglDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface = EGL14.EGL_NO_SURFACE

        private var choreographer: Choreographer? = null
        private var frameCallback: Choreographer.FrameCallback? = null
        private var frameLoopRunning = false
        private var lastFrameNanos = 0L
        private var swapFailureCount = 0

        /** EGL 当前不可用，等待下一次恢复入口在渲染线程内重建，不重启线程 */
        private var eglInvalid = false

        @Volatile
        private var canceled = false

        fun start() {
            thread.start()
            handler = Handler(thread.looper)
            handler.post {
                if (canceled) {
                    thread.quitSafely()
                    return@post
                }
                setupFrameLoop()
                if (rebuildEgl() && resumeRequested) {
                    startFrameLoop()
                }
            }
        }

        fun pause() {
            handler.post { stopFrameLoop() }
        }

        fun onSurfaceChanged(width: Int, height: Int) {
            handler.post {
                if (canceled) return@post
                this.width = width
                this.height = height
                renderer?.onSurfaceChanged(width, height)
            }
        }

        fun ensureFrameLoop() {
            handler.post {
                if (canceled) return@post
                if (eglInvalid) {
                    if (!resumeRequested) return@post
                    if (!rebuildEgl()) {
                        stopFrameLoop()
                        return@post
                    }
                }
                if (resumeRequested) {
                    startFrameLoop()
                }
            }
        }

        fun dispose() {
            canceled = true
            // 等渲染线程释放完 EGL 再让框架回收 SurfaceTexture
            val latch = CountDownLatch(1)
            val posted = handler.post {
                stopFrameLoop()
                releaseEGL()
                latch.countDown()
                // 在渲染线程内先取消 vsync 调度再自行退出，
                // 避免 UI 线程 quitSafely 与渲染线程 vsync 投递竞争导致 Choreographer 死线程崩溃
                thread.quitSafely()
            }
            if (!posted) {
                // 线程已退出，EGL 已由线程自行释放
                return
            }
            try {
                latch.await(1, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
            }
        }

        private fun rebuildEgl(): Boolean {
            releaseEGL()
            if (!initEGL(surface)) {
                Logging.LOG.warning("SkinViewer: EGL init failed")
                eglInvalid = true
                return false
            }
            renderer?.onSurfaceCreated()
            renderer?.onSurfaceChanged(width, height)
            eglInvalid = false
            lastFrameNanos = 0L
            return true
        }

        private fun initEGL(surface: SurfaceTexture): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return false
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                return false
            }
            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val counts = IntArray(1)
            if (!EGL14.eglChooseConfig(
                    eglDisplay,
                    configAttribs,
                    0,
                    configs,
                    0,
                    1,
                    counts,
                    0
                ) || counts[0] == 0
            ) {
                return false
            }
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext =
                EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                return false
            }
            eglSurface = EGL14.eglCreateWindowSurface(
                eglDisplay,
                configs[0],
                surface,
                intArrayOf(EGL14.EGL_NONE),
                0
            )
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                return false
            }
            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun releaseEGL() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    eglDisplay,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, eglSurface)
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                }
            }
            eglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            EGL14.eglReleaseThread()
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }

        // ---- 帧循环（渲染线程） ----

        private fun setupFrameLoop() {
            val choreographer = Choreographer.getInstance()
            this.choreographer = choreographer
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (canceled) {
                        stopFrameLoop()
                        return
                    }
                    if (!frameLoopRunning) {
                        return
                    }
                    // 帧率上限 60：距上一渲染帧不足帧间隔时跳过本次 vsync（高刷新率屏幕下生效）
                    if (lastFrameNanos == 0L || frameTimeNanos - lastFrameNanos >= FRAME_INTERVAL_NANOS) {
                        val delta = if (lastFrameNanos == 0L) {
                            1f / 60f
                        } else {
                            (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                        }
                        lastFrameNanos = frameTimeNanos
                        try {
                            renderer?.onDrawFrame(delta)
                            if (EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                                swapFailureCount = 0
                            } else {
                                onSwapFailed()
                                if (!frameLoopRunning) {
                                    return
                                }
                            }
                        } catch (e: Throwable) {
                            Logging.LOG.warning("SkinViewer: render frame failed: $e")
                        }
                    }
                    if (frameLoopRunning) {
                        choreographer.postFrameCallback(this)
                    }
                }
            }
            frameCallback = callback
        }

        private fun onSwapFailed() {
            Logging.LOG.warning("SkinViewer: eglSwapBuffers failed, rebuild EGL")
            eglInvalid = true
            if (canceled || !resumeRequested) {
                stopFrameLoop()
                return
            }
            swapFailureCount++
            if (swapFailureCount > MAX_SWAP_REBUILDS) {
                // 重建后仍持续失败：停止出帧，等待下一次恢复入口
                stopFrameLoop()
                return
            }
            // 立即在当前线程重建 EGL，避免等下一次生命周期回调
            if (!rebuildEgl()) {
                stopFrameLoop()
            }
        }

        private fun startFrameLoop() {
            val callback = frameCallback ?: return
            if (frameLoopRunning) {
                return
            }
            frameLoopRunning = true
            lastFrameNanos = 0L
            swapFailureCount = 0
            choreographer?.postFrameCallback(callback)
        }

        private fun stopFrameLoop() {
            frameLoopRunning = false
            frameCallback?.let { choreographer?.removeFrameCallback(it) }
        }
    }

    companion object {
        /** 双指点击/单击压扁的按压时长上限（毫秒） */
        private const val TAP_INTERVAL = 250L

        /** 帧率上限 60fps 的帧间隔（略低于 16.67ms，容忍 vsync 时间戳抖动） */
        private const val FRAME_INTERVAL_NANOS = 16_000_000L

        /** 一次帧循环中最多允许的 swap 失败重建次数 */
        private const val MAX_SWAP_REBUILDS = 1
    }
}
