package com.tungsten.fcl.activity;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.SurfaceView;
import android.view.SurfaceHolder;
import android.view.PixelCopy;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.tungsten.fcl.R;
import com.tungsten.fcl.control.GameMenu;
import com.tungsten.fcl.control.JarExecutorMenu;
import com.tungsten.fcl.control.MenuCallback;
import com.tungsten.fcl.control.MenuType;
import com.tungsten.fcl.control.view.MenuView;
import com.tungsten.fcl.game.sdl.SdlBridge;
import com.mio.flite.FliteTts;
import com.mio.service.GameService;
import com.tungsten.fcl.setting.GameOption;
import com.tungsten.fcl.terracotta.Terracotta;
import com.mio.util.AndroidUtilKt;
import com.tungsten.fclauncher.bridge.FCLBridge;
import com.tungsten.fclauncher.keycodes.FCLKeycodes;
import com.tungsten.fclauncher.keycodes.LwjglGlfwKeycode;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fcllibrary.component.FCLActivity;

import org.libsdl.app.SDLActivity;
import org.lwjgl.glfw.CallbackBridge;

import java.util.Objects;
import java.util.logging.Level;

public class JVMActivity extends FCLActivity implements TextureView.SurfaceTextureListener {

    private View renderView;
    private SurfaceHolder gameHolder;
    private int generation;

    /** 游戏渲染用的 native Surface，保留引用供系统降档后重新发起刷新率投票 */
    @Nullable
    private Surface gameSurface;

    /** 已请求的目标刷新率，0 表示未请求；DisplayListener 据此判断系统是否中途降档 */
    private float requestedRefreshRate = 0f;

