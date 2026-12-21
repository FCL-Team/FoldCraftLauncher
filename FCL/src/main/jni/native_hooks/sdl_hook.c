// Reference AAMC: https://github.com/AngelAuraMC/Amethyst-Android/blob/360d708262ff703d9b52782d20cd348410a33df5/app_pojavlauncher/src/main/jni/native_hooks/sdl_hook.c
// 移植自 ZalithLauncher2 feat/sdl3，SDL3 集成核心 hook
#include <stdbool.h>
#include <stdint.h>
#include <stdatomic.h>

#include "environ/environ.h"
#include "utils.h"
#include "native_hooks.h"

#include <bytehook.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <android/log.h>

#define LOG_TO_I(fmt, ...) printf(fmt "\n", ##__VA_ARGS__)
#define LOG_TO_W(fmt, ...) printf(fmt "\n", ##__VA_ARGS__)
#define LOG_TO_E(fmt, ...) printf(fmt "\n", ##__VA_ARGS__)

// --- 最小 SDL3 声明（仅 hook 所需；完整 headers 由 lwjgl-sdl 绑定侧提供） ---
typedef uint32_t SDL_InitFlags;
typedef struct SDL_Window SDL_Window;
typedef struct SDL_Rect {
    int x, y, w, h;
} SDL_Rect;

bool SDL_InitSubSystem(SDL_InitFlags flags);

bool SDL_SetHint(const char *name, const char *value);

bool SDL_SetTextInputArea(SDL_Window *window, const SDL_Rect *rect, int cursor);

void SDL_SetError(const char *fmt, ...);

const char *SDL_GetError(void);

SDL_Window *SDL_GetWindowFromEvent(const void *event);

SDL_Window *SDL_GetWindowFromID(uint32_t id);

bool SDL_GL_SetAttribute(int attr, int value);

bool SDL_GL_GetAttribute(int attr, int *value);

void *SDL_LoadObject(const char *path);

void SDL_UnloadObject(void *handle);

void *SDL_LoadFunction(void *handle, const char *name);

void *SDL_EGL_GetProcAddress(const char *proc);

SDL_Window *SDL_CreateWindow(const char *title, int w, int h, uint32_t flags);

SDL_Window *SDL_CreateWindowWithProperties(uint32_t props);

void SDL_DestroyWindow(SDL_Window *window);

bool SDL_SetWindowSize(SDL_Window *window, int w, int h);

// egl_bridge.c（libpojavexec.so），SDL 路径下经 EGL 交换代理计帧
void calculateFPS(void);

DECL_DLSYM(SDL_InitSubSystem)
DECL_DLSYM(SDL_SetHint);
DECL_DLSYM(SDL_SetTextInputArea);
DECL_DLSYM(SDL_SetError);
DECL_DLSYM(SDL_GetError);
DECL_DLSYM(SDL_GetWindowFromEvent)
DECL_DLSYM(SDL_GetWindowFromID)
DECL_DLSYM(SDL_GL_SetAttribute)
DECL_DLSYM(SDL_GL_GetAttribute)
DECL_DLSYM(SDL_LoadObject)
DECL_DLSYM(SDL_UnloadObject)
DECL_DLSYM(SDL_LoadFunction)
DECL_DLSYM(SDL_CreateWindow)
DECL_DLSYM(SDL_CreateWindowWithProperties)
DECL_DLSYM(SDL_DestroyWindow)
DECL_DLSYM(SDL_EGL_GetProcAddress)

typedef void *EGLDisplay;
typedef void *EGLConfig;
typedef int EGLint;
typedef int EGLBoolean;

typedef EGLBoolean (*eglChooseConfig_t)(EGLDisplay dpy, const EGLint *attrib_list,
                                        EGLConfig *configs,
                                        EGLint config_size, EGLint *num_config);

typedef void *(*eglCreateContext_t)(EGLDisplay dpy, EGLConfig config, void *share,
                                    const EGLint *attrib_list);

typedef EGLBoolean (*eglSwapBuffers_t)(EGLDisplay dpy, void *surface);

// EGL 常量（EGL/egl.h、EGL/eglext.h），避免引入完整 EGL 头
#define EGL_NONE              0x3038
#define EGL_RENDERABLE_TYPE   0x3040
#define EGL_OPENGL_BIT        0x0008
#define EGL_OPENGL_ES2_BIT    0x0004
#define EGL_OPENGL_ES3_BIT    0x0040
#define EGL_CONTEXT_CLIENT_VERSION    0x3098
#define EGL_CONTEXT_MAJOR_VERSION_KHR 0x3098  // 与 CLIENT_VERSION 同值
#define EGL_CONTEXT_MINOR_VERSION_KHR 0x30FB

// SDL_GL_* 属性（SDL_video.h），避免引入完整 SDL 头
#define SDL_GL_CONTEXT_MAJOR_VERSION 17
#define SDL_GL_CONTEXT_MINOR_VERSION 18
#define SDL_GL_CONTEXT_FLAGS 19
#define SDL_GL_CONTEXT_PROFILE_MASK 20
#define SDL_GL_CONTEXT_PROFILE_ES 0x0004
#define SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG 0x0002



// --- SDL 事件窗口解析修正 ---

