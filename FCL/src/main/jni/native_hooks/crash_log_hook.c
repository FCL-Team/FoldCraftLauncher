// 游戏进程内 bionic / ART / linker 的致命错误信息默认只写 logcat，stdout/stderr 看不到。
// 这里在 abort 相关出口上做转发，把消息同步写进 stderr（已重定向到游戏日志管道）。

#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <unistd.h>

#include "fcl/fcl_internal.h"
#include "native_hooks.h"

// 崩溃路径写日志不能阻塞在管道上：临时切为非阻塞，写完恢复
static void crash_log_write_raw(const char *data, size_t size) {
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

// 用栈上缓冲格式化后直接写 fd，不走 stdio 输出路径
static void crash_log_write(const char *format, ...) {
    char buffer[1024];
    va_list args;
    va_start(args, format);
    int length = vsnprintf(buffer, sizeof(buffer), format, args);
    va_end(args);
    if (length <= 0) {
        return;
    }
    size_t size = (size_t) length < sizeof(buffer) ? (size_t) length : sizeof(buffer) - 1;
    crash_log_write_raw(buffer, size);
}

typedef void (*abort_func_t)(void);

static void custom_abort(void) {
    // abort() 不会返回，这里不需要 BYTEHOOK_POP_STACK()；
    // 返回地址减 1 会落进调用指令范围，便于 addr2line 归因到调用点
    crash_log_write("[FCL-native] abort() called, caller: %p\n",
                    (void *) ((uintptr_t) BYTEHOOK_RETURN_ADDRESS() - 1));
    BYTEHOOK_CALL_PREV(custom_abort, abort_func_t);
}

typedef void (*assert2_func_t)(const char *file, int line, const char *function, const char *expression);

static void custom_assert2(const char *file, int line, const char *function, const char *expression) {
    crash_log_write("[FCL-native] assert failed: %s:%d %s: %s\n",
                    file != NULL ? file : "?", line,
                    function != NULL ? function : "?",
                    expression != NULL ? expression : "?");
    // __assert2 不会返回，这里不需要 BYTEHOOK_POP_STACK()
    BYTEHOOK_CALL_PREV(custom_assert2, assert2_func_t, file, line, function, expression);
}

typedef void (*set_abort_message_func_t)(const char *message);

static void custom_set_abort_message(const char *message) {
    crash_log_write("[FCL-native] abort message: %s\n", message != NULL ? message : "(null)");
    BYTEHOOK_CALL_PREV(custom_set_abort_message, set_abort_message_func_t, message);
    BYTEHOOK_POP_STACK();
}

static void hook_symbol(bytehook_hook_all_t hook_all, const char *symbol, void *hook) {
    if (hook_all(NULL, symbol, hook, NULL, NULL) == NULL) {
        FCL_LOG("Failed to initialize crash log hook: %s", symbol);
    }
}

void create_crash_log_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    if (bytehook_hook_all_p == NULL) {
        return;
    }
    // abort 覆盖 ART / linker 的 fatal 路径，__assert2 覆盖 bionic 的 C assert，
    // android_set_abort_message 是 bionic 在 abort 前登记消息的出口（ART 的 CHECK 走 __android_log_assert，变参无法转发）
    hook_symbol(bytehook_hook_all_p, "abort", (void *) &custom_abort);
    hook_symbol(bytehook_hook_all_p, "__assert2", (void *) &custom_assert2);
    hook_symbol(bytehook_hook_all_p, "android_set_abort_message", (void *) &custom_set_abort_message);
}
