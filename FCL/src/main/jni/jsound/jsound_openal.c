/*
 * libjsound 的 Android 平台后端：按 DirectAudio.h 契约实现 DAUDIO_* 全部接口。
 * 播放走 OpenAL，录制走 OpenSL ES，两者互不依赖。
 *
 * 播放参考 DirectAudio.h（https://github.com/openjdk/jdk17u/blob/master/src/java.desktop/share/native/libjsound/DirectAudio.h）。
 * libopenal 由 FCLauncher 在 JVM 启动前预加载，这里按 soname 复用同一实例；
 * 桥接自建独立的 device/context，只通过 alcSetThreadContext 设为调用线程私有
 * current，退出前还原原值，不触碰进程全局 current。缺少线程局部 context 扩展
 * 的 OpenAL 直接判为播放不可用，避免回退到全局 current 导致游戏侧 context 被抢占。
 *
 * 录制直接使用 OpenSL ES AudioRecorder，不经过 OpenAL，也不依赖播放设备初始化。
 * 只支持 16-bit signed little-endian、1~2 声道；符号/大小端/增益转换由
 * DirectAudioDevice.c 通用层完成。读写按 ALSA 后端的非阻塞语义返回当前可读写
 * 的字节数，等待与重试由 Java 层负责，不在持有 Java 层锁时阻塞。
 */
#include <dlfcn.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include <SLES/OpenSLES.h>
#include <SLES/OpenSLES_Android.h>

#include "SoundDefs.h"
#include "DirectAudio.h"

#define JSOUND_TAG "FCL-jsound"
#define JSOUND_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, JSOUND_TAG, __VA_ARGS__)
#define JSOUND_LOGW(...) __android_log_print(ANDROID_LOG_WARN, JSOUND_TAG, __VA_ARGS__)
#define JSOUND_LOGI(...) __android_log_print(ANDROID_LOG_INFO, JSOUND_TAG, __VA_ARGS__)

/* 播放环形缓冲：6 块 × 50ms，与原 Java 版 MioJSound 的 StreamVoice 参数一致 */
#define PLAYBACK_BUFFERS 6
#define CHUNK_MS 50

/* 录制：OpenSL ES 队列 2 块，每块 20ms；读取走独立的环形缓冲 */
#define CAPTURE_QUEUE_BUFFERS 2
#define CAPTURE_BLOCK_MS 20

/* ---- OpenAL 常量（仅列出用到的） ---- */
#define JSOUND_AL_NONE 0
#define JSOUND_AL_NO_ERROR 0
#define JSOUND_AL_SOURCE_STATE 0x1010
#define JSOUND_AL_BUFFERS_PROCESSED 0x1016
#define JSOUND_AL_PLAYING 0x1012
#define JSOUND_AL_BUFFER 0x1009
#define JSOUND_AL_BYTE_OFFSET 0x1026
#define JSOUND_AL_FORMAT_MONO8 0x1100
#define JSOUND_AL_FORMAT_MONO16 0x1101
#define JSOUND_AL_FORMAT_STEREO8 0x1102
#define JSOUND_AL_FORMAT_STEREO16 0x1103
#define JSOUND_ALC_TRUE 1

typedef struct ALCdevice ALCdevice;
typedef struct ALCcontext ALCcontext;
typedef int ALenum;
typedef int ALint;
typedef unsigned int ALuint;
typedef int ALsizei;
typedef float ALfloat;
typedef int ALCint;
typedef char ALCchar;
typedef char ALCboolean;

typedef ALCdevice* (*alcOpenDeviceFn)(const ALCchar*);
typedef ALCboolean (*alcCloseDeviceFn)(ALCdevice*);
typedef ALCcontext* (*alcCreateContextFn)(ALCdevice*, const ALCint*);
typedef void (*alcDestroyContextFn)(ALCcontext*);
typedef ALCcontext* (*alcGetThreadContextFn)(void);
typedef ALCboolean (*alcSetThreadContextFn)(ALCcontext*);
typedef ALenum (*alGetErrorFn)(void);
typedef void (*alGenSourcesFn)(ALsizei, ALuint*);
typedef void (*alDeleteSourcesFn)(ALsizei, const ALuint*);
typedef void (*alGenBuffersFn)(ALsizei, ALuint*);
typedef void (*alDeleteBuffersFn)(ALsizei, const ALuint*);
typedef void (*alBufferDataFn)(ALuint, ALenum, const void*, ALsizei, ALsizei);
typedef void (*alSourceQueueBuffersFn)(ALuint, ALsizei, const ALuint*);
typedef void (*alSourceUnqueueBuffersFn)(ALuint, ALsizei, ALuint*);
typedef void (*alSourcePlayFn)(ALuint);
typedef void (*alSourceStopFn)(ALuint);
typedef void (*alSourceiFn)(ALuint, ALenum, ALint);
typedef void (*alGetSourceiFn)(ALuint, ALenum, ALint*);

