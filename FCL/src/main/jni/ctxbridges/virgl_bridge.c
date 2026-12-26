#include <android/native_window.h>
#include <dlfcn.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "loader_dlopen.h"
#include "environ/environ.h"
#include "virgl_bridge.h"

static void *server_library;
static int (*server_start)(ANativeWindow *, const char *);
static int (*server_present)(uint32_t);
static int (*server_interval)(int);
static void (*server_stop)(void);

bool virglServerLoad(void) {
    if (server_library) return true;
    const char *native_dir = getenv("POJAV_NATIVEDIR");
    char *path = NULL;
    const char *plugin_path = getenv("VIRGL_TEST_SERVER");
    if (plugin_path) path = strdup(plugin_path);
    else if (!native_dir || asprintf(&path, "%s/libvirgl_test_server.so", native_dir) < 0)
        return false;
    if (!path) return false;
    server_library = loader_dlopen(path, NULL, RTLD_NOW | RTLD_LOCAL);
    free(path);
    if (!server_library) {
        fprintf(stderr, "VirGL: server load failed: %s\n", dlerror());
        return false;
    }
    unsigned (*abi_version)(void) = dlsym(server_library, "vtest_android_abi_version");
    server_start = dlsym(server_library, "vtest_android_start");
    server_present = dlsym(server_library, "vtest_android_present");
    server_interval = dlsym(server_library, "vtest_android_swap_interval");
    server_stop = dlsym(server_library, "vtest_android_stop");
    if (!abi_version || abi_version() != 1 || !server_start || !server_present ||
        !server_interval || !server_stop) {
        fprintf(stderr, "VirGL: incompatible vtest Android ABI\n");
        dlclose(server_library);
        server_library = NULL;
        return false;
    }
    return true;
}

int virglServerStart(void) {
    const char *socket_path = getenv("VTEST_SOCKET_NAME");
    if (!server_start || !socket_path) return -EINVAL;
    return server_start(pojav_environ->pojavWindow, socket_path);
}
void virglServerPresent(uint32_t handle) {
    int ret = server_present(handle);
    if (ret && ret != -EAGAIN) fprintf(stderr, "VirGL: present failed: %d\n", ret);
}
void virglServerInterval(int interval) {
    if (server_interval(interval)) fprintf(stderr, "VirGL: swap interval failed\n");
}
void virglServerStop(void) { if (server_stop) server_stop(); }
