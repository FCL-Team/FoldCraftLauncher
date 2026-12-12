// 游戏进程内 bionic / ART / linker 的致命错误信息默认只写 logcat，stdout/stderr 看不到。
// 这里在 abort 相关出口上做转发，把消息同步写进 stderr（已重定向到游戏日志管道）。

#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <unistd.h>

#include "native_hooks.h"

// 统一写 fd 而不是 printf：崩溃路径上 stdio 的锁可能正被持有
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
    ssize_t ignored = write(STDERR_FILENO, buffer, size);
    (void) ignored;
}

typedef void (*abort_func_t)(void);

static void custom_abort(void) {
    // abort() 不会返回，这里不需要 BYTEHOOK_POP_STACK()；调用者地址减去调用指令长度才是调用点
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

void create_crash_log_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    if (bytehook_hook_all_p == NULL) {
        return;
    }
    // abort 覆盖 ART / linker 的 fatal 路径，__assert2 覆盖 bionic 的 C assert，
    // android_set_abort_message 是 bionic 在 abort 前登记消息的出口（ART 的 CHECK 走 __android_log_assert，变参无法转发）
    bytehook_hook_all_p(NULL, "abort", (void *) &custom_abort, NULL, NULL);
    bytehook_hook_all_p(NULL, "__assert2", (void *) &custom_assert2, NULL, NULL);
    bytehook_hook_all_p(NULL, "android_set_abort_message", (void *) &custom_set_abort_message, NULL, NULL);
}
