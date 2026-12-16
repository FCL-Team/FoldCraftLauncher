#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <string.h>
#include <malloc.h>
#include <stdlib.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <unistd.h>
#include "environ/environ.h"
#include "gl_bridge.h"
#include "egl_loader.h"
#include "log.h"
#include "renderer_config.h"

//
// Created by maks on 17.09.2022.
//

static const char *g_LogTag = "GLBridge";
static __thread gl_render_window_t *currentBundle;
static EGLDisplay g_EglDisplay;
static gl_render_window_t *contexts;

// SFPEW 启用时上下文切换与呈现走包装层（记录线程本地上下文、swap 前清空立即模式批次），否则回落系统 EGL
static EGLBoolean bridge_eglMakeCurrent(EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx) {
    if (sfpew_eglMakeCurrent_p != NULL) return sfpew_eglMakeCurrent_p(dpy, draw, read, ctx);
    return eglMakeCurrent_p(dpy, draw, read, ctx);
}

static EGLBoolean bridge_eglSwapBuffers(EGLDisplay dpy, EGLSurface draw) {
    if (sfpew_eglSwapBuffers_p != NULL) return sfpew_eglSwapBuffers_p(dpy, draw);
    return eglSwapBuffers_p(dpy, draw);
}

// SFPEW 启用时建上下文同样走包装层：native-profile 逐上下文自动开关以包装层
// 看到建上下文请求为前提；包装库缺入口（NULL）或未启用层时回落底座 EGL
static EGLContext bridge_eglCreateContext(EGLDisplay dpy, EGLConfig config, EGLContext share, const EGLint *attrib_list) {
    if (sfpew_eglCreateContext_p != NULL) return sfpew_eglCreateContext_p(dpy, config, share, attrib_list);
    return eglCreateContext_p(dpy, config, share, attrib_list);
}

bool gl_init() {
    if (!dlsym_EGL()) return false;
    g_EglDisplay = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
    if (g_EglDisplay == EGL_NO_DISPLAY) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "%s",
                            "eglGetDisplay_p(EGL_DEFAULT_DISPLAY) returned EGL_NO_DISPLAY");
        return false;
    }
    if (eglInitialize_p(g_EglDisplay, 0, 0) != EGL_TRUE) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglInitialize_p() failed: %04x",
                            eglGetError_p());
        return false;
    }
    return true;
}

gl_render_window_t *gl_get_current() {
    return currentBundle;
}

static void gl4esi_get_display_dimensions(int *width, int *height) {
    if (currentBundle == NULL) goto zero;
    EGLSurface surface = currentBundle->surface;
    // Fetch dimensions from the EGL surface - the most reliable way
    EGLBoolean result_width = eglQuerySurface_p(g_EglDisplay, surface, EGL_WIDTH, width);
    EGLBoolean result_height = eglQuerySurface_p(g_EglDisplay, surface, EGL_HEIGHT, height);
    if (!result_width || !result_height) goto zero;
    return;

    zero:
    // No idea what to do, but feeding gl4es incorrect or non-initialized dimensions may be
    // a bad idea. Set to zero in case of errors.
    *width = 0;
    *height = 0;
}