static pthread_mutex_t g_engineLock = PTHREAD_MUTEX_INITIALIZER;
static int g_engineReady = 0;
static ALCdevice* g_device = NULL;
static ALCcontext* g_context = NULL;

static alcOpenDeviceFn p_alcOpenDevice;
static alcCloseDeviceFn p_alcCloseDevice;
static alcCreateContextFn p_alcCreateContext;
static alcDestroyContextFn p_alcDestroyContext;
static alcGetThreadContextFn p_alcGetThreadContext;
static alcSetThreadContextFn p_alcSetThreadContext;
static alGetErrorFn p_alGetError;
static alGenSourcesFn p_alGenSources;
static alDeleteSourcesFn p_alDeleteSources;
static alGenBuffersFn p_alGenBuffers;
static alDeleteBuffersFn p_alDeleteBuffers;
static alBufferDataFn p_alBufferData;
static alSourceQueueBuffersFn p_alSourceQueueBuffers;
static alSourceUnqueueBuffersFn p_alSourceUnqueueBuffers;
static alSourcePlayFn p_alSourcePlay;
static alSourceStopFn p_alSourceStop;
static alSourceiFn p_alSourcei;
static alGetSourceiFn p_alGetSourcei;

static void* jsound_dlsym(void* lib, const char* name, int* ok) {
    void* sym = dlsym(lib, name);
    if (sym == NULL) {
        JSOUND_LOGE("dlsym %s 失败: %s", name, dlerror());
        *ok = 0;
    }
    return sym;
}

/* current context 守卫：ctxEnter/ctxLeave 之间，桥接 context 只对调用线程可见 */
typedef struct {
    ALCcontext* prevThread; /* 进入前调用线程的 TLS current（退出时还原） */
} JsoundCtxGuard;

static int jsound_ctxActivate(JsoundCtxGuard* g);
static void jsound_ctxLeave(JsoundCtxGuard* g);

/* g_engineLock 持有下初始化 OpenAL 库与默认设备 */
static int jsound_initEngineLocked(void) {
    if (g_engineReady) {
        return 1;
    }
    void* lib = dlopen("libopenal.so", RTLD_NOW | RTLD_GLOBAL);
    if (lib == NULL) {
        lib = dlopen("libopenal.so", RTLD_LAZY);
    }
    if (lib == NULL) {
        JSOUND_LOGE("dlopen libopenal.so 失败: %s", dlerror());
        return 0;
    }
    int ok = 1;
    p_alcOpenDevice = (alcOpenDeviceFn) jsound_dlsym(lib, "alcOpenDevice", &ok);
    p_alcCloseDevice = (alcCloseDeviceFn) jsound_dlsym(lib, "alcCloseDevice", &ok);
    p_alcCreateContext = (alcCreateContextFn) jsound_dlsym(lib, "alcCreateContext", &ok);
    p_alcDestroyContext = (alcDestroyContextFn) jsound_dlsym(lib, "alcDestroyContext", &ok);
    p_alcSetThreadContext = (alcSetThreadContextFn) dlsym(lib, "alcSetThreadContext");
    p_alcGetThreadContext = (alcGetThreadContextFn) dlsym(lib, "alcGetThreadContext");
    p_alGetError = (alGetErrorFn) jsound_dlsym(lib, "alGetError", &ok);
    p_alGenSources = (alGenSourcesFn) jsound_dlsym(lib, "alGenSources", &ok);
    p_alDeleteSources = (alDeleteSourcesFn) jsound_dlsym(lib, "alDeleteSources", &ok);
    p_alGenBuffers = (alGenBuffersFn) jsound_dlsym(lib, "alGenBuffers", &ok);
    p_alDeleteBuffers = (alDeleteBuffersFn) jsound_dlsym(lib, "alDeleteBuffers", &ok);
    p_alBufferData = (alBufferDataFn) jsound_dlsym(lib, "alBufferData", &ok);
    p_alSourceQueueBuffers = (alSourceQueueBuffersFn) jsound_dlsym(lib, "alSourceQueueBuffers", &ok);
    p_alSourceUnqueueBuffers = (alSourceUnqueueBuffersFn) jsound_dlsym(lib, "alSourceUnqueueBuffers", &ok);
    p_alSourcePlay = (alSourcePlayFn) jsound_dlsym(lib, "alSourcePlay", &ok);
    p_alSourceStop = (alSourceStopFn) jsound_dlsym(lib, "alSourceStop", &ok);
    p_alSourcei = (alSourceiFn) jsound_dlsym(lib, "alSourcei", &ok);
    p_alGetSourcei = (alGetSourceiFn) jsound_dlsym(lib, "alGetSourcei", &ok);
    if (!ok) {
        return 0;
    }
    if (p_alcSetThreadContext == NULL || p_alcGetThreadContext == NULL) {
        JSOUND_LOGE("OpenAL 缺少线程局部 context 扩展，拒绝使用全局 current，Java Sound 播放不可用");
        dlclose(lib);
        return 0;
    }

    g_device = p_alcOpenDevice(NULL);
    if (g_device == NULL) {
        JSOUND_LOGE("alcOpenDevice 失败");
        return 0;
    }
    g_context = p_alcCreateContext(g_device, NULL);
    if (g_context == NULL) {
        JSOUND_LOGE("创建 ALC context 失败");
        p_alcCloseDevice(g_device);
        g_device = NULL;
        return 0;
    }
    /* 自检也走受控激活，不在全局 current 留痕 */
    JsoundCtxGuard guard;
    if (!jsound_ctxActivate(&guard)) {
        JSOUND_LOGE("激活 ALC context 失败");
        jsound_ctxLeave(&guard);
        p_alcDestroyContext(g_context);
        g_context = NULL;
        p_alcCloseDevice(g_device);
        g_device = NULL;
        return 0;
    }
    jsound_ctxLeave(&guard);
    g_engineReady = 1;
    JSOUND_LOGI("OpenAL 设备就绪（线程局部 context）");
    return 1;
}