// SDL 的 Android 后端中，鼠标焦点（mouse->focus）会被 SDL_UpdateMouseFocus 的坐标越界
// 判定意外清除（虚拟鼠标坐标经分辨率缩放后可超过 SDL window 尺寸）
// Android 同一时刻只会有一个窗口，事件解析失败时回落为之前成功解析出的唯一窗口

static SDL_Window *sdlLastEventWindow = NULL;

static SDL_Window *custom_SDL_GetWindowFromEvent_Func(const void *event) {
    SDL_Window *window = BYTEHOOK_CALL_PREV(custom_SDL_GetWindowFromEvent_Func,
                                            SDL_GetWindowFromEvent_t, event);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    BYTEHOOK_POP_STACK();
    return window;
}

static SDL_Window *custom_SDL_GetWindowFromID_Func(uint32_t id) {
    SDL_Window *window = BYTEHOOK_CALL_PREV(custom_SDL_GetWindowFromID_Func, SDL_GetWindowFromID_t,
                                            id);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    BYTEHOOK_POP_STACK();
    return window;
}

// --- SDL 事件窗口解析修正 ---

// --- 移动渲染器（ES 实现）下 SDL 创建 GL 上下文的宿主 EGL 兼容 ---

// 部分宿主 libEGL 不接受 RENDERABLE_TYPE 携带 ES3_BIT/OPENGL_BIT 的请求。
// 归一化为 ES2_BIT 仅用于首选 config 匹配失败后的兼容重试；
// 实际上下文版本由后续的 CLIENT_VERSION 决定，不受影响。
static EGLBoolean normalizeEglChooseConfigList(const EGLint *attrib_list, EGLint *fixed, int cap) {
    if (attrib_list == NULL) return 0;
    int n = 0;
    for (int i = 0; n < cap - 2; i += 2) {
        EGLint attr = attrib_list[i];
        EGLint val = attrib_list[i + 1];
        if (attr == EGL_NONE) {
            fixed[n] = EGL_NONE;
            fixed[n + 1] = 0;
            n += 2;
            break;
        }
        if (attr == EGL_RENDERABLE_TYPE) {
            if ((val & (EGL_OPENGL_ES3_BIT | EGL_OPENGL_BIT)) != 0 &&
                (val & EGL_OPENGL_ES2_BIT) == 0) {
                val = (val & ~(EGL_OPENGL_ES3_BIT | EGL_OPENGL_BIT)) | EGL_OPENGL_ES2_BIT;
            }
        }
        fixed[n] = attr;
        fixed[n + 1] = val;
        n += 2;
    }
    return n > 0;
}

// 部分宿主 libEGL 不识别 EGL_CONTEXT_MAJOR/MINOR_VERSION_KHR，
// 属性表携带即报 EGL_BAD_ATTRIBUTE。此处将其剔除，并在 ES 语义下
// 以 EGL_CONTEXT_CLIENT_VERSION 还原主版本；驱动对 "≥3.0" 类请求
// 返回其支持的最高 3.x，语义不变。
// 返回请求的主版本号供降级重试使用（无版本属性时为 0）。
static int normalizeEglContextAttribs(const EGLint *attrib_list, EGLint *fixed, int cap,
                                      bool esSemantics) {
    int version = 0;
    if (attrib_list == NULL) return 0;
    int n = 0;
    for (int i = 0; n < cap - 2; i += 2) {
        EGLint attr = attrib_list[i];
        EGLint val = attrib_list[i + 1];
        if (attr == EGL_NONE) break;
        // MAJOR 与 CLIENT_VERSION 同值，统一记录主版本后剔除
        if (attr == EGL_CONTEXT_MAJOR_VERSION_KHR) {
            if (version == 0) version = val;
            continue;
        }
        if (attr == EGL_CONTEXT_MINOR_VERSION_KHR) continue;
        fixed[n] = attr;
        fixed[n + 1] = val;
        n += 2;
    }
    // ES 上下文以 CLIENT_VERSION 表达主版本；桌面 GL 的 MAJOR/MINOR 不在此重建
    if (esSemantics && version > 0) {
        if (n >= cap - 2) return 0;
        fixed[n++] = EGL_CONTEXT_CLIENT_VERSION;
        fixed[n++] = version;
    }
    if (n >= cap - 2) return 0;
    fixed[n++] = EGL_NONE;
    fixed[n++] = 0;
    return version;
}

static bool isMobileGluesEgl(void) {
    const char *egl = getenv("POJAVEXEC_EGL");
    if (egl == NULL) return false;
    const char *base = strrchr(egl, '/');
    return strcasecmp(base != NULL ? base + 1 : egl, "libmobileglues.so") == 0;
}

// GLES 兼容仅用于移动 ES 渲染器；桌面 GL、OSMesa 与 VirGL 保持原始请求
static bool sdlGlesCompatEnabled(void) {
    const char *renderer = getenv("POJAV_RENDERER");
    if (renderer == NULL) return isMobileGluesEgl();
    if (strstr(renderer, "desktopgl") != NULL) return false;
    if (strncmp(renderer, "gallium_", 8) == 0) return false;
    if (strcmp(renderer, "custom_gallium") == 0 || strcmp(renderer, "vulkan_zink") == 0) return false;
    if (strncmp(renderer, "opengles", 8) == 0) return true;
    return isMobileGluesEgl();
}

