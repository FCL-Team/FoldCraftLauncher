#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "environ/environ.h"
#include "virgl_bridge.h"
#include "loader_dlopen.h"

#define CLIENT_EGL_FUNCTIONS(X) \
    X(GetPlatformDisplay) X(Initialize) X(BindAPI) X(ChooseConfig) \
    X(CreateContext) X(CreatePbufferSurface) X(MakeCurrent) X(GetCurrentContext) \
    X(DestroySurface) X(DestroyContext) X(Terminate) X(ReleaseThread) X(GetError)
#define DECLARE(name) static __typeof__(&egl##name) client##name;
CLIENT_EGL_FUNCTIONS(DECLARE)
#undef DECLARE

static void *client_library;
static unsigned (*egl_frontbuffer)(EGLDisplay, EGLSurface);
static void (*client_finish)(void);
static EGLDisplay display = EGL_NO_DISPLAY;
static EGLConfig config;
static pthread_mutex_t contexts_mutex = PTHREAD_MUTEX_INITIALIZER;
struct client_context {
    void *context;
    EGLSurface surface;
    int width, height;
    struct client_context *next;
};
static struct client_context *contexts;
static bool load(void) {
    const char *path = getenv("POJAVEXEC_EGL");
    if (!path || !(client_library = loader_dlopen((char *)path, NULL, RTLD_NOW | RTLD_LOCAL))) {
        fprintf(stderr, "VirGL: EGL load failed: %s\n", path ? dlerror() : "path missing");
        return false;
    }
#define LOAD(name) \
    client##name = dlsym(client_library, "egl" #name); \
    if (!client##name) return false;
    CLIENT_EGL_FUNCTIONS(LOAD)
#undef LOAD
    void *(*resolve)(const char *) = dlsym(client_library, "eglGetProcAddress");
    egl_frontbuffer = dlsym(client_library, "MesaEGLGetVtestFrontbuffer");
    client_finish = resolve ? resolve("glFinish") : NULL;
    if (!egl_frontbuffer) return false;
    return client_finish && egl_frontbuffer;
}
static bool init(void) {
    display = clientGetPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, NULL, NULL);
    const EGLint attrs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE
    };
    EGLint count = 0;
    if (display == EGL_NO_DISPLAY || !clientInitialize(display, NULL, NULL) ||
        !clientBindAPI(EGL_OPENGL_API) ||
        !clientChooseConfig(display, attrs, &config, 1, &count) || !count) {
        fprintf(stderr, "VirGL: EGL initialization failed: %04x\n", clientGetError());
        if (display != EGL_NO_DISPLAY) clientTerminate(display);
        display = EGL_NO_DISPLAY;
        return 0;
    }
    return true;
}
static void *create(void *share) {
    struct client_context *ctx = calloc(1, sizeof(*ctx));
    if (!ctx) return NULL;
    if (clientBindAPI(EGL_OPENGL_API)) {
        const EGLint attrs[] = {EGL_CONTEXT_MAJOR_VERSION_KHR, 3,
            EGL_CONTEXT_MINOR_VERSION_KHR, 2,
            EGL_CONTEXT_OPENGL_PROFILE_MASK_KHR, EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT_KHR, EGL_NONE};
        ctx->context = clientCreateContext(display, config, share, attrs);
    }
    if (!ctx->context) {
        free(ctx);
        return NULL;
    }
    pthread_mutex_lock(&contexts_mutex);
    ctx->next = contexts;
    contexts = ctx;
    pthread_mutex_unlock(&contexts_mutex);
    return ctx->context;
}

static void *current(void) { return clientGetCurrentContext ? clientGetCurrentContext() : NULL; }
static void make_current(void *context) {
    if (!context) {
        clientMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        return;
    }
    int width = pojav_environ->savedWidth;
    int height = pojav_environ->savedHeight;
    if (width <= 0 || height <= 0 || (size_t)width > SIZE_MAX / 4 / (size_t)height)
        return;
    pthread_mutex_lock(&contexts_mutex);
    struct client_context *ctx = contexts;
    while (ctx && ctx->context != context) ctx = ctx->next;
    if (ctx && clientBindAPI(EGL_OPENGL_API)) {
        if (ctx->width != width || ctx->height != height) {
            const EGLint attrs[] = {EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE};
            EGLSurface surface = clientCreatePbufferSurface(display, config, attrs);
            if (!surface) goto done;
            if (!clientMakeCurrent(display, surface, surface, context)) {
                clientDestroySurface(display, surface);
                goto done;
            }
            if (ctx->surface) clientDestroySurface(display, ctx->surface);
            ctx->surface = surface;
            ctx->width = width;
            ctx->height = height;
        } else if (!clientMakeCurrent(display, ctx->surface, ctx->surface, context)) {
            fprintf(stderr, "VirGL: eglMakeCurrent failed: %04x\n", clientGetError());
        }
    }
 done:
    pthread_mutex_unlock(&contexts_mutex);
}

static uint32_t frontbuffer(void) {
    void *context = current();
    make_current(context);
    client_finish();
    unsigned handle = 0;
    pthread_mutex_lock(&contexts_mutex);
    struct client_context *ctx = contexts;
    while (ctx && ctx->context != context) ctx = ctx->next;
    if (ctx) handle = egl_frontbuffer(display, ctx->surface);
    pthread_mutex_unlock(&contexts_mutex);
    return handle;
}
static void terminate(void) {
    make_current(NULL);
    pthread_mutex_lock(&contexts_mutex);
    while (contexts) {
        struct client_context *ctx = contexts;
        contexts = ctx->next;
        clientDestroyContext(display, ctx->context);
        if (ctx->surface) clientDestroySurface(display, ctx->surface);
        free(ctx);
    }
    clientTerminate(display);
    clientReleaseThread();
    display = EGL_NO_DISPLAY;
    pthread_mutex_unlock(&contexts_mutex);
}
static bool initialized;
int virglEglInit(void) {
    if (initialized) return 1;
    if (!virglServerLoad() || !load()) return 0;
    int ret = virglServerStart();
    if (ret || !init()) {
        fprintf(stderr, "VirGL: initialization failed: %d\n", ret);
        virglServerStop();
        return 0;
    }
    initialized = true;
    printf("VirGL: Mesa 26.3.2 EGL / virglrenderer 1.3.0 / vtest Android ABI 1 ready\n");
    return 1;
}
void *virglEglCreateContext(void *share) { return initialized ? create(share) : NULL; }
void *virglEglGetCurrentContext(void) { return initialized ? current() : NULL; }
void virglEglMakeCurrent(void *context) { if (initialized) make_current(context); }
void virglEglSwapBuffers(void) {
    if (initialized && current()) virglServerPresent(frontbuffer());
}
void virglEglSwapInterval(int interval) { if (initialized) virglServerInterval(interval); }
void virglEglTerminate(void) {
    if (!initialized) return;
    terminate();
    virglServerStop();
    initialized = false;
}