/* 引擎就绪的前提下激活桥接 context；须与 jsound_ctxLeave 在同线程成对调用 */
static int jsound_ctxActivate(JsoundCtxGuard* g) {
    g->prevThread = p_alcGetThreadContext();
    return p_alcSetThreadContext(g_context) == JSOUND_ALC_TRUE;
}

/* 进入后端接口时调用：确保引擎就绪并激活桥接 context */
static int jsound_ctxEnter(JsoundCtxGuard* g) {
    memset(g, 0, sizeof(*g));
    pthread_mutex_lock(&g_engineLock);
    int ok = jsound_initEngineLocked();
    pthread_mutex_unlock(&g_engineLock);
    if (!ok) {
        return 0;
    }
    return jsound_ctxActivate(g);
}

static void jsound_ctxLeave(JsoundCtxGuard* g) {
    p_alcSetThreadContext(g->prevThread);
}

typedef struct {
    SLObjectItf engineObj;
    SLEngineItf engine;
    SLObjectItf recorderObj;
    SLRecordItf record;
    SLAndroidSimpleBufferQueueItf bq;
    int bufBytes;
    char* bufs[CAPTURE_QUEUE_BUFFERS];
    int nextEnqueue;    /* 下一个完成的队列 buffer 下标（FIFO） */
    char* ring;         /* 已完成并由回调拷贝出的 PCM 数据 */
    int ringCapacity;
    int ringRead;
    int ringWrite;
    int ringSize;
    pthread_mutex_t lock;
} CaptureInfo;

typedef struct {
    int isSource;
    int frameSize;
    int sampleRate;
    int started;        /* 播放：DAUDIO_Start 到 DAUDIO_Stop；录制：录制状态 */
    /* 播放 */
    ALenum alFormat;
    ALuint source;
    ALuint buffers[PLAYBACK_BUFFERS];
    int bufferLens[PLAYBACK_BUFFERS];
    int ringHead;       /* 最旧已入队 buffer 的下标 */
    int queuedCount;    /* 已入队未播完的 buffer 数 */
    int chunkBytes;     /* 单块 50ms 的字节数（整帧对齐） */
    int capacityBytes;  /* PLAYBACK_BUFFERS * chunkBytes */
    /* 录制 */
    CaptureInfo capture;
} LineInfo;

/* 检查并清空当前线程的 OpenAL 错误；有错误时记日志 */
static int jsound_alCheck(const char* where) {
    ALenum err = p_alGetError();
    if (err != JSOUND_AL_NO_ERROR) {
        JSOUND_LOGE("OpenAL 错误 0x%x（%s）", (unsigned) err, where);
        return 0;
    }
    return 1;
}

/* 回收播完的 buffer */
static void jsound_reclaim(LineInfo* info) {
    ALint processed = 0;
    p_alGetSourcei(info->source, JSOUND_AL_BUFFERS_PROCESSED, &processed);
    if (!jsound_alCheck("alGetSourcei(AL_BUFFERS_PROCESSED)")) {
        return;
    }
    while (processed-- > 0 && info->queuedCount > 0) {
        ALuint buf = JSOUND_AL_NONE;
        p_alSourceUnqueueBuffers(info->source, 1, &buf);
        if (!jsound_alCheck("alSourceUnqueueBuffers")) {
            break;
        }
        info->bufferLens[info->ringHead] = 0;
        info->ringHead = (info->ringHead + 1) % PLAYBACK_BUFFERS;
        info->queuedCount--;
    }
}