// 渲染器声明的 ES 主版本（LIBGL_ES），失败兜底时避免把 ES3 后端降为 ES2
static int sdlGlesMajorVersion(void) {
    const char *value = getenv("LIBGL_ES");
    int version = value != NULL ? (int) strtol(value, NULL, 0) : 2;
    return version >= 2 && version <= 3 ? version : 2;
}

// forceEglProfileEs 已为 SDL 请求注入 ES profile
static bool sForcedEsProfile = false;

// --- SDL 的 EGL 函数解析接管 ---
// SDL 经 SDL_LoadFunction / SDL_EGL_GetProcAddress 取得 EGL 函数指针后直接调用
// （不走 PLT），故在解析出口注入代理，使上述归一化对所有调用路径生效。
static eglChooseConfig_t sOrigEglChooseConfig = NULL;
static eglCreateContext_t sOrigEglCreateContext = NULL;
static eglSwapBuffers_t sOrigEglSwapBuffers = NULL;

static void *
proxyEglCreateContext(EGLDisplay dpy, EGLConfig config, void *share, const EGLint *attrib_list) {
    if (sOrigEglCreateContext == NULL) {
        LOG_TO_E("SDL_Hook: eglCreateContext was not resolved");
        return NULL;
    }
    // 原始请求优先，保留游戏与渲染器声明的属性语义
    void *ctx = sOrigEglCreateContext(dpy, config, share, attrib_list);
    if (ctx != NULL || !sdlGlesCompatEnabled()) return ctx;

    bool esSemantics = sForcedEsProfile;
    EGLint fixed[64];
    int version = normalizeEglContextAttribs(attrib_list, fixed, 64, esSemantics);
    if (version == 0) return ctx;

    // 宿主拒绝 KHR 版本属性时，剔除后以 CLIENT_VERSION 重试
    LOG_TO_W("SDL_Hook: retrying eglCreateContext without KHR version attrs (CV=%d)", version);
    ctx = sOrigEglCreateContext(dpy, config, share, fixed);
    if (ctx != NULL || !esSemantics || version <= 2) return ctx;

    // 最后仅保留当前渲染器的 ES 主版本，避免 ES3 后端降为 ES2
    int fallbackVersion = sdlGlesMajorVersion();
    LOG_TO_W("SDL_Hook: retrying eglCreateContext with renderer ES version CV=%d after CV=%d failed",
             fallbackVersion, version);
    EGLint fallback[3] = {EGL_CONTEXT_CLIENT_VERSION, fallbackVersion, EGL_NONE};
    return sOrigEglCreateContext(dpy, config, share, fallback);
}

static EGLBoolean
proxyEglChooseConfig(EGLDisplay dpy, const EGLint *attrib_list, EGLConfig *configs,
                     EGLint config_size, EGLint *num_config) {
    if (sOrigEglChooseConfig == NULL) {
        LOG_TO_E("SDL_Hook: eglChooseConfig was not resolved");
        return 0;
    }
    // 原始请求优先；匹配失败时才归一化 RENDERABLE_TYPE 重试
    EGLBoolean result = sOrigEglChooseConfig(dpy, attrib_list, configs, config_size, num_config);
    if (result && (num_config == NULL || *num_config > 0)) return result;
    if (!sdlGlesCompatEnabled()) return result;

    // 兼容重试：放宽 config 匹配（见 normalizeEglChooseConfigList）
    EGLint fixed[64];
    if (!normalizeEglChooseConfigList(attrib_list, fixed, 64)) return result;
    EGLint fallbackCount = 0;
    EGLBoolean fallbackResult = sOrigEglChooseConfig(dpy, fixed, configs, config_size,
                                                     &fallbackCount);
    if (fallbackResult && num_config != NULL) *num_config = fallbackCount;
    LOG_TO_W("SDL_Hook: eglChooseConfig compatibility fallback result=%d count=%d",
             fallbackResult, fallbackCount);
    return fallbackResult;
}

// SDL may replace the Android EGLSurface on the UI thread while the game
// thread still has the old drawable current. Keep context ownership thread-local.
typedef EGLBoolean (*makeCurrentFn)(EGLDisplay, void *, void *, void *);
typedef void *(*createWindowFn)(EGLDisplay, EGLConfig, void *, const EGLint *);
static makeCurrentFn realBind;
static createWindowFn realWindow;
static atomic_uint windowSerial;
static _Thread_local unsigned boundSerial;
static _Thread_local EGLDisplay boundDisplay;
static _Thread_local void *boundContext;
static _Thread_local void *boundDraw;
static _Thread_local int attempts;

static void *trackWindow(EGLDisplay display, EGLConfig config, void *window, const EGLint *attrs) {
    void *result = realWindow(display, config, window, attrs);
    if (result) {
        unsigned serial = atomic_fetch_add(&windowSerial, 1) + 1;
        LOG_TO_I("FCL SurfaceView: EGL window created #%u", serial);
    }
    return result;
}

