/*
 * Copyright (c) 2013, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <pthread.h>
#include <unistd.h>
// Boardwalk: missing include
#include <string.h>

#include "fcl/fcl_internal.h"
#include "utils.h"


// Uncomment to try redirect signal handling to JVM
// #define TRY_SIG2JVM

// PojavLancher: fixme: are these wrong?
#define FULL_VERSION "1.8.0-internal"
#define DOT_VERSION "1.8"

static const char *const_progname = "java";
static const char *const_launcher = "openjdk";
static const char **const_jargs = NULL;
static const char **const_appclasspath = NULL;
static const jboolean const_javaw = JNI_FALSE;
static const jboolean const_cpwildcard = JNI_TRUE;
static const jint const_ergo_class = 0; // DEFAULT_POLICY

typedef jint JLI_Launch_func(int argc, char **argv, /* main argc, argc */
                             int jargc, const char **jargv,          /* java args */
                             int appclassc, const char **appclassv,  /* app classpath */
                             const char *fullversion,                /* full version defined */
                             const char *dotversion,                 /* dot version defined */
                             const char *pname,                      /* program name */
                             const char *lname,                      /* launcher name */
                             jboolean javaargs,                      /* JAVA_ARGS */
                             jboolean cpwildcard,                    /* classpath wildcard*/
                             jboolean javaw,                         /* windows-only javaw */
                             jint ergo                               /* ergonomics class policy */
);

struct {
    sigset_t tracked_sigset;
    int pipe[2];
} abort_waiter_data;

// 触发 abort 的线程 id，供 abort_waiter 线程输出崩溃现场
static volatile pid_t abort_signal_tid;

#define ABORT_MAPS_MAX_LINES 300
#define ABORT_MAPS_MAX_BYTES (32 * 1024)

// 崩溃路径写日志不能阻塞在管道上：临时切为非阻塞，写完恢复
static void dump_write(const char *data, size_t size) {
    if (size == 0) {
        return;
    }
    int flags = fcntl(STDERR_FILENO, F_GETFL);
    if (flags < 0 || fcntl(STDERR_FILENO, F_SETFL, flags | O_NONBLOCK) < 0) {
        return;
    }
    while (size > 0) {
        ssize_t written = write(STDERR_FILENO, data, size);
        if (written > 0) {
            data += written;
            size -= (size_t) written;
        } else if (written < 0 && errno == EINTR) {
            continue;
        } else {
            // 管道已满或写入失败时丢弃剩余日志，不能卡住崩溃处理
            break;
        }
    }
    fcntl(STDERR_FILENO, F_SETFL, flags);
}

// 崩溃现场输出：读取 /proc/self/maps 并用 write() 写 stderr。
// 崩溃线程可能正持有 malloc / 标准流锁，这里只做栈上格式化，不走 stdio 输出路径
static void dump_abort_info(int signal) {
    char header[256];
    int length = snprintf(header, sizeof(header),
                          "[FCL] native abort: signal %d (%s), pid %d, tid %d\n",
                          signal, strsignal(signal), (int) getpid(), (int) abort_signal_tid);
    if (length > 0) {
        size_t size = (size_t) length < sizeof(header) ? (size_t) length : sizeof(header) - 1;
        dump_write(header, size);
    }

    int maps = open("/proc/self/maps", O_RDONLY | O_CLOEXEC);
    if (maps < 0) {
        return;
    }
    char read_buffer[8192];
    char line[512];
    size_t line_length = 0;
    int printed = 0;
    size_t printed_bytes = 0;
    int truncated = 0;
    ssize_t count;
    for (;;) {
        do {
            count = read(maps, read_buffer, sizeof(read_buffer));
        } while (count < 0 && errno == EINTR);
        if (count <= 0) {
            if (count < 0) {
                truncated = 1;
            }
            break;
        }
        for (ssize_t i = 0; i < count; i++) {
            char c = read_buffer[i];
            if (c == '\n') {
                line[line_length] = '\0';
                // 除 .so 外还要带上 /system/bin/linker64 这类无后缀的 ELF
                if (line_length > 0 && (strstr(line, ".so") != NULL || strstr(line, "linker") != NULL)) {
                    size_t line_bytes = line_length + 1;
                    if (printed >= ABORT_MAPS_MAX_LINES ||
                        line_bytes > ABORT_MAPS_MAX_BYTES - printed_bytes) {
                        truncated = 1;
                        break;
                    }
                    dump_write(line, line_length);
                    dump_write("\n", 1);
                    printed++;
                    printed_bytes += line_bytes;
                }
                line_length = 0;
            } else if (line_length + 1 < sizeof(line)) {
                line[line_length++] = c;
            }
        }
        if (truncated) {
            break;
        }
    }
    close(maps);
    if (truncated) {
        static const char notice[] = "[FCL] maps truncated\n";
        dump_write(notice, sizeof(notice) - 1);
    }
}

_Noreturn static void *abort_waiter_thread(void *extraArg) {
    // Don't allow this thread to receive signals this thread is tracking.
    // We should only receive them externally.
    pthread_sigmask(SIG_BLOCK, &abort_waiter_data.tracked_sigset, NULL);
    int signal;
    // Block for reading the signal ID until it arrives
    ssize_t read_length;
    do {
        read_length = read(abort_waiter_data.pipe[0], &signal, sizeof(int));
    } while (read_length < 0 && errno == EINTR);
    if (read_length != (ssize_t) sizeof(int)) {
        // 读不到原始信号号时按 SIGABRT 兜底，不跳过现场输出和退出流程
        signal = SIGABRT;
    }
    // 先把崩溃现场写进游戏日志，再走原有的退出流程
    dump_abort_info(signal);
    // Die
    nominal_exit(signal);
}