/* 丢弃全部已入队 buffer（Stop/Flush 路径；alSourceStop 后全部视为 processed） */
static void jsound_dropQueued(LineInfo* info) {
    p_alSourceStop(info->source);
    jsound_alCheck("alSourceStop");
    jsound_reclaim(info);
}

/* 启动条件满足且 source 未在播放时起播（覆盖首播与 underrun 恢复） */
static int jsound_ensurePlaying(LineInfo* info) {
    if (!info->started || info->queuedCount <= 0) {
        return 1;
    }
    ALint state = 0;
    p_alGetSourcei(info->source, JSOUND_AL_SOURCE_STATE, &state);
    if (!jsound_alCheck("alGetSourcei(AL_SOURCE_STATE)")) {
        return 0;
    }
    if (state != JSOUND_AL_PLAYING) {
        p_alSourcePlay(info->source);
        if (!jsound_alCheck("alSourcePlay")) {
            return 0;
        }
    }
    return 1;
}

static ALenum jsound_alFormat(int sampleSizeInBits, int channels) {
    if (sampleSizeInBits == 8) {
        return channels == 2 ? JSOUND_AL_FORMAT_STEREO8 : JSOUND_AL_FORMAT_MONO8;
    }
    if (sampleSizeInBits == 16) {
        return channels == 2 ? JSOUND_AL_FORMAT_STEREO16 : JSOUND_AL_FORMAT_MONO16;
    }
    return JSOUND_AL_NONE;
}

/* OpenSL ES 录制回调：把完成的 buffer 拷进环形缓冲后立刻重新入队 */
static void jsound_captureCallback(SLAndroidSimpleBufferQueueItf bq, void* context) {
    LineInfo* info = (LineInfo*) context;
    CaptureInfo* cap = &info->capture;

    pthread_mutex_lock(&cap->lock);
    if (!info->started) {
        pthread_mutex_unlock(&cap->lock);
        return;
    }
    int idx = cap->nextEnqueue;
    cap->nextEnqueue = (idx + 1) % CAPTURE_QUEUE_BUFFERS;
    int freeBytes = cap->ringCapacity - cap->ringSize;
    int n = cap->bufBytes < freeBytes ? cap->bufBytes : freeBytes;
    if (n > 0) {
        int first = cap->ringCapacity - cap->ringWrite;
        if (first > n) {
            first = n;
        }
        memcpy(cap->ring + cap->ringWrite, cap->bufs[idx], (size_t) first);
        if (n > first) {
            memcpy(cap->ring, cap->bufs[idx] + first, (size_t) (n - first));
        }
        cap->ringWrite = (cap->ringWrite + n) % cap->ringCapacity;
        cap->ringSize += n;
    }
    SLresult result = (*bq)->Enqueue(bq, cap->bufs[idx], (SLuint32) cap->bufBytes);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL 录制 Enqueue 失败: %d", (int) result);
    }
    pthread_mutex_unlock(&cap->lock);
}

static void jsound_captureRelease(CaptureInfo* cap) {
    if (cap->recorderObj != NULL) {
        (*cap->recorderObj)->Destroy(cap->recorderObj);
        cap->recorderObj = NULL;
    }
    if (cap->engineObj != NULL) {
        (*cap->engineObj)->Destroy(cap->engineObj);
        cap->engineObj = NULL;
    }
    for (int i = 0; i < CAPTURE_QUEUE_BUFFERS; i++) {
        free(cap->bufs[i]);
        cap->bufs[i] = NULL;
    }
    free(cap->ring);
    cap->ring = NULL;
    pthread_mutex_destroy(&cap->lock);
}