static EGLBoolean trackBind(EGLDisplay display, void *draw, void *read, void *context) {
    EGLBoolean ok = realBind(display, draw, read, context);
    if (ok) {
        boundContext = draw == read ? context : NULL;
        boundDisplay = display;
        boundDraw = draw;
        boundSerial = atomic_load(&windowSerial);
        attempts = 0;
    }
    return ok;
}

static EGLBoolean proxyEglSwapBuffers(EGLDisplay dpy, void *surface) {
    if (sOrigEglSwapBuffers == NULL) return 0;
    calculateFPS();
    unsigned serial = atomic_load(&windowSerial);
    bool recover = serial > 1 && surface && boundContext && boundDisplay == dpy &&
                   (boundSerial != serial || boundDraw != surface) && attempts < 3;
    if (recover) {
        attempts++;
        EGLBoolean ok = trackBind(dpy, surface, surface, boundContext);
        LOG_TO_I("FCL SurfaceView: render thread rebind #%u result=%d", serial, ok);
    }
    EGLBoolean swapped = sOrigEglSwapBuffers(dpy, surface);
    if (recover) LOG_TO_I("FCL SurfaceView: first swap #%u result=%d", serial, swapped);
    return swapped;
}

// bytehook 与 dlsym 两条解析路径共用 EGL 代理注入
static void *injectEglProxy(const char *name, void *resolved) {
    if (name == NULL) return resolved;
    if (resolved && strncmp(name, "egl", 3) == 0 && getenv("FCL_SURFACE_VIEW") && isMobileGluesEgl()) {
        if (strcmp(name, "eglMakeCurrent") == 0) {
            if (!realBind) realBind = (makeCurrentFn) resolved;
            return (void *) trackBind;
        }
        if (strcmp(name, "eglCreateWindowSurface") == 0) {
            if (!realWindow) realWindow = (createWindowFn) resolved;
            return (void *) trackWindow;
        }
    }
    if (strcmp(name, "eglChooseConfig") == 0) {
        if (resolved != NULL && sOrigEglChooseConfig == NULL) {
            sOrigEglChooseConfig = (eglChooseConfig_t) resolved;
        }
        if (sOrigEglChooseConfig != NULL && resolved != (void *) proxyEglChooseConfig) {
            resolved = (void *) proxyEglChooseConfig;
        }
    } else if (strcmp(name, "eglCreateContext") == 0) {
        if (resolved != NULL && sOrigEglCreateContext == NULL) {
            sOrigEglCreateContext = (eglCreateContext_t) resolved;
        }
        if (sOrigEglCreateContext != NULL && resolved != (void *) proxyEglCreateContext) {
            resolved = (void *) proxyEglCreateContext;
        }
    } else if (strcmp(name, "eglSwapBuffers") == 0) {
        if (resolved != NULL && sOrigEglSwapBuffers == NULL) {
            sOrigEglSwapBuffers = (eglSwapBuffers_t) resolved;
        }
        if (sOrigEglSwapBuffers != NULL && resolved != (void *) proxyEglSwapBuffers) {
            resolved = (void *) proxyEglSwapBuffers;
        }
    }
    return resolved;
}

// SDL_LoadFunction 解析出的 EGL 函数统一经过兼容代理
static void *custom_SDL_LoadFunction_Func(void *handle, const char *name) {
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_LoadFunction_Func, SDL_LoadFunction_t, handle, name);
    BYTEHOOK_POP_STACK();
    return injectEglProxy(name, r);
}

// SDL_EGL_GetProcAddress 可能绕过 SDL_LoadFunction，同样注入代理
static void *custom_SDL_EGLGetProcAddress_Func(const char *proc) {
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_EGLGetProcAddress_Func, SDL_EGL_GetProcAddress_t, proc);
    BYTEHOOK_POP_STACK();
    return injectEglProxy(proc, r);
}

// --- Vulkan 加载器一致性 ---
// 启动器经 EGLBridge 将 LWJGL 的 Vulkan 句柄重定向到私有命名空间中的
// 加载器副本（Turnip 链路，句柄记录于 VULKAN_PTR 环境变量）。
// MC 26.3 起 RenderPearl 要求 SDL 与 LWJGL 使用同一加载器实例
// （校验 vkGetInstanceProcAddr 指针一致），而 SDL 仅能按路径加载，
// 无法触及该私有实例。此处在 SDL 加载 Vulkan loader 时改还 VULKAN_PTR
// 句柄；对应句柄的引用计数由启动器持有，忽略 SDL 侧的卸载。
static void *custom_SDL_LoadObject_Func(const char *path) {
    if (path != NULL && strstr(path, "libvulkan") != NULL) {
        const char *vkptr = getenv("VULKAN_PTR");
        if (vkptr != NULL && vkptr[0] != '\0') {
            void *handle = (void *) (uintptr_t) strtoull(vkptr, NULL, 16);
            if (handle != NULL) return handle;
        }
    }
    void *r = BYTEHOOK_CALL_PREV(custom_SDL_LoadObject_Func, SDL_LoadObject_t, path);
    BYTEHOOK_POP_STACK();
    return r;
}

static void custom_SDL_UnloadObject_Func(void *handle) {
    const char *vkptr = getenv("VULKAN_PTR");
    if (vkptr != NULL && vkptr[0] != '\0') {
        void *vulkan_handle = (void *) (uintptr_t) strtoull(vkptr, NULL, 16);
        if (handle == vulkan_handle) return;
    }
    BYTEHOOK_CALL_PREV(custom_SDL_UnloadObject_Func, SDL_UnloadObject_t, handle);
    BYTEHOOK_POP_STACK();
}