_Noreturn static void abort_waiter_handler(int signal) {
    abort_signal_tid = gettid();
    // Write the final signal into the pipe and block forever.
    write(abort_waiter_data.pipe[1], &signal, sizeof(int));
    while (1) {}
}

static void abort_waiter_setup() {
    // Only abort on SIGABRT as the JVM either emits SIGABRT or SIGKILL (which we can't catch)
    // when a fatal crash occurs. Still, keep expandability if we would want to add more
    // user-friendly fatal signals in the future.
    const static int tracked_signals[] = {SIGABRT};
    const static int ntracked = (sizeof(tracked_signals) / sizeof(tracked_signals[0]));
    struct sigaction sigactions[ntracked];
    sigemptyset(&abort_waiter_data.tracked_sigset);
    for (size_t i = 0; i < ntracked; i++) {
        sigaddset(&abort_waiter_data.tracked_sigset, tracked_signals[i]);
        // 结构体必须整体初始化，否则 sa_mask / sa_flags 会带着栈上的残留值注册
        memset(&sigactions[i], 0, sizeof(sigactions[i]));
        sigactions[i].sa_handler = abort_waiter_handler;
        sigemptyset(&sigactions[i].sa_mask);
    }
    if (pipe(abort_waiter_data.pipe) != 0) {
        printf("Failed to set up aborter pipe: %s\n", strerror(errno));
        return;
    }
    pthread_t waiter_thread;
    int result;
    if ((result = pthread_create(&waiter_thread, NULL, abort_waiter_thread, NULL)) != 0) {
        printf("Failed to start up waiter thread: %s", strerror(result));
        for (int i = 0; i < 2; i++) close(abort_waiter_data.pipe[i]);
        return;
    }
    // Only set the sigactions *after* we have already set up the pipe and the thread.
    for (size_t i = 0; i < ntracked; i++) {
        if (sigaction(tracked_signals[i], &sigactions[i], NULL) != 0) {
            // Not returning here because we may have set some handlers successfully.
            // Some handling is better than no handling.
            printf("Failed to set signal handler for signal %d: %s\n", tracked_signals[i], strerror(errno));
        }
    }
}

static jint launchJVM(int margc, char **margv) {
    void *libjli = dlopen("libjli.so", RTLD_LAZY | RTLD_GLOBAL);

    // Unset all signal handlers to create a good slate for JVM signal detection.
    struct sigaction clean_sa;
    memset(&clean_sa, 0, sizeof(struct sigaction));
    for (int sigid = SIGHUP; sigid < NSIG; sigid++) {
        // For some reason Android specifically checks if you set SIGSEGV to SIG_DFL.
        // There's probably a good reason for that but the signal handler here is
        // temporary and will be replaced by the Java VM's signal/crash handler.
        // Work around the warning by using SIG_IGN for SIGSEGV
        if (sigid == SIGSEGV) clean_sa.sa_handler = SIG_IGN;
        else clean_sa.sa_handler = SIG_DFL;
        sigaction(sigid, &clean_sa, NULL);
    }
    // Set up the thread that will abort the launcher with an user-facing dialog on a signal.
    abort_waiter_setup();

    // Boardwalk: silence
    // LOGD("JLI lib = %x", (int)libjli);
    if (NULL == libjli) {
        FCL_INTERNAL_LOG("JLI lib = NULL: %s", dlerror());
        return -1;
    }
    FCL_LOG("Found JLI lib");

    JLI_Launch_func *pJLI_Launch =
            (JLI_Launch_func *) dlsym(libjli, "JLI_Launch");
    // Boardwalk: silence
    // LOGD("JLI_Launch = 0x%x", *(int*)&pJLI_Launch);

    if (NULL == pJLI_Launch) {
        FCL_INTERNAL_LOG("JLI_Launch = NULL");
        return -1;
    }

    FCL_LOG("Calling JLI_Launch");

    return pJLI_Launch(margc, margv,
                       0, NULL, // sizeof(const_jargs) / sizeof(char *), const_jargs,
                       0, NULL, // sizeof(const_appclasspath) / sizeof(char *), const_appclasspath,
                       FULL_VERSION,
                       DOT_VERSION,
                       *margv, // (const_progname != NULL) ? const_progname : *margv,
                       *margv, // (const_launcher != NULL) ? const_launcher : *margv,
                       (const_jargs != NULL) ? JNI_TRUE : JNI_FALSE,
                       const_cpwildcard, const_javaw, const_ergo_class);
/*
   return pJLI_Launch(argc, argv,
       0, NULL, 0, NULL, FULL_VERSION,
       DOT_VERSION, *margv, *margv, // "java", "openjdk",
       JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);
*/
}

/*
 * Class:     com_oracle_dalvik_VMLauncher
 * Method:    launchJVM
 * Signature: ([Ljava/lang/String;)I
 */

jint JNICALL
Java_com_oracle_dalvik_VMLauncher_launchJVM(JNIEnv *env, jclass clazz, jobjectArray argsArray) {
    jint res = 0;

    if (argsArray == NULL) {
        FCL_LOG("Args array null, returning");
        //handle error
        return 0;
    }

    int argc = (*env)->GetArrayLength(env, argsArray);
    char **argv = convert_to_char_array(env, argsArray);

    FCL_LOG("Done processing args");

    res = launchJVM(argc, argv);

    FCL_LOG("Going to free args");
    free_char_array(env, argsArray, argv);

    FCL_LOG("Free done");

    return res;
}