static int jsound_captureOpen(LineInfo* info, int channels, int bufferSizeInBytes) {
    CaptureInfo* cap = &info->capture;
    int frameSize = info->frameSize;
    int sampleRate = info->sampleRate;

    if (pthread_mutex_init(&cap->lock, NULL) != 0) {
        JSOUND_LOGE("初始化录制锁失败");
        return 0;
    }

    int minBytes = frameSize * (sampleRate / 10);
    int maxBytes = frameSize * sampleRate;
    int ringBytes = bufferSizeInBytes;
    if (ringBytes < minBytes) {
        ringBytes = minBytes;
    }
    if (ringBytes > maxBytes) {
        ringBytes = maxBytes;
    }
    ringBytes = (ringBytes / frameSize) * frameSize;
    if (ringBytes <= 0) {
        ringBytes = minBytes;
    }
    int blockFrames = sampleRate * CAPTURE_BLOCK_MS / 1000;
    if (blockFrames < 1) {
        blockFrames = 1;
    }
    cap->bufBytes = blockFrames * frameSize;
    cap->ringCapacity = ringBytes;
    cap->ring = (char*) calloc(1, (size_t) ringBytes);
    if (cap->ring == NULL) {
        JSOUND_LOGE("分配录制环形缓冲失败（%d 字节）", ringBytes);
        jsound_captureRelease(cap);
        return 0;
    }
    for (int i = 0; i < CAPTURE_QUEUE_BUFFERS; i++) {
        cap->bufs[i] = (char*) calloc(1, (size_t) cap->bufBytes);
        if (cap->bufs[i] == NULL) {
            JSOUND_LOGE("分配录制缓冲失败（%d 字节）", cap->bufBytes);
            jsound_captureRelease(cap);
            return 0;
        }
    }

    SLresult result = slCreateEngine(&cap->engineObj, 0, NULL, 0, NULL, NULL);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("slCreateEngine 失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->engineObj)->Realize(cap->engineObj, SL_BOOLEAN_FALSE);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL engine Realize 失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->engineObj)->GetInterface(cap->engineObj, SL_IID_ENGINE, &cap->engine);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("获取 OpenSL engine 接口失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }

    SLDataLocator_IODevice locator = {
        SL_DATALOCATOR_IODEVICE,
        SL_IODEVICE_AUDIOINPUT,
        SL_DEFAULTDEVICEID_AUDIOINPUT,
        NULL
    };
    SLDataFormat_PCM pcm = {
        SL_DATAFORMAT_PCM,
        (SLuint32) channels,
        (SLuint32) (sampleRate * 1000),
        SL_PCMSAMPLEFORMAT_FIXED_16,
        SL_PCMSAMPLEFORMAT_FIXED_16,
        channels == 2 ? (SL_SPEAKER_FRONT_LEFT | SL_SPEAKER_FRONT_RIGHT) : SL_SPEAKER_FRONT_CENTER,
        SL_BYTEORDER_LITTLEENDIAN
    };
    SLDataLocator_AndroidSimpleBufferQueue bqLoc = {
        SL_DATALOCATOR_ANDROIDSIMPLEBUFFERQUEUE,
        CAPTURE_QUEUE_BUFFERS
    };
    SLDataSource source = { &locator, NULL };
    SLDataSink sink = { &bqLoc, &pcm };
    const SLInterfaceID ids[1] = { SL_IID_ANDROIDSIMPLEBUFFERQUEUE };
    const SLboolean reqs[1] = { SL_BOOLEAN_TRUE };

    result = (*cap->engine)->CreateAudioRecorder(cap->engine, &cap->recorderObj,
                                                 &source, &sink, 1, ids, reqs);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL CreateAudioRecorder 失败（%d Hz, %d ch）: %d",
                    sampleRate, channels, (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->recorderObj)->Realize(cap->recorderObj, SL_BOOLEAN_FALSE);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL recorder Realize 失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->recorderObj)->GetInterface(cap->recorderObj,
                                               SL_IID_ANDROIDSIMPLEBUFFERQUEUE, &cap->bq);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("获取 OpenSL 录制缓冲队列失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->recorderObj)->GetInterface(cap->recorderObj, SL_IID_RECORD, &cap->record);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("获取 OpenSL 录制接口失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    result = (*cap->bq)->RegisterCallback(cap->bq, jsound_captureCallback, info);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("注册 OpenSL 录制回调失败: %d", (int) result);
        jsound_captureRelease(cap);
        return 0;
    }
    return 1;
}

static int jsound_captureStart(LineInfo* info) {
    CaptureInfo* cap = &info->capture;
    pthread_mutex_lock(&cap->lock);
    if (info->started) {
        pthread_mutex_unlock(&cap->lock);
        return TRUE;
    }
    cap->nextEnqueue = 0;
    pthread_mutex_unlock(&cap->lock);

    SLresult result = (*cap->bq)->Clear(cap->bq);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL 录制 Clear 失败: %d", (int) result);
    }
    for (int i = 0; i < CAPTURE_QUEUE_BUFFERS; i++) {
        result = (*cap->bq)->Enqueue(cap->bq, cap->bufs[i], (SLuint32) cap->bufBytes);
        if (result != SL_RESULT_SUCCESS) {
            JSOUND_LOGE("OpenSL 录制入队失败: %d", (int) result);
            (*cap->bq)->Clear(cap->bq);
            return FALSE;
        }
    }

    pthread_mutex_lock(&cap->lock);
    info->started = 1;
    pthread_mutex_unlock(&cap->lock);

    result = (*cap->record)->SetRecordState(cap->record, SL_RECORDSTATE_RECORDING);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL 录制启动失败: %d", (int) result);
        pthread_mutex_lock(&cap->lock);
        info->started = 0;
        pthread_mutex_unlock(&cap->lock);
        (*cap->bq)->Clear(cap->bq);
        return FALSE;
    }
    return TRUE;
}

