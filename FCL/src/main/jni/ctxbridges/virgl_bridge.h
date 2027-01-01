#ifndef VIRGL_BRIDGE_H
#define VIRGL_BRIDGE_H
#include <stdbool.h>
#include <stdint.h>
bool virglServerLoad(void);
int virglServerStart(void);
void virglServerPresent(uint32_t handle);
void virglServerInterval(int interval);
void virglServerStop(void);
int virglEglInit(void);
void *virglEglCreateContext(void *share);
void *virglEglGetCurrentContext(void);
void virglEglMakeCurrent(void *context);
void virglEglSwapBuffers(void);
void virglEglSwapInterval(int interval);
void virglEglTerminate(void);
int virglOsmInit(void);
void *virglOsmCreateContext(void *share);
void *virglOsmGetCurrentContext(void);
void virglOsmMakeCurrent(void *context);
void virglOsmSwapBuffers(void);
void virglOsmSwapInterval(int interval);
void virglOsmTerminate(void);
#endif