gl_render_window_t *gl_init_context(gl_render_window_t *share) {
    const char *renderer = getenv("POJAV_RENDERER");
    bool mesa = pojav_environ->config_renderer == RENDERER_MESA_GALLIUM_ZINK ||
                pojav_environ->config_renderer == RENDERER_MESA_GALLIUM_FREEDRENO;
    gl_render_window_t *bundle = malloc(sizeof(gl_render_window_t));
    if (!bundle) return NULL;
    memset(bundle, 0, sizeof(gl_render_window_t));
    EGLint egl_attributes[] = {EGL_BLUE_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_RED_SIZE, 8, EGL_ALPHA_SIZE,
                               8, EGL_DEPTH_SIZE, 24, EGL_SURFACE_TYPE,
                               EGL_WINDOW_BIT | EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
                               mesa ? EGL_OPENGL_BIT : EGL_OPENGL_ES2_BIT, EGL_NONE};
    EGLint num_configs = 0;

    if (eglChooseConfig_p(g_EglDisplay, egl_attributes, NULL, 0, &num_configs) != EGL_TRUE) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglChooseConfig_p() failed: %04x",
                            eglGetError_p());
        free(bundle);
        return NULL;
    }
    if (num_configs == 0) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "%s",
                            "eglChooseConfig_p() found no matching config");
        free(bundle);
        return NULL;
    }

    // Get the first matching config
    eglChooseConfig_p(g_EglDisplay, egl_attributes, &bundle->config, 1, &num_configs);
    eglGetConfigAttrib_p(g_EglDisplay, bundle->config, EGL_NATIVE_VISUAL_ID, &bundle->format);

    {
        EGLBoolean bindResult;
        if (mesa || (renderer && strncmp(renderer, "opengles3_desktopgl", 19) == 0)) {
            printf("EGLBridge: Binding to desktop OpenGL\n");
            bindResult = eglBindAPI_p(EGL_OPENGL_API);
        } else {
            printf("EGLBridge: Binding to OpenGL ES\n");
            bindResult = eglBindAPI_p(EGL_OPENGL_ES_API);
        }
        if (!bindResult) {
            printf("EGLBridge: bind failed: %04x\n", eglGetError_p());
            free(bundle);
            return NULL;
        }
    }

    // LIBGL_ES 未设置时回落 GLES 2，避免 strtol 解引用空指针
    const char *libgl_es_str = getenv("LIBGL_ES");
    int libgl_es = libgl_es_str != NULL ? (int) strtol(libgl_es_str, NULL, 0) : 2;
    if (libgl_es < 0 || libgl_es > INT16_MAX) libgl_es = 2;
    const EGLint egl_context_attributes[] = {EGL_CONTEXT_CLIENT_VERSION, libgl_es, EGL_NONE};
    const EGLint mesa_context_attributes[] = {
            EGL_CONTEXT_MAJOR_VERSION_KHR, 3, EGL_CONTEXT_MINOR_VERSION_KHR, 2,
            EGL_CONTEXT_OPENGL_PROFILE_MASK_KHR, EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT_KHR,
            EGL_NONE
    };
    bundle->context = bridge_eglCreateContext(g_EglDisplay, bundle->config,
                                              share == NULL ? EGL_NO_CONTEXT : share->context,
                                              mesa ? mesa_context_attributes : egl_context_attributes);

    if (bundle->context == EGL_NO_CONTEXT) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag,
                            "eglCreateContext() finished with error: %04x",
                            eglGetError_p());
        free(bundle);
        return NULL;
    }
    bundle->next = contexts;
    contexts = bundle;
    return bundle;
}

void gl_swap_surface(gl_render_window_t *bundle) {
    /*
     * In some cases (see MinecraftGLSurface.start(), android kills the surface automatically for
     * us, if we try to release/destroy it, we SIGSEGV. Check if we are -19x-19 or some other
     * invalid value and skip the release because Android decided to handle releasing it for us.
     * This goes against every piece of documentation I have ever seen but who actually reads those?
     *
     * Some drivers take forever to properly destroy the surface, they do it part at a time or
     * some other garbage while SIGSEGVing us if we try releasing while they're in the middle of
     * turning the surface dead. This makes the width and height make it look valid when it actually
     * isn't so we wait for them and hope there is no race condition of both us and Android trying
     * to release the surface. This seems driver dependent as AVD and Waydroid do not need 0.75s
     * to set the bloody height and width to their proper values. They just do it, instantly.
     */
    usleep(750000); // An overkill amount of time to wait for a surface to finish dying
    int32_t nativeWindowWidth = ANativeWindow_getWidth(pojav_environ->pojavWindow);
    int32_t nativeWindowHeight = ANativeWindow_getHeight(pojav_environ->pojavWindow);
    if ((nativeWindowWidth > 0) || (nativeWindowHeight > 0)) {
        FCL_LOG("Native surface dimensions (%d x %d)",
                nativeWindowWidth, nativeWindowHeight);
        if (bundle->nativeSurface != NULL) {
            ANativeWindow_release(bundle->nativeSurface);
        }
        if (bundle->surface != NULL) eglDestroySurface_p(g_EglDisplay, bundle->surface);
    } else {
        FCL_LOG("Native surface dimensions (%d x %d) are invalid! Assuming android has already released window.\n",
                nativeWindowWidth, nativeWindowHeight);
    }
    if (bundle->newNativeSurface != NULL) {
        FCL_LOG("Switching to new native surface");
        bundle->nativeSurface = bundle->newNativeSurface;
        bundle->newNativeSurface = NULL;
        ANativeWindow_acquire(bundle->nativeSurface);
        ANativeWindow_setBuffersGeometry(bundle->nativeSurface, 0, 0, bundle->format);
        bundle->surface = eglCreateWindowSurface_p(g_EglDisplay, bundle->config,
                                                   bundle->nativeSurface, NULL);
    } else {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag,
                            "No new native surface, switching to 1x1 pbuffer");
        bundle->nativeSurface = NULL;
        const EGLint pbuffer_attrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        bundle->surface = eglCreatePbufferSurface_p(g_EglDisplay, bundle->config, pbuffer_attrs);
    }
    //eglMakeCurrent_p(g_EglDisplay, bundle->surface, bundle->surface, bundle->context);
}