static int jsound_captureStop(LineInfo* info) {
    CaptureInfo* cap = &info->capture;
    pthread_mutex_lock(&cap->lock);
    info->started = 0;
    pthread_mutex_unlock(&cap->lock);

    SLresult result = (*cap->record)->SetRecordState(cap->record, SL_RECORDSTATE_STOPPED);
    SLresult clearResult = (*cap->bq)->Clear(cap->bq);
    if (result != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL 录制停止失败: %d", (int) result);
    }
    if (clearResult != SL_RESULT_SUCCESS) {
        JSOUND_LOGE("OpenSL 录制队列清空失败: %d", (int) clearResult);
    }
    return result == SL_RESULT_SUCCESS ? TRUE : FALSE;
}

static int jsound_captureAvailable(LineInfo* info) {
    CaptureInfo* cap = &info->capture;
    pthread_mutex_lock(&cap->lock);
    int available = cap->ringSize;
    pthread_mutex_unlock(&cap->lock);
    return available;
}

static void jsound_captureClose(LineInfo* info) {
    CaptureInfo* cap = &info->capture;
    pthread_mutex_lock(&cap->lock);
    info->started = 0;
    pthread_mutex_unlock(&cap->lock);
    if (cap->record != NULL) {
        (*cap->record)->SetRecordState(cap->record, SL_RECORDSTATE_STOPPED);
    }
    if (cap->bq != NULL) {
        (*cap->bq)->Clear(cap->bq);
    }
    jsound_captureRelease(cap);
}

INT32 DAUDIO_GetDirectAudioDeviceCount() {
    return 1;
}

INT32 DAUDIO_GetDirectAudioDeviceDescription(INT32 mixerIndex, DirectAudioDeviceDescription* description) {
    (void) mixerIndex;
    description->deviceID = 0;
    description->maxSimulLines = 0;
    strncpy(description->name, "OpenAL Device", DAUDIO_STRING_LENGTH);
    strncpy(description->vendor, "Fold Craft Launcher", DAUDIO_STRING_LENGTH);
    strncpy(description->description, "OpenAL Soft output via libjsound", DAUDIO_STRING_LENGTH);
    strncpy(description->version, "1.0", DAUDIO_STRING_LENGTH);
    return TRUE;
}

void DAUDIO_GetFormats(INT32 mixerIndex, INT32 deviceID, int isSource, void* creator) {
    /* 播放：OpenAL 原生格式 16-bit signed / 8-bit unsigned；
     * 录制：仅支持 16-bit signed little-endian。单双声道，采样率由后端重采样 */
    static const int rates[] = {8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000, 176400, 192000};
    static const int rateCount = (int) (sizeof(rates) / sizeof(rates[0]));
    (void) mixerIndex;
    (void) deviceID;
    for (int rateIndex = 0; rateIndex < rateCount; rateIndex++) {
        for (int channels = 1; channels <= 2; channels++) {
            DAUDIO_AddAudioFormat(creator, 16, 0, channels, (float) rates[rateIndex],
                                  DAUDIO_PCM, TRUE /* signed */, FALSE /* little endian */);
            if (isSource) {
                DAUDIO_AddAudioFormat(creator, 8, 0, channels, (float) rates[rateIndex],
                                      DAUDIO_PCM, FALSE /* unsigned */, FALSE);
            }
        }
    }
}

