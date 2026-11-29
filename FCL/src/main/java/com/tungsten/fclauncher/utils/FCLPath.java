package com.tungsten.fclauncher.utils;

import static com.tungsten.fclauncher.utils.AssetsPath.SETTINGS;

import android.content.Context;
import android.os.Environment;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class FCLPath {

    public static String NATIVE_LIB_DIR;

    public static final String LATEST_GAME_LOG = "latest_game.log";

    public static String LOG_DIR;
    public static String CACHE_DIR;

    public static String RUNTIME_DIR;
    public static String MOD_RUNTIME_DIR;
    public static String JAVA_8_PATH;
    public static String JAVA_17_PATH;
    public static String JAVA_21_PATH;
    public static String JAVA_25_PATH;
    public static String JAVA_PATH;
    public static String JNA_PATH;
    public static String LWJGL_DIR;
    public static String CACIOCAVALLO_8_DIR;
    public static String CACIOCAVALLO_17_DIR;

    public static String CONFIG_DIR;
    public static String SHARED_PREFS_DIR;

    public final static Properties GENERAL_SETTING = new Properties();

    public static String COMMON_DIR = Environment.getExternalStorageDirectory().getAbsolutePath(), PRIVATE_DIR, INNER_DIR;
    public static String FILES_DIR;
    public static String PLUGIN_DIR;
    /**
     * FFmpeg 插件命令目录：内含指向插件可执行文件的标准命令名符号链接
     */
    public static String FFMPEG_BIN_DIR;
    public static String BACKGROUND_DIR;
    public static String SKIN_DIR;
    public static String CONTROLLER_DIR;
    public static String SHARE_DIR;

    public static String PRIVATE_COMMON_DIR;
    public static String SHARED_COMMON_DIR = COMMON_DIR + "/FCL-Server/.minecraft";

    public static String AUTHLIB_INJECTOR_PATH;
    public static String LIB_PATCHER_PATH;
    public static String MIO_LAUNCH_WRAPPER;
    public static String LT_BACKGROUND_PATH;
    public static String DK_BACKGROUND_PATH;
    public static String LIVE_BACKGROUND_PATH;

    public static void loadPaths(Context context) {
        try(InputStream input = context.getAssets().open(SETTINGS)) {
            GENERAL_SETTING.load(input);
        }catch(IOException ignored) {}
        NATIVE_LIB_DIR = context.getApplicationInfo().nativeLibraryDir;

        LOG_DIR = COMMON_DIR + "/FCL/log";
        CACHE_DIR = context.getCacheDir() + "/fclauncher";

        RUNTIME_DIR = context.getDir("runtime", 0).getAbsolutePath();
        JAVA_PATH = RUNTIME_DIR + "/java";
        JAVA_8_PATH = RUNTIME_DIR + "/java/jre8";
        JAVA_17_PATH = RUNTIME_DIR + "/java/jre17";
        JAVA_21_PATH = RUNTIME_DIR + "/java/jre21";
        JAVA_25_PATH = RUNTIME_DIR + "/java/jre25";
        JNA_PATH = RUNTIME_DIR + "/jna";
        LWJGL_DIR = RUNTIME_DIR + "/lwjgl";
        CACIOCAVALLO_8_DIR = RUNTIME_DIR + "/caciocavallo";
        CACIOCAVALLO_17_DIR = RUNTIME_DIR + "/caciocavallo17";

        CONFIG_DIR = context.getDir("config", 0).getAbsolutePath();
        SHARED_PREFS_DIR = new File(context.getFilesDir().getParent(), "shared_prefs").getAbsolutePath();
        MOD_RUNTIME_DIR = context.getDir("runtime_mod", 0).getAbsolutePath();

        FILES_DIR = context.getFilesDir().getAbsolutePath();
        PLUGIN_DIR = FILES_DIR + "/plugins";
        FFMPEG_BIN_DIR = FILES_DIR + "/ffmpeg_bin";
        BACKGROUND_DIR = FILES_DIR + "/background";
        SKIN_DIR = FILES_DIR + "/skin";
        CONTROLLER_DIR = COMMON_DIR + "/" + GENERAL_SETTING.getProperty("controller-dir", "FCL-Server") + "/control";
        SHARE_DIR = COMMON_DIR + "/" + GENERAL_SETTING.getProperty("controller-dir", "FCL-Server") + "/share";
        File externalFilesDir = context.getExternalFilesDir(null);
        if (externalFilesDir == null) {
            externalFilesDir = new File(Environment.getExternalStorageDirectory(), "Android/data/" + context.getPackageName() + "/files");
        }
        PRIVATE_DIR = externalFilesDir.getAbsolutePath();
        INNER_DIR = context.getFilesDir().getParent();
        PRIVATE_COMMON_DIR = new File(externalFilesDir, ".minecraft").getAbsolutePath();

        AUTHLIB_INJECTOR_PATH = PLUGIN_DIR + "/authlib-injector.jar";
        LIB_PATCHER_PATH = PLUGIN_DIR + "/MioLibPatcher.jar";
        MIO_LAUNCH_WRAPPER = PLUGIN_DIR + "/MioLaunchWrapper.jar";
        LT_BACKGROUND_PATH = BACKGROUND_DIR + "/lt.png";
        DK_BACKGROUND_PATH = BACKGROUND_DIR + "/dk.png";
        LIVE_BACKGROUND_PATH = BACKGROUND_DIR + "/live.mp4";

        init(LOG_DIR);
        init(CACHE_DIR);
        init(RUNTIME_DIR);
        init(MOD_RUNTIME_DIR);
        init(JAVA_8_PATH);
        init(JAVA_25_PATH);
        init(JAVA_17_PATH);
        init(JAVA_21_PATH);
        init(LWJGL_DIR);
        init(CACIOCAVALLO_8_DIR);
        init(CACIOCAVALLO_17_DIR);
        init(CONFIG_DIR);
        init(FILES_DIR);
        init(PLUGIN_DIR);
        init(FFMPEG_BIN_DIR);
        init(BACKGROUND_DIR);
        init(SKIN_DIR);
        init(CONTROLLER_DIR);
        init(SHARE_DIR);
        init(PRIVATE_COMMON_DIR);
        init(SHARED_COMMON_DIR);
    }

    private static void init(String path) {
        if (!new File(path).exists()) {
            new File(path).mkdirs();
        }
    }

    public static File getLatestGameLog() {
        return new File(LOG_DIR, LATEST_GAME_LOG);
    }

}