// 首个成功创建的 SDL 窗口，后续创建请求将重定向到它
static SDL_Window *sPrimaryWindow = NULL;
// Each reused window owns an extra reference; keep the original alive until all are released.
static size_t sPrimaryWindowExtraRefs = 0;

static bool releasePrimaryWindow(SDL_Window *window) {
    if (window == sPrimaryWindow) {
        if (sPrimaryWindowExtraRefs > 0) {
            --sPrimaryWindowExtraRefs;
            return false;
        }
        sPrimaryWindow = NULL;
    }
    return true;
}

static void custom_SDL_DestroyWindow_Func(SDL_Window *window) {
    if (releasePrimaryWindow(window)) {
        BYTEHOOK_CALL_PREV(custom_SDL_DestroyWindow_Func, SDL_DestroyWindow_t, window);
    }
    BYTEHOOK_POP_STACK();
}

// --- Android 尺寸语义下的窗口缩放请求吞并 ---

// SDL3 的 Android 驱动不实现 SetWindowSize 回调，SDL_SetWindowSize 会直接返回
// SDL_Unsupported。Cleanroom 的 setInitialDisplayMode 在启动期硬调 window.size()
// （SDL.check 直接抛 SDLException），1.12.2 因此启动即崩。本集成模式下窗口尺寸
// 由注入的 Android Surface 决定（与创建时的请求值同理，见 reusePrimaryWindow），
// 缩放请求无实际意义，返回成功即可；调用方随后经 SDL_GetWindowSize 读回真实尺寸。
static bool custom_SDL_SetWindowSize_Func(SDL_Window *window, int w, int h) {
    (void) window;
    (void) w;
    (void) h;
    return true;
}

// launcher 集成通知与会话 hint 设置（InitSubSystem hook 与 dlsym 代理共用）
static bool sdlInitSubSystemPrepare(SDL_InitFlags flags) {
    // Call notifyLauncher on SDL_InitSubSystem, this sets up all the JNI stuff needed by SDL.
    TRY_ATTACH_ENV(dvm_env, pojav_environ->dalvikJavaVMPtr, "SDL_InitSubSystem failed!",
                   SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_SetError);
                           if (SDL_SetError_p)
                               SDL_SetError_p(
                                       "Failed to load SDL launcher integration android-side. This is not an SDL bug, please contact the launcher developer.");
                           return false;
    );

    // Just in case of bozo
    jint safeFlags;
    if (flags > INT32_MAX) {
        safeFlags = -1;
    } else safeFlags = (jint) flags;

    notifyLauncher(dvm_env, NOTIF_TYPE_SDL, (int[]) {ACTION_INIT_LAUNCHER_INTEGRATION, safeFlags},
                   2);

    // This is the normal for the launcher, the default in SDL is false.
    SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_SetHint);
    if (SDL_SetHint_p) SDL_SetHint_p("SDL_RETURN_KEY_HIDES_IME", "true");
    // FIXME: MobileGlues 的 EGL 参数处理与 sRGB framebuffer 不兼容
    if (isMobileGluesEgl() && SDL_SetHint_p) {
        SDL_SetHint_p("SDL_OPENGL_FORCE_SRGB_FRAMEBUFFER", "0");
    }
    // MC 按桌面惯例设置 SDL_ENABLE_SCREEN_KEYBOARD=0 来禁用平台软键盘（改用自绘 IME UI），
    // 但移动端依赖 SDL 唤起输入法；MC 在 SDL_Init 之前设置此 hint，
    // 本 hook 于 SDL_Init 时执行，此处覆盖回启用。
    if (SDL_SetHint_p) SDL_SetHint_p("SDL_ENABLE_SCREEN_KEYBOARD", "1");
    return true;
}

static bool custom_SDL_InitSubSystem_Func(SDL_InitFlags flags) {
    if (!sdlInitSubSystemPrepare(flags)) return false;
    // Call original func after doing all the needed setup
    bool r = BYTEHOOK_CALL_PREV(custom_SDL_InitSubSystem_Func, SDL_InitSubSystem_t, flags);
    if (!r) {
        SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_GetError);
        LOG_TO_E("SDL_Hook: SDL_InitSubsystem Error: %s", SDL_GetError_p());
    }
    BYTEHOOK_POP_STACK();
    return r;
}

// 移动 ES 渲染器：窗口创建前统一 GL profile 与版本；
// 桌面 GL / OSMesa / VirGL 路径保持游戏请求，不得被 ES 化
static void forceEglProfileEs(void) {
    if (!sdlGlesCompatEnabled()) return;
    SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_GL_SetAttribute);
    SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_GL_GetAttribute);
    if (SDL_GL_SetAttribute_p == NULL) return;

    int majorVersion = sdlGlesMajorVersion();
    SDL_GL_SetAttribute_p(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);
    SDL_GL_SetAttribute_p(SDL_GL_CONTEXT_MAJOR_VERSION, majorVersion);
    if (majorVersion == 2) {
        SDL_GL_SetAttribute_p(SDL_GL_CONTEXT_MINOR_VERSION, 0);
    }

    // GLES 不使用桌面 core profile 的 forward-compatible 标志
    if (SDL_GL_GetAttribute_p != NULL) {
        int flags = 0;
        if (SDL_GL_GetAttribute_p(SDL_GL_CONTEXT_FLAGS, &flags) &&
            (flags & SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG) != 0) {
            SDL_GL_SetAttribute_p(SDL_GL_CONTEXT_FLAGS,
                                  flags & ~SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG);
        }
    }
    sForcedEsProfile = true;
}