void* DAUDIO_Open(INT32 mixerIndex, INT32 deviceID, int isSource,
                  int encoding, float sampleRate, int sampleSizeInBits,
                  int frameSize, int channels,
                  int isSigned, int isBigEndian, int bufferSizeInBytes) {
    (void) mixerIndex;
    (void) deviceID;
    if (encoding != DAUDIO_PCM || sampleRate <= 0.0f || frameSize <= 0 || (channels != 1 && channels != 2)) {
        return NULL;
    }
    if (!isSource) {
        if (sampleSizeInBits != 16 || !isSigned || isBigEndian || frameSize != channels * 2) {
            JSOUND_LOGW("录制仅支持 16-bit signed little-endian 单/双声道，拒绝 %d-bit signed=%d bigEndian=%d frameSize=%d",
                        sampleSizeInBits, isSigned, isBigEndian, frameSize);
            return NULL;
        }
        LineInfo* info = (LineInfo*) calloc(1, sizeof(LineInfo));
        if (info == NULL) {
            return NULL;
        }
        info->isSource = 0;
        info->frameSize = frameSize;
        info->sampleRate = (int) (sampleRate + 0.5f);
        if (!jsound_captureOpen(info, channels, bufferSizeInBytes)) {
            free(info);
            return NULL;
        }
        return info;
    }

    JsoundCtxGuard guard;
    if (!jsound_ctxEnter(&guard)) {
        return NULL;
    }
    LineInfo* info = (LineInfo*) calloc(1, sizeof(LineInfo));
    if (info == NULL) {
        jsound_ctxLeave(&guard);
        return NULL;
    }
    info->isSource = 1;
    info->frameSize = frameSize;
    info->sampleRate = (int) (sampleRate + 0.5f);
    info->alFormat = jsound_alFormat(sampleSizeInBits, channels);
    if (info->alFormat == JSOUND_AL_NONE) {
        free(info);
        jsound_ctxLeave(&guard);
        return NULL;
    }
    p_alGenSources(1, &info->source);
    p_alGenBuffers(PLAYBACK_BUFFERS, info->buffers);
    if (!jsound_alCheck("alGenSources/alGenBuffers") || info->source == 0 || info->buffers[0] == 0) {
        JSOUND_LOGE("创建 OpenAL source/buffer 失败");
        if (info->source != 0) {
            p_alDeleteSources(1, &info->source);
        }
        if (info->buffers[0] != 0) {
            p_alDeleteBuffers(PLAYBACK_BUFFERS, info->buffers);
        }
        free(info);
        jsound_ctxLeave(&guard);
        return NULL;
    }
    info->chunkBytes = frameSize * (int) (info->sampleRate * CHUNK_MS / 1000.0f);
    if (info->chunkBytes < frameSize) {
        info->chunkBytes = frameSize;
    }
    info->capacityBytes = info->chunkBytes * PLAYBACK_BUFFERS;
    jsound_ctxLeave(&guard);
    return info;
}

int DAUDIO_Start(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (!isSource) {
        return jsound_captureStart(info);
    }
    JsoundCtxGuard guard;
    if (!jsound_ctxEnter(&guard)) {
        return FALSE;
    }
    info->started = 1;
    jsound_ensurePlaying(info);
    jsound_ctxLeave(&guard);
    return TRUE;
}

int DAUDIO_Stop(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (!isSource) {
        return jsound_captureStop(info);
    }
    JsoundCtxGuard guard;
    if (!jsound_ctxEnter(&guard)) {
        return FALSE;
    }
    info->started = 0;
    jsound_dropQueued(info);
    jsound_ctxLeave(&guard);
    return TRUE;
}

void DAUDIO_Close(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (info == NULL) {
        return;
    }
    if (isSource) {
        JsoundCtxGuard guard;
        if (jsound_ctxEnter(&guard)) {
            p_alSourcei(info->source, JSOUND_AL_BUFFER, JSOUND_AL_NONE);
            jsound_alCheck("alSourcei(AL_BUFFER)");
            p_alDeleteBuffers(PLAYBACK_BUFFERS, info->buffers);
            jsound_alCheck("alDeleteBuffers");
            p_alDeleteSources(1, &info->source);
            jsound_alCheck("alDeleteSources");
            jsound_ctxLeave(&guard);
        }
    } else {
        jsound_captureClose(info);
    }
    free(info);
}

int DAUDIO_Write(void* id, char* data, int byteSize) {
    LineInfo* info = (LineInfo*) id;
    if (info == NULL || !info->isSource || byteSize <= 0 || info->frameSize <= 0) {
        return -1;
    }
    JsoundCtxGuard guard;
    if (!jsound_ctxEnter(&guard)) {
        return -1;
    }
    int written = 0;
    int error = 0;
    while (written < byteSize) {
        jsound_reclaim(info);
        if (info->queuedCount >= PLAYBACK_BUFFERS) {
            /* 队列满时返回已写字节；Java 层会等待后重试，避免持有 lockNative 时无限睡眠 */
            break;
        }
        int n = byteSize - written;
        if (n > info->chunkBytes) {
            n = info->chunkBytes;
        }
        int idx = (info->ringHead + info->queuedCount) % PLAYBACK_BUFFERS;
        p_alBufferData(info->buffers[idx], info->alFormat, data + written, (ALsizei) n, (ALsizei) info->sampleRate);
        if (!jsound_alCheck("alBufferData")) {
            error = 1;
            break;
        }
        p_alSourceQueueBuffers(info->source, 1, &info->buffers[idx]);
        if (!jsound_alCheck("alSourceQueueBuffers")) {
            error = 1;
            break;
        }
        info->bufferLens[idx] = n;
        info->queuedCount++;
        written += n;
        if (!jsound_ensurePlaying(info)) {
            error = 1;
            break;
        }
    }
    jsound_ctxLeave(&guard);
    return error ? -1 : written;
}