void gl_make_current(gl_render_window_t *bundle) {
    if (bundle == NULL) {
        if (bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) {
            currentBundle = NULL;
        }
        return;
    }
    bool hasSetMainWindow = false;
    if (pojav_environ->mainWindowBundle == NULL) {
        pojav_environ->mainWindowBundle = (basic_render_window_t *) bundle;
        __android_log_print(ANDROID_LOG_INFO, g_LogTag, "Main window bundle is now %p",
                            pojav_environ->mainWindowBundle);
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
        hasSetMainWindow = true;
    }
    __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                        "Making current, surface=%p, nativeSurface=%p, newNativeSurface=%p",
                        bundle->surface, bundle->nativeSurface, bundle->newNativeSurface);
    if (bundle->surface == NULL) { //it likely will be on the first run
        gl_swap_surface(bundle);
    }
    if (bridge_eglMakeCurrent(g_EglDisplay, bundle->surface, bundle->surface, bundle->context)) {
        currentBundle = bundle;
    } else {
        if (hasSetMainWindow) {
            pojav_environ->mainWindowBundle->newNativeSurface = NULL;
            gl_swap_surface((gl_render_window_t *) pojav_environ->mainWindowBundle);
            pojav_environ->mainWindowBundle = NULL;
        }
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglMakeCurrent returned with error: %04x",
                            eglGetError_p());
    }

}

void gl_swap_buffers() {
    if (!currentBundle) return;
    if (currentBundle->state == STATE_RENDERER_NEW_WINDOW) {
        bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE,
                              EGL_NO_CONTEXT); //detach everything to destroy the old EGLSurface
        gl_swap_surface(currentBundle);
        bridge_eglMakeCurrent(g_EglDisplay, currentBundle->surface, currentBundle->surface,
                              currentBundle->context);
        currentBundle->state = STATE_RENDERER_ALIVE;
    }
    if (currentBundle->surface != NULL)
        if (!bridge_eglSwapBuffers(g_EglDisplay, currentBundle->surface) &&
            eglGetError_p() == EGL_BAD_SURFACE) {
            bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            currentBundle->newNativeSurface = NULL;
            gl_swap_surface(currentBundle);
            bridge_eglMakeCurrent(g_EglDisplay, currentBundle->surface, currentBundle->surface,
                                  currentBundle->context);
            __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                                "The window has died, awaiting window change");
        }

}

void gl_setup_window() {
    if (pojav_environ->mainWindowBundle != NULL) {
        __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                            "Main window bundle is not NULL, changing state");
        pojav_environ->mainWindowBundle->state = STATE_RENDERER_NEW_WINDOW;
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
    }
}

void gl_swap_interval(int swapInterval) {
    if (pojav_environ->force_vsync) swapInterval = 1;

    eglSwapInterval_p(g_EglDisplay, swapInterval);
}

void gl_terminate(void) {
    if (g_EglDisplay == EGL_NO_DISPLAY) return;
    bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    while (contexts) {
        gl_render_window_t *bundle = contexts;
        contexts = bundle->next;
        if (bundle->surface) eglDestroySurface_p(g_EglDisplay, bundle->surface);
        if (sfpew_eglDestroyContext_p) sfpew_eglDestroyContext_p(g_EglDisplay, bundle->context);
        else eglDestroyContext_p(g_EglDisplay, bundle->context);
        if (bundle->nativeSurface) ANativeWindow_release(bundle->nativeSurface);
        free(bundle);
    }
    currentBundle = NULL;
    pojav_environ->mainWindowBundle = NULL;
    eglTerminate_p(g_EglDisplay);
    eglReleaseThread_p();
    g_EglDisplay = EGL_NO_DISPLAY;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_PojavRendererInit_nativeInitGl4esInternals(JNIEnv *env, jclass clazz,
                                                                 jobject function_provider) {
    __android_log_print(ANDROID_LOG_INFO, g_LogTag, "GL4ES internals initializing...");
    jclass funcProviderClass = (*env)->GetObjectClass(env, function_provider);
    jmethodID method_getFunctionAddress = (*env)->GetMethodID(env, funcProviderClass,
                                                              "getFunctionAddress",
                                                              "(Ljava/lang/CharSequence;)J");
#define GETSYM(N) ((*env)->CallLongMethod(env, function_provider, method_getFunctionAddress, (*env)->NewStringUTF(env, N)));
    void (*set_getmainfbsize)(void (*new_getMainFBSize)(int *width, int *height)) = (void *) GETSYM(
            "set_getmainfbsize");
    if (set_getmainfbsize != NULL) {
        __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                            "GL4ES internals initialized dimension callback");
        set_getmainfbsize(gl4esi_get_display_dimensions);
    }
#undef GETSYM
}