// --- Android 单窗口约束下的主窗口复用 ---

// SDL Android 后端同一进程内只支持一个窗口，而 MC 26.3 ss9 起 RenderPearl 在设备
// 初始化时会先创建一个隐藏工具窗口（GL 上下文依附其上），随后的主窗口创建将被拒绝
// 销毁工具窗口又会使其上的 GL surface 失效。故将后续创建请求重定向到首个窗口。

// 尺寸与方向均无需额外处理：
// 前者由 Android Surface 决定（创建时即取 Surface 尺寸，与请求值无关）
// 后者由 SDL_ORIENTATIONS hint 统一控制。
static SDL_Window *reusePrimaryWindow(void) {
    ++sPrimaryWindowExtraRefs;
    LOG_TO_I("SDL_Hook: reusing primary window %p", sPrimaryWindow);
    return sPrimaryWindow;
}

static SDL_Window *custom_SDL_CreateWindow_Func(const char *title, int w, int h, uint32_t flags) {
    forceEglProfileEs();
    if (sPrimaryWindow != NULL) return reusePrimaryWindow();
    SDL_Window *wnd = BYTEHOOK_CALL_PREV(custom_SDL_CreateWindow_Func, SDL_CreateWindow_t, title, w,
                                         h, flags);
    if (wnd != NULL) sPrimaryWindow = wnd;
    BYTEHOOK_POP_STACK();
    return wnd;
}

static SDL_Window *custom_SDL_CreateWindowWithProperties_Func(uint32_t props) {
    forceEglProfileEs();
    if (sPrimaryWindow != NULL) return reusePrimaryWindow();
    SDL_Window *wnd = BYTEHOOK_CALL_PREV(custom_SDL_CreateWindowWithProperties_Func,
                                         SDL_CreateWindowWithProperties_t, props);
    if (wnd != NULL) sPrimaryWindow = wnd;
    BYTEHOOK_POP_STACK();
    return wnd;
}

void create_sdl_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    // Don't set callee_path_name to anything besides NULL or else it won't be able to find the symbol
    bytehook_stub_t stub_SDL_InitSubSystem = bytehook_hook_all_p(NULL, "SDL_InitSubSystem",
                                                                 &custom_SDL_InitSubSystem_Func,
                                                                 NULL, NULL);
    bytehook_stub_t stub_SDL_GetWindowFromEvent = bytehook_hook_all_p(NULL,
                                                                      "SDL_GetWindowFromEvent",
                                                                      &custom_SDL_GetWindowFromEvent_Func,
                                                                      NULL, NULL);
    bytehook_stub_t stub_SDL_GetWindowFromID = bytehook_hook_all_p(NULL, "SDL_GetWindowFromID",
                                                                   &custom_SDL_GetWindowFromID_Func,
                                                                   NULL, NULL);
    // 窗口创建前强制 ES profile（覆盖 SDL3 的两种窗口创建入口）
    bytehook_stub_t stub_SDL_CreateWindow = bytehook_hook_all_p(NULL, "SDL_CreateWindow",
                                                                &custom_SDL_CreateWindow_Func, NULL,
                                                                NULL);
    bytehook_stub_t stub_SDL_CreateWindowWithProperties = bytehook_hook_all_p(NULL,
                                                                              "SDL_CreateWindowWithProperties",
                                                                              &custom_SDL_CreateWindowWithProperties_Func,
                                                                              NULL, NULL);
    // 接管 SDL 的 EGL 函数解析，注入归一化代理
    bytehook_stub_t stub_SDL_LoadFunction = bytehook_hook_all_p(NULL, "SDL_LoadFunction",
                                                                &custom_SDL_LoadFunction_Func, NULL,
                                                                NULL);
    // SDL_EGL_GetProcAddress 可能绕过 SDL_LoadFunction，补齐同一代理
    bytehook_stub_t stub_SDL_EGLGetProcAddress = bytehook_hook_all_p(NULL,
                                                                     "SDL_EGL_GetProcAddress",
                                                                     &custom_SDL_EGLGetProcAddress_Func,
                                                                     NULL, NULL);
    // Vulkan 加载器一致性：SDL 侧改用启动器重定向的加载器句柄
    bytehook_stub_t stub_SDL_LoadObject = bytehook_hook_all_p(NULL, "SDL_LoadObject",
                                                              &custom_SDL_LoadObject_Func, NULL,
                                                              NULL);
    bytehook_stub_t stub_SDL_UnloadObject = bytehook_hook_all_p(NULL, "SDL_UnloadObject",
                                                                &custom_SDL_UnloadObject_Func, NULL,
                                                                NULL);
    // 主窗口销毁跟踪，配合窗口复用（见 custom_SDL_DestroyWindow_Func）
    bytehook_stub_t stub_SDL_DestroyWindow = bytehook_hook_all_p(NULL, "SDL_DestroyWindow",
                                                                 &custom_SDL_DestroyWindow_Func,
                                                                 NULL, NULL);
    // Android 尺寸语义下吞并缩放请求（见 custom_SDL_SetWindowSize_Func）
    bytehook_stub_t stub_SDL_SetWindowSize = bytehook_hook_all_p(NULL, "SDL_SetWindowSize",
                                                                 &custom_SDL_SetWindowSize_Func,
                                                                 NULL, NULL);
    LOG_TO_I(
            "SDL_Hook: Successfully initialized SDL hooks, stubs: InitSubSystem=%p GetWindowFromEvent=%p GetWindowFromID=%p LoadFunction=%p EGLGetProcAddress=%p CreateWindow=%p CreateWindowWithProps=%p LoadObject=%p UnloadObject=%p DestroyWindow=%p SetWindowSize=%p",
            stub_SDL_InitSubSystem, stub_SDL_GetWindowFromEvent, stub_SDL_GetWindowFromID,
            stub_SDL_LoadFunction, stub_SDL_EGLGetProcAddress,
            stub_SDL_CreateWindow, stub_SDL_CreateWindowWithProperties,
            stub_SDL_LoadObject, stub_SDL_UnloadObject, stub_SDL_DestroyWindow,
            stub_SDL_SetWindowSize);
}