int DAUDIO_Read(void* id, char* data, int byteSize) {
    LineInfo* info = (LineInfo*) id;
    if (info == NULL || info->isSource || byteSize <= 0 || info->frameSize <= 0) {
        return -1;
    }
    CaptureInfo* cap = &info->capture;
    pthread_mutex_lock(&cap->lock);
    int n = byteSize < cap->ringSize ? byteSize : cap->ringSize;
    n = (n / info->frameSize) * info->frameSize;
    if (n > 0) {
        int first = cap->ringCapacity - cap->ringRead;
        if (first > n) {
            first = n;
        }
        memcpy(data, cap->ring + cap->ringRead, (size_t) first);
        if (n > first) {
            memcpy(data + first, cap->ring, (size_t) (n - first));
        }
        cap->ringRead = (cap->ringRead + n) % cap->ringCapacity;
        cap->ringSize -= n;
    }
    pthread_mutex_unlock(&cap->lock);
    return n;
}

int DAUDIO_GetBufferSize(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (isSource) {
        return info->capacityBytes;
    }
    /* 环形缓冲可以更长，但向 Java 层报告 100ms 的周期，降低 TargetDataLine.read 的轮询延迟 */
    int periodBytes = info->frameSize * (info->sampleRate / 10);
    return info->capture.ringCapacity < periodBytes ? info->capture.ringCapacity : periodBytes;
}

int DAUDIO_StillDraining(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (isSource) {
        JsoundCtxGuard guard;
        if (!jsound_ctxEnter(&guard)) {
            return FALSE;
        }
        jsound_reclaim(info);
        int draining = (info->started && info->queuedCount > 0) ? TRUE : FALSE;
        jsound_ctxLeave(&guard);
        return draining;
    }
    return info->started ? TRUE : FALSE;
}

int DAUDIO_Flush(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (isSource) {
        JsoundCtxGuard guard;
        if (!jsound_ctxEnter(&guard)) {
            return FALSE;
        }
        jsound_dropQueued(info);
        jsound_ctxLeave(&guard);
    } else {
        /* 丢弃已采集未读的样本 */
        CaptureInfo* cap = &info->capture;
        pthread_mutex_lock(&cap->lock);
        cap->ringRead = 0;
        cap->ringWrite = 0;
        cap->ringSize = 0;
        pthread_mutex_unlock(&cap->lock);
    }
    return TRUE;
}

int DAUDIO_GetAvailable(void* id, int isSource) {
    LineInfo* info = (LineInfo*) id;
    if (isSource) {
        JsoundCtxGuard guard;
        if (!jsound_ctxEnter(&guard)) {
            return 0;
        }
        jsound_reclaim(info);
        int queuedBytes = 0;
        for (int i = 0; i < info->queuedCount; i++) {
            int idx = (info->ringHead + i) % PLAYBACK_BUFFERS;
            queuedBytes += info->bufferLens[idx];
        }
        int available = info->capacityBytes - queuedBytes;
        jsound_ctxLeave(&guard);
        return available;
    }
    return jsound_captureAvailable(info);
}

INT64 DAUDIO_GetBytePosition(void* id, int isSource, INT64 javaBytePos) {
    LineInfo* info = (LineInfo*) id;
    if (!isSource) {
        /* 录制：位置 = Java 已读位置 + 已采集未读字节 */
        return javaBytePos + DAUDIO_GetAvailable(id, isSource);
    }
    if (info->queuedCount <= 0) {
        /* 已排空（含 flush/underrun），设备内无未播数据 */
        return javaBytePos;
    }
    JsoundCtxGuard guard;
    if (!jsound_ctxEnter(&guard)) {
        return javaBytePos;
    }
    INT64 queuedBytes = 0;
    for (int i = 0; i < info->queuedCount; i++) {
        int idx = (info->ringHead + i) % PLAYBACK_BUFFERS;
        queuedBytes += info->bufferLens[idx];
    }
    /* 加上正在播放那块内的精确偏移 */
    INT64 position = javaBytePos - queuedBytes;
    ALint state = 0;
    p_alGetSourcei(info->source, JSOUND_AL_SOURCE_STATE, &state);
    if (state == JSOUND_AL_PLAYING) {
        ALint offset = 0;
        p_alGetSourcei(info->source, JSOUND_AL_BYTE_OFFSET, &offset);
        if (offset > 0 && offset < queuedBytes) {
            position = javaBytePos - queuedBytes + offset;
        }
    }
    jsound_ctxLeave(&guard);
    return position;
}

void DAUDIO_SetBytePosition(void* id, int isSource, INT64 javaBytePos) {
    /* 可忽略：GetBytePosition 以调用方传入的 javaBytePos 为基准（同 ALSA 后端） */
    (void) id;
    (void) isSource;
    (void) javaBytePos;
}

int DAUDIO_RequiresServicing(void* id, int isSource) {
    (void) id;
    (void) isSource;
    return FALSE;
}

void DAUDIO_Service(void* id, int isSource) {
    (void) id;
    (void) isSource;
}
