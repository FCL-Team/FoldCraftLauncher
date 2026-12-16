//
// Created by mio on 2024/8/20.
//

#ifndef FOLD_CRAFT_LAUNCHER_VIRGL_H
#define FOLD_CRAFT_LAUNCHER_VIRGL_H

#include "ctxbridges/renderer_config.h"

void* virglGetCurrentContext();
void loadSymbolsVirGL();
int virglInit();
void virglSwapBuffers();
void virglMakeCurrent(void* window);
void* virglCreateContext(void* contextSrc);
void virglSwapInterval(int interval);

#endif //FOLD_CRAFT_LAUNCHER_VIRGL_H