// ---------- dlsym 层代理 ----------
// LWJGL 的 org.lwjgl.sdl 绑定（以及 glfwstub 等）经 dlopen+dlsym 解析 SDL 函数指针后
// 再调用，bytehook 的 hook_all（GOT 导入补丁）拦截不到这类调用。customDlsym
// （sdl_dlopen_hook.c）在 dlsym 出口把下表符号换成这里的代理：代理内直接调用缓存的
// 真实 SDL 函数，与上方 hook 共用同一套主窗口复用/launcher 集成逻辑，但不依赖
// bytehook 的调用上下文（不使用 CALL_PREV/POP_STACK）。

typedef bool (*sdlInitSubSystem_t)(SDL_InitFlags);

typedef SDL_Window *(*sdlCreateWindow_t)(const char *, int, int, uint32_t);

typedef SDL_Window *(*sdlCreateWindowWithProperties_t)(uint32_t);

typedef void (*sdlDestroyWindow_t)(SDL_Window *);

typedef SDL_Window *(*sdlGetWindowFromEvent_t)(const void *);

typedef SDL_Window *(*sdlGetWindowFromID_t)(uint32_t);

typedef void *(*sdlLoadObject_t)(const char *);

typedef void *(*sdlLoadFunction_t)(void *, const char *);

typedef void *(*sdlEglGetProcAddress_t)(const char *);

typedef void (*sdlUnloadObject_t)(void *);

typedef bool (*sdlSetWindowSize_t)(SDL_Window *, int, int);

static sdlInitSubSystem_t realSdlInitSubSystem;
static sdlCreateWindow_t realSdlCreateWindow;
static sdlCreateWindowWithProperties_t realSdlCreateWindowWithProperties;
static sdlDestroyWindow_t realSdlDestroyWindow;
static sdlGetWindowFromEvent_t realSdlGetWindowFromEvent;
static sdlGetWindowFromID_t realSdlGetWindowFromID;
static sdlLoadObject_t realSdlLoadObject;
static sdlLoadFunction_t realSdlLoadFunction;
static sdlEglGetProcAddress_t realSdlEglGetProcAddress;
static sdlUnloadObject_t realSdlUnloadObject;
static sdlSetWindowSize_t realSdlSetWindowSize;

static bool proxy_SDL_InitSubSystem(SDL_InitFlags flags) {
    if (!sdlInitSubSystemPrepare(flags)) return false;
    bool result = realSdlInitSubSystem(flags);
    if (!result) {
        SET_DLSYM_PTR(dlopen("libSDL3.so", RTLD_NOLOAD), SDL_GetError);
        LOG_TO_E("SDL_Hook: SDL_InitSubsystem Error: %s", SDL_GetError_p());
    }
    return result;
}

static SDL_Window *proxy_SDL_CreateWindow(const char *title, int w, int h, uint32_t flags) {
    forceEglProfileEs();
    if (sPrimaryWindow != NULL) return reusePrimaryWindow();
    SDL_Window *window = realSdlCreateWindow(title, w, h, flags);
    if (window != NULL) sPrimaryWindow = window;
    return window;
}

static SDL_Window *proxy_SDL_CreateWindowWithProperties(uint32_t props) {
    forceEglProfileEs();
    if (sPrimaryWindow != NULL) return reusePrimaryWindow();
    SDL_Window *window = realSdlCreateWindowWithProperties(props);
    if (window != NULL) sPrimaryWindow = window;
    return window;
}

static void proxy_SDL_DestroyWindow(SDL_Window *window) {
    if (releasePrimaryWindow(window)) realSdlDestroyWindow(window);
}

static SDL_Window *proxy_SDL_GetWindowFromEvent(const void *event) {
    SDL_Window *window = realSdlGetWindowFromEvent(event);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    return window;
}