    /** 系统中途降档（智能刷新率/省电策略）后重新发起请求；1s 冷却防御部分 ROM 频繁回调 */
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        private long lastRequestAt = 0L;

        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }

        @Override
        public void onDisplayChanged(int displayId) {
            if (SystemClock.uptimeMillis() - lastRequestAt < 1000L) return;
            Display display = currentDisplay();
            if (display == null
                    || display.getDisplayId() != displayId
                    || requestedRefreshRate <= 0f
                    || display.getMode().getRefreshRate() >= requestedRefreshRate - 0.1f) {
                return;
            }
            lastRequestAt = SystemClock.uptimeMillis();
            applyMaxRefreshRatePolicy();
        }
    };

    private MenuCallback menu;
    private static MenuType menuType;
    private static FCLBridge fclBridge;
    private boolean isTranslated = false;
    private static boolean isRunning = false;
    private long volumeDownTime = 0;
    /** 上次 letterbox 计算使用的窗口尺寸，布局回调据此判断窗口尺寸是否变化 */
    private int lastLetterboxWidth = -1;
    private int lastLetterboxHeight = -1;

    /** SDL 窗口焦点状态，仅在变化时转发 */
    private boolean sdlWindowFocused = true;

    public static void setFCLBridge(FCLBridge fclBridge, MenuType menuType) {
        JVMActivity.fclBridge = fclBridge;
        JVMActivity.menuType = menuType;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_jvm);
        if (menuType == null || fclBridge == null) {
            Logging.LOG.log(Level.WARNING, "Failed to get ControllerType or FCLBridge, task canceled.");
            return;
        }

        menu = menuType == MenuType.GAME ? new GameMenu() : new JarExecutorMenu();
        TextureView texture = findViewById(R.id.texture_view);
        renderView = texture;
        if (menuType == MenuType.GAME && getIntent().getBooleanExtra("useSurfaceView", false)) {
            ViewGroup container = (ViewGroup) texture.getParent();
            SurfaceView view = new SurfaceView(this);
            try {
                android.system.Os.setenv("FCL_SURFACE_VIEW", "1", true);
            } catch (android.system.ErrnoException e) {
                Logging.LOG.log(Level.WARNING, "Cannot enable SurfaceView EGL recovery", e);
            }
            // Keep the native window used by Vulkan/SDL while DeX hides the task.
            if (Build.VERSION.SDK_INT >= 34) {
                view.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
            }
            container.removeView(texture);
            container.addView(view, 0, texture.getLayoutParams());
            renderView = view;
            gameHolder = view.getHolder();
            gameHolder.addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder holder) {
                    // Wait for surfaceChanged so the buffer has its requested size.
                }

                @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                    if (!holder.getSurface().isValid()) return;
                    int[] target = resolveWindowSize(view.getWidth(), view.getHeight());
                    if (target[0] <= 0 || target[1] <= 0) return;
                    if (width != target[0] || height != target[1]) {
                        resizeGameBuffer(target[0], target[1]);
                        return;
                    }
                    if (gameSurface == null) {
                        boolean firstLaunch = !isRunning;
                        attachGameSurface(holder.getSurface(), null, view.getWidth(), view.getHeight());
                        if (firstLaunch || output == 0) awaitFrame(view, generation, 0);
                    } else {
                        syncRenderSize();
                    }
                }

                @Override public void surfaceDestroyed(SurfaceHolder holder) {
                    if (gameSurface != null) detachGameSurface();
                }
            });
            view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
                if (r-l != or-ol || b-t != ob-ot) view.post(this::syncRenderSize);
            });
        } else {
            texture.setOpaque(true);
            texture.setAlpha(1.0f);
            texture.setSurfaceTextureListener(this);
        }
        menu.setup(this, fclBridge);
        GameService.start(this);

        if (FCLBridge.FORCE_RESOLUTION) {
            applyForceResolutionLayout();
        }

        addContentView(menu.getLayout(), new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        applyMaxRefreshRatePolicy();
        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, null);
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            // 键盘真实显隐轮询上报 SDL 输入通道，维持 SdlImeController 缓存标志与实际一致
            // （标志漂移表现为开关键盘需点两次）；上报不受「禁用软键盘自适应」影响
            int imeHeight = AndroidUtilKt.getImeOccludedHeight(getWindow().getDecorView());
            SDLActivity.notifyImeVisibilityChanged(imeHeight > 0);
            if (menuType == MenuType.GAME && ((GameMenu) menu).getMenuSetting().isDisableSoftKeyAdjust()) {
                return;
            }
            if (imeHeight > 0) {
                renderView.setTranslationY(-imeHeight);
                isTranslated = true;
            } else if (isTranslated) {
                isTranslated = false;
                renderView.setTranslationY(0);
            }
        });
        // 布局回调驱动强制分辨率 letterbox:小窗/分屏/全屏切换等窗口尺寸变化后按当前窗口重算。
        // onConfigurationChanged 等回调期窗口尺寸尚未稳定(还是过渡值),letterbox 以布局结果为准;
        // 对比基准与计算基准同为 TextureView 父容器实测尺寸,保证输入换算与显示区域同源
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (!FCLBridge.FORCE_RESOLUTION) {
                return;
            }
            ViewGroup container = (ViewGroup) renderView.getParent();
            if (container == null) {
                return;
            }
            int width = container.getWidth();
            int height = container.getHeight();
            if (width == 0 || (width == lastLetterboxWidth && height == lastLetterboxHeight)) {
                return;
            }
            applyForceResolutionLayout();
        });
    }

    /**
     * 应用/撤销强制分辨率的 TextureView letterbox 布局：开启时视图按 FORCE_RESOLUTION_SCALE
     * 等比缩放并水平居中，关闭时恢复全屏。游戏内菜单实时修改强制分辨率时也会调用。
     */
    public void applyForceResolutionLayout() {
        ViewGroup.LayoutParams params = renderView.getLayoutParams();
        // letterbox 基准用 TextureView 父容器的实测尺寸,与视图布局落定区域同源,
        // 吸收小窗等窗口形态的装饰 inset 差异;容器与本窗口均尚未布局时(onCreate 早期)
        // 回退启动器快照,布局落定后由布局回调按实测重算
        ViewGroup container = (ViewGroup) renderView.getParent();
        View decorView = getWindow().getDecorView();
        int screenWidth;
        int screenHeight;
        if (container.getWidth() > 0 && container.getHeight() > 0) {
            screenWidth = container.getWidth();
            screenHeight = container.getHeight();
        } else if (decorView.getWidth() > 0 && decorView.getHeight() > 0) {
            screenWidth = decorView.getWidth();
            screenHeight = decorView.getHeight();
        } else {
            screenWidth = AndroidUtilKt.getScreenWidth();
            screenHeight = AndroidUtilKt.getScreenHeight();
        }
        lastLetterboxWidth = screenWidth;
        lastLetterboxHeight = screenHeight;
        if (FCLBridge.FORCE_RESOLUTION) {
            FCLBridge.FORCE_RESOLUTION_SCALE = (float) screenHeight / FCLBridge.FORCE_RESOLUTION_HEIGHT;
            params.width = (int) (FCLBridge.FORCE_RESOLUTION_WIDTH * FCLBridge.FORCE_RESOLUTION_SCALE);
            params.height = (int) (FCLBridge.FORCE_RESOLUTION_HEIGHT * FCLBridge.FORCE_RESOLUTION_SCALE);
            FCLBridge.FORCE_RESOLUTION_START_SIZE = (screenWidth - params.width) / 2;
            renderView.setX(FCLBridge.FORCE_RESOLUTION_START_SIZE);
        } else {
            FCLBridge.FORCE_RESOLUTION_SCALE = -1;
            FCLBridge.FORCE_RESOLUTION_START_SIZE = -1;
            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            renderView.setX(0);
        }
        renderView.setLayoutParams(params);
    }

    /** 按当前模式计算游戏渲染窗口尺寸：强制分辨率取固定值,普通模式 = 视图尺寸 × windowScale(宽含 cursorOffset),工具页用默认值 */
    private int[] resolveWindowSize(int viewWidth, int viewHeight) {
        if (menuType != MenuType.GAME) {
            return new int[]{FCLBridge.DEFAULT_WIDTH, FCLBridge.DEFAULT_HEIGHT};
        }
        if (FCLBridge.FORCE_RESOLUTION) {
            return new int[]{FCLBridge.FORCE_RESOLUTION_WIDTH, FCLBridge.FORCE_RESOLUTION_HEIGHT};
        }
        double factor = fclBridge.getScaleFactor();
        int width = (int) ((viewWidth + ((GameMenu) menu).getMenuSetting().getCursorOffset()) * factor);
        int height = (int) (viewHeight * factor);
        return new int[]{width, height};
    }

    /**
     * 应用“请求最高刷新率”策略（游戏菜单设置开关，默认开）：
     * 窗口级 preferredDisplayModeId 硬请求同分辨率下的最高刷新率档位，
     * surface 级 setFrameRate 投票（CHANGE_FRAME_RATE_ALWAYS，非无缝切档的机型也生效）。
     * 关闭时清除两类请求，回落系统自适应刷新。
     */
    public void applyMaxRefreshRatePolicy() {
        Display display = currentDisplay();
        if (display == null) return;
        if (!isMaxRefreshRateEnabled()) {
            requestedRefreshRate = 0f;
            setPreferredDisplayModeId(0);
            clearSurfaceFrameRate();
            return;
        }
        Display.Mode best = maxRefreshRateMode(display);
        requestedRefreshRate = best.getRefreshRate();
        setPreferredDisplayModeId(best.getModeId());
        voteMaxDisplayRefreshRate();
    }

    private boolean isMaxRefreshRateEnabled() {
        return menu instanceof GameMenu
                && ((GameMenu) menu).getMenuSetting().isRequestMaxRefreshRate();
    }

    /** 当前关联的 Display；API 30 前走已废弃的 getDefaultDisplay */
    @Nullable
    private Display currentDisplay() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return getDisplay();
        }
        @SuppressWarnings("deprecation")
        Display display = ((WindowManager) getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
        return display;
    }

    /**
     * surface 级投票：请求系统将屏幕切换到设备支持的最高刷新率，避免游戏帧率被系统限制在自选的较低刷新档位
     *
     * 参考 MinecraftGLSurface（https://github.com/AngelAuraMC/Amethyst-Android/blob/v3_openjdk/app_pojavlauncher/src/main/java/net/kdt/pojavlaunch/MinecraftGLSurface.java）
     */
    private void voteMaxDisplayRefreshRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        Display display = currentDisplay();
        if (gameSurface == null || display == null) return;
        gameSurface.setFrameRate(
                maxRefreshRateMode(display).getRefreshRate(),
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                Surface.CHANGE_FRAME_RATE_ALWAYS
        );
    }

    /** 在与当前模式同分辨率的档位中取最高刷新率档（只比同分辨率，避免选到低分辨率高刷档） */
    private Display.Mode maxRefreshRateMode(Display display) {
        Display.Mode current = display.getMode();
        Display.Mode best = current;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() == current.getPhysicalWidth()
                    && mode.getPhysicalHeight() == current.getPhysicalHeight()
                    && mode.getRefreshRate() > best.getRefreshRate()) {
                best = mode;
            }
        }
        return best;
    }

    /** modeId 传 0 表示清除窗口的显示模式偏好 */
    private void setPreferredDisplayModeId(int modeId) {
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        if (attributes.preferredDisplayModeId == modeId) return;
        attributes.preferredDisplayModeId = modeId;
        getWindow().setAttributes(attributes);
    }

    /** 清除 surface 的帧率投票。clearFrameRate 是 API 34 才有的方法，按 33 守卫会在 Android 13 上 NoSuchMethodError */
    private void clearSurfaceFrameRate() {
        if (gameSurface == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            gameSurface.clearFrameRate();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // API 30~33 没有 clearFrameRate,按规范投 0 帧率即等价清除
            gameSurface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
        }
    }

    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surfaceTexture, int i, int i1) {
        attachGameSurface(new Surface(surfaceTexture), surfaceTexture, i, i1);
    }

    private void attachGameSurface(Surface nativeSurface, @Nullable SurfaceTexture surfaceTexture, int i, int i1) {
        fclBridge.setSurfaceDestroyed(false);
        fclBridge.setSurfaceTexture(surfaceTexture);
        Logging.LOG.info("Game output attached: " + renderView.getClass().getSimpleName() + " generation=" + generation);
        gameSurface = nativeSurface;
        applyMaxRefreshRatePolicy();
        if (isRunning) {
            CallbackBridge.setupBridgeWindow(nativeSurface);
            SdlBridge.prepareSurface(this, nativeSurface, (ViewGroup) renderView.getParent(), this);
            // surface 重建后新 SurfaceTexture 的 buffer 回落视图尺寸,须按当前模式恢复渲染尺寸并
            // 重发窗口状态,否则渲染 buffer 与游戏窗口尺寸错位(黑边、点击与 UI 不对齐)
            int[] size = resolveWindowSize(i, i1);
            resizeGameBuffer(size[0], size[1]);
            CallbackBridge.windowWidth = size[0];
            CallbackBridge.windowHeight = size[1];
            SdlBridge.syncResolution(size[0], size[1]);
            fclBridge.pushEventWindow(size[0], size[1]);
            menu.onGraphicOutput();
            return;
        }
        isRunning = true;
        Logging.LOG.log(Level.INFO, "surface ready, start jvm now!");
        int[] size = resolveWindowSize(i, i1);
        int width = size[0];
        int height = size[1];
        if (menuType == MenuType.GAME) {
            // Keep keyboard focus and pointer capture, without Android's full-view tint.
            if (gameHolder != null && Build.VERSION.SDK_INT >= 26) renderView.setDefaultFocusHighlightEnabled(false);
            menu.getInput().initExternalController(renderView);
            GameOption gameOption = new GameOption(Objects.requireNonNull(menu.getBridge()).getGameDir());
            gameOption.set("fullscreen", "false");
            gameOption.set("overrideWidth", String.valueOf(width));
            gameOption.set("overrideHeight", String.valueOf(height));
            gameOption.save();
        }
        resizeGameBuffer(width, height);
        // SDL 集成：初始化 SDL 运行时并绑定 Surface（游戏 JVM 侧 SDL_Init 时再完成加载）
        CallbackBridge.windowWidth = width;
        CallbackBridge.windowHeight = height;
        SdlBridge.prepareSurface(this, nativeSurface, (ViewGroup) renderView.getParent(), this);
        fclBridge.execute(nativeSurface, menu.getCallbackBridge());
        fclBridge.pushEventWindow(width, height);
    }

    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surfaceTexture, int i, int i1) {
        syncRenderSize();
    }

    public void resizeGameBuffer(int width, int height) {
        if (width <= 0 || height <= 0) return;
        if (gameHolder != null) {
            gameHolder.setFixedSize(width, height);
        } else if (renderView instanceof TextureView texture && texture.getSurfaceTexture() != null) {
            texture.getSurfaceTexture().setDefaultBufferSize(width, height);
        }
    }

    private void awaitFrame(SurfaceView view, int token, int attempt) {
        if (generation != token || gameSurface == null || isDestroyed()) return;
        if (attempt >= 300) {
            menu.onGraphicOutput();
            output = 2;
            return;
        }
        Bitmap pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(view, pixel, result -> {
                pixel.recycle();
                if (token != generation || isDestroyed()) return;
                if (result == PixelCopy.SUCCESS) {
                    menu.onGraphicOutput();
                    output = 2;
                } else {
                    view.postDelayed(() -> awaitFrame(view, token, attempt + 1), 200);
                }
            }, view.getHandler());
        } catch (IllegalArgumentException ex) {
            pixel.recycle();
            view.postDelayed(() -> awaitFrame(view, token, attempt + 1), 200);
        }
    }

    private void syncRenderSize() {
        if (gameSurface == null || !gameSurface.isValid() || renderView.getWidth() <= 0 || renderView.getHeight() <= 0) return;
        int[] size = resolveWindowSize(renderView.getWidth(), renderView.getHeight());
        int width = size[0];
        int height = size[1];
        resizeGameBuffer(width, height);
        CallbackBridge.windowWidth = width;
        CallbackBridge.windowHeight = height;
        // SDL 侧同步分辨率
        SdlBridge.syncResolution(width, height);
        fclBridge.pushEventWindow(width, height);
    }

    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surfaceTexture) {
        detachGameSurface();
        return true;
    }

    private void detachGameSurface() {
        Logging.LOG.info("Game output detached: generation=" + generation);
        generation++;
        fclBridge.setSurfaceTexture(null);
        fclBridge.setSurfaceDestroyed(true);
        gameSurface = null;
        if (SdlBridge.getSdlEnabled() && SDLActivity.getSDLSurface() != null) {
            SDLActivity.getSDLSurface().surfaceDestroyed();
        }
    }

    private int output = 0;

    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surfaceTexture) {
        if (menuType == MenuType.GAME) {
            ((GameMenu) menu).captureMagnifierFrame();
        }
        if (output == 1) {
            menu.onGraphicOutput();
            output++;
        }
        if (output < 1) {
            output++;
        }
    }

    @Override
    protected void onPause() {
        if (menu != null) {
            menu.onPause();
        }
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_FOCUSED, 0);
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 0);
        setSdlWindowFocus(false);
        super.onPause();
    }

    @Override
    protected void onResume() {
        if (menu != null) {
            menu.onResume();
        }
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_FOCUSED, 1);
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_HOVERED, 1);
        setSdlWindowFocus(true);
        super.onResume();
    }

    @Override
    protected void onStart() {
        super.onStart();
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 1);
    }

    @Override
    protected void onStop() {
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_VISIBLE, 0);
        super.onStop();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean handleEvent = true;
        if (menu != null && menuType == MenuType.GAME) {
            if (!(handleEvent = menu.getInput().handleKeyEvent(event))) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && !((GameMenu) menu).getTouchCharInput().isEnabled()) {
                    if (event.getAction() != KeyEvent.ACTION_UP)
                        return true;
                    menu.getInput().sendKeyEvent(FCLKeycodes.KEY_ESC, true);
                    menu.getInput().sendKeyEvent(FCLKeycodes.KEY_ESC, false);
                    return true;
                } else if ((event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP)) {
                    MenuView menuView = ((GameMenu) menu).getMenuView();
                    if (menuView.getAlpha() == 0 || menuView.getVisibility() == View.INVISIBLE) {
                        DrawerLayout drawerLayout = (DrawerLayout) menu.getLayout();
                        if (drawerLayout.isDrawerOpen(GravityCompat.START) || drawerLayout.isDrawerOpen(GravityCompat.END)) {
                            if (event.getAction() == KeyEvent.ACTION_UP) {
                                drawerLayout.closeDrawers();
                                volumeDownTime = System.currentTimeMillis();
                            }
                        } else {
                            if (System.currentTimeMillis() - volumeDownTime > 800) {
                                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                                    return true;
                                } else {
                                    drawerLayout.openDrawer(GravityCompat.START, true);
                                    drawerLayout.openDrawer(GravityCompat.END, true);
                                }
                            } else {
                                volumeDownTime = System.currentTimeMillis();
                            }
                        }
                    }
                }
            }
        }
        return handleEvent;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (menu != null && menuType == MenuType.GAME) {
            if (menu.getInput().handleGenericMotionEvent(event)) {
                return true;
            }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (renderView != null) renderView.post(this::syncRenderSize);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 窗口尺寸变化(分屏、小窗、折叠屏等)后恢复渲染状态:buffer 与窗口事件按新视图尺寸重发,
        // 强制分辨率 letterbox 由布局回调按稳定后的窗口尺寸重算(回调期 decorView 尺寸尚未稳定)
        if (renderView != null) renderView.post(this::syncRenderSize);
    }

    @Override
    protected void onDestroy() {
        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
        }
        Terracotta.setWaiting(this, true);
        CallbackBridge.resetInputState();
        SdlBridge.reset();
        FliteTts.shutdown();
        GameService.stop(this);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        CallbackBridge.nativeSetWindowAttrib(LwjglGlfwKeycode.GLFW_FOCUSED, hasFocus ? 1 : 0);
        // 启动器自身的弹窗（快捷输入、发送键值等）会短暂抢走窗口焦点，游戏此时仍在运行，
        // 不能转发失焦，否则游戏的“失去焦点时暂停”会弹出暂停菜单；真正的失焦跟随 onPause 转发
        if (hasFocus) {
            setSdlWindowFocus(true);
        }
        if (menu == null || menuType != MenuType.GAME) {
            return;
        }
        if (!hasFocus) {
            CallbackBridge.resetInputState();
            // 窗口失焦后系统会释放捕获并可能吞掉按键 UP，Java 侧状态一并复位防卡键
            menu.getInput().resetExternalMouseState();
        } else {
            menu.getInput().ensurePointerCapture();
        }
    }

    /**
     * 窗口焦点转交 SDL：本活动不继承 SDLActivity，SDL 窗口的焦点事件只能在此转达，
     * 否则失焦清理输入的实现不会生效——例如 Cleanroom 的 SDL 窗口在失焦时释放仍按下的按键与鼠标键，
     * 并把失焦状态反馈给 LWJGL 2 兼容层的 Display.isActive()，
     * 参考 Window 的焦点处理
     * （https://github.com/CleanroomMC/Cleanroom/blob/0.7.14-alpha/module/cleanroom/src/main/java/com/cleanroommc/client/sdl/Window.java）
     *
     * 焦点跟随活动的前后台状态而非窗口焦点：窗口失焦可能来自启动器弹窗，
     * 此时游戏仍在运行，转发失焦会触发游戏的“失去焦点时暂停”
     */
    private void setSdlWindowFocus(boolean focused) {
        if (sdlWindowFocused == focused) {
            return;
        }
        sdlWindowFocused = focused;
        if (!SdlBridge.getSdlEnabled()) {
            return;
        }
        try {
            SDLActivity.nativeFocusChanged(focused);
        } catch (Throwable throwable) {
            Logging.LOG.log(Level.WARNING, "Failed to forward window focus to SDL", throwable);
        }
    }

    /**
     * SDL 会在窗口创建时按窗口宽高动态请求方向，可能切到 sensorPortrait，
     * 此处强制锁定横向（跟随传感器），保证游戏画面方向一致
     */
    @Override
    public void setRequestedOrientation(int requestedOrientation) {
        super.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    /**
     * SDL 原生层（Android_JNI_ShowMessageBox）会在宿主对象的运行时类上按名
     * 查找 messageboxShowMessageBox；本宿主非 SDLActivity 子类，必须桥接到
     * SDLActivity 的静态实现，否则查找失败会带着 pending 异常触发 JniAbort
     */
    @Keep
    public int messageboxShowMessageBox(int flags, String title, String message,
                                        int[] buttonFlags, int[] buttonIds,
                                        String[] buttonTexts, int[] colors) {
        return SDLActivity.messageboxShowMessageBox(this, flags, title, message,
                buttonFlags, buttonIds, buttonTexts, colors);
    }
}