static SDL_Window *proxy_SDL_GetWindowFromID(uint32_t id) {
    SDL_Window *window = realSdlGetWindowFromID(id);
    if (window != NULL) {
        sdlLastEventWindow = window;
    } else if (sdlLastEventWindow != NULL) {
        window = sdlLastEventWindow;
    }
    return window;
}

static void *proxy_SDL_LoadObject(const char *path) {
    if (path != NULL && strstr(path, "libvulkan") != NULL) {
        const char *vkptr = getenv("VULKAN_PTR");
        if (vkptr != NULL && vkptr[0] != '\0') {
            void *handle = (void *) (uintptr_t) strtoull(vkptr, NULL, 16);
            if (handle != NULL) return handle;
        }
    }
    return realSdlLoadObject(path);
}

static void *proxy_SDL_LoadFunction(void *handle, const char *name) {
    return injectEglProxy(name, realSdlLoadFunction(handle, name));
}

// 与 custom_SDL_EGLGetProcAddress_Func 同一语义，服务 dlsym 解析的调用方
static void *proxy_SDL_EGLGetProcAddress(const char *proc) {
    return injectEglProxy(proc, realSdlEglGetProcAddress(proc));
}

static void proxy_SDL_UnloadObject(void *handle) {
    const char *vkptr = getenv("VULKAN_PTR");
    if (vkptr != NULL && vkptr[0] != '\0') {
        void *vulkanHandle = (void *) (uintptr_t) strtoull(vkptr, NULL, 16);
        if (handle == vulkanHandle) return;
    }
    realSdlUnloadObject(handle);
}

// 与 custom_SDL_SetWindowSize_Func 同一语义，服务 dlsym 解析的调用方
static bool proxy_SDL_SetWindowSize(SDL_Window *window, int w, int h) {
    (void) window;
    (void) w;
    (void) h;
    return true;
}

/** customDlsym 出口：把 SDL 符号解析换成 dlsym 层代理；返回 NULL 表示不拦截 */
void *sdlDlsymProxy(const char *symbol, void *real) {
    if (strcmp(symbol, "SDL_InitSubSystem") == 0) {
        if (realSdlInitSubSystem == NULL) realSdlInitSubSystem = (sdlInitSubSystem_t) real;
        return (void *) proxy_SDL_InitSubSystem;
    }
    if (strcmp(symbol, "SDL_CreateWindow") == 0) {
        if (realSdlCreateWindow == NULL) realSdlCreateWindow = (sdlCreateWindow_t) real;
        return (void *) proxy_SDL_CreateWindow;
    }
    if (strcmp(symbol, "SDL_CreateWindowWithProperties") == 0) {
        if (realSdlCreateWindowWithProperties == NULL)
            realSdlCreateWindowWithProperties = (sdlCreateWindowWithProperties_t) real;
        return (void *) proxy_SDL_CreateWindowWithProperties;
    }
    if (strcmp(symbol, "SDL_DestroyWindow") == 0) {
        if (realSdlDestroyWindow == NULL) realSdlDestroyWindow = (sdlDestroyWindow_t) real;
        return (void *) proxy_SDL_DestroyWindow;
    }
    if (strcmp(symbol, "SDL_GetWindowFromEvent") == 0) {
        if (realSdlGetWindowFromEvent == NULL)
            realSdlGetWindowFromEvent = (sdlGetWindowFromEvent_t) real;
        return (void *) proxy_SDL_GetWindowFromEvent;
    }
    if (strcmp(symbol, "SDL_GetWindowFromID") == 0) {
        if (realSdlGetWindowFromID == NULL) realSdlGetWindowFromID = (sdlGetWindowFromID_t) real;
        return (void *) proxy_SDL_GetWindowFromID;
    }
    if (strcmp(symbol, "SDL_LoadObject") == 0) {
        if (realSdlLoadObject == NULL) realSdlLoadObject = (sdlLoadObject_t) real;
        return (void *) proxy_SDL_LoadObject;
    }
    if (strcmp(symbol, "SDL_LoadFunction") == 0) {
        if (realSdlLoadFunction == NULL) realSdlLoadFunction = (sdlLoadFunction_t) real;
        return (void *) proxy_SDL_LoadFunction;
    }
    if (strcmp(symbol, "SDL_EGL_GetProcAddress") == 0) {
        if (realSdlEglGetProcAddress == NULL)
            realSdlEglGetProcAddress = (sdlEglGetProcAddress_t) real;
        return (void *) proxy_SDL_EGLGetProcAddress;
    }
    if (strcmp(symbol, "SDL_UnloadObject") == 0) {
        if (realSdlUnloadObject == NULL) realSdlUnloadObject = (sdlUnloadObject_t) real;
        return (void *) proxy_SDL_UnloadObject;
    }
    if (strcmp(symbol, "SDL_SetWindowSize") == 0) {
        if (realSdlSetWindowSize == NULL) realSdlSetWindowSize = (sdlSetWindowSize_t) real;
        return (void *) proxy_SDL_SetWindowSize;
    }
    return NULL;
}

SDL_Window *sdlHookGetPrimaryWindow(void) {
    return sPrimaryWindow;
}
