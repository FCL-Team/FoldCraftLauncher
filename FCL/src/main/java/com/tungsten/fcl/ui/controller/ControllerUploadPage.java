package com.tungsten.fcl.ui.controller;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.view.View;

import androidx.core.content.FileProvider;

import com.tungsten.fcl.R;
import com.tungsten.fcl.control.download.ControllerIndex;
import com.tungsten.fcl.control.download.ControllerVersion;
import com.tungsten.fcl.setting.Controller;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.function.ExceptionalConsumer;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.Zipper;
import com.tungsten.fcllibrary.component.ui.FCLPage;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLTextView;
import com.tungsten.fcllibrary.ui.ProgressDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.logging.Level;

public class ControllerUploadPage extends FCLPage implements View.OnClickListener {

    private final Controller controller;

    private FCLTextView name;
    private FCLTextView tag;
    private FCLTextView description;

    private FCLButton qq;
    private FCLButton share;

    public ControllerUploadPage(Context context, int id, Controller controller) {
        super(context, id, R.layout.page_controller_upload);
        this.controller = controller;
        create();
    }

    public void create() {
        name = findViewById(R.id.name);
        tag = findViewById(R.id.tag);
        description = findViewById(R.id.intro);

        name.setText(controller.getName());
        tag.setText(controller.getVersion());
        description.setText(controller.getDescription());

        qq = findViewById(R.id.qq);
        share = findViewById(R.id.share);
        qq.setOnClickListener(this);
        share.setOnClickListener(this);
    }


    @Override
    public void onClick(View view) {
        if (view == qq) {
            joinQQGroup(QQ_GROUP_KEY);
        }
        if (view == share) {
            ControllerUploadDialog dialog = new ControllerUploadDialog(getContext(), getActivity(), controller, this::share);
            dialog.show();
        }
    }

    private void share(String name, String author, String intro, String description, String lang, ArrayList<Integer> devices, ArrayList<String> screenshots, String iconPath) {
        ProgressDialog dialog = new ProgressDialog(getContext());
        dialog.show();
        Task.supplyAsync(() -> {
            FileUtils.deleteDirectoryQuietly(new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId()));
            ControllerIndex index = new ControllerIndex(controller.getId(), lang, name, intro, devices, new ArrayList<>());
            ControllerVersion version = new ControllerVersion(screenshots.size(), description, author, new ControllerVersion.VersionInfo(controller.getVersionCode(), controller.getVersion()), new ArrayList<>());
            File indexFile = File.createTempFile("index", ".json");
            Files.write(indexFile.toPath(), JsonUtils.GSON.toJson(index).getBytes(StandardCharsets.UTF_8));
            File versionFile = File.createTempFile("version", ".json");
            Files.write(versionFile.toPath(), JsonUtils.GSON.toJson(version).getBytes(StandardCharsets.UTF_8));
            FileUtils.copyFile(indexFile, new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId() + "/index.json"));
            FileUtils.copyFile(versionFile, new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId() + "/version.json"));
            String uploadDir = FCLPath.CACHE_DIR + "/control/upload/" + controller.getId();
            for (int i = 1; i <= screenshots.size(); i++) {
                String sp = screenshots.get(i - 1);
                String num = Integer.toString(i).length() == 1 ? "0" + i : i + "";
                convertToWebp(new File(sp), new File(uploadDir, "screenshots/" + num + ".webp"), 2048);
            }
            if (iconPath != null)
                convertToWebp(new File(iconPath), new File(uploadDir, "icon.webp"), 512);
            FileUtils.copyFile(new File(FCLPath.CONTROLLER_DIR + "/" + controller.getFileName()), new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId() + "/versions/" + controller.getVersionCode() + ".json"));
            Path zip = new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId() + ".zip").toPath();
            try (Zipper zipper = new Zipper(zip)) {
                zipper.putDirectory(new File(FCLPath.CACHE_DIR + "/control/upload/" + controller.getId()).toPath(), controller.getId());
            }
            return FCLPath.CACHE_DIR + "/control/upload/" + controller.getId() + ".zip";
        }).thenAcceptAsync(Schedulers.androidUIThread(), (ExceptionalConsumer<String, Exception>) s -> {
            Intent intent = new Intent(Intent.ACTION_SEND);
            Uri uri = FileProvider.getUriForFile(getContext(), getContext().getString(com.tungsten.fcl.R.string.file_browser_provider), new File(s));
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getActivity().startActivity(Intent.createChooser(intent, getContext().getString(com.tungsten.fcl.R.string.crash_reporter_share)));
        }).whenComplete(Schedulers.androidUIThread(), exception -> {
            dialog.dismiss();
            if (exception != null) {
                Logging.LOG.log(Level.SEVERE, "Failed to export controller and its info!", exception.getMessage());
            }
        }).start();
    }

    /**
     * 把图片转换为 WebP 并限制长边尺寸，超出时按比例缩小。
     */
    @SuppressWarnings("deprecation")
    private static void convertToWebp(File src, File dst, int maxSide) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(src.getAbsolutePath(), options);
        int sample = 1;
        while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= maxSide) {
            sample *= 2;
        }
        options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap = BitmapFactory.decodeFile(src.getAbsolutePath(), options);
        if (bitmap == null)
            throw new IOException("Failed to decode image: " + src.getAbsolutePath());
        int max = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (max > maxSide) {
            float scale = (float) maxSide / max;
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            if (scaled != bitmap)
                bitmap.recycle();
            bitmap = scaled;
        }
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs())
            throw new IOException("Failed to create directory: " + parent.getAbsolutePath());
        try (FileOutputStream output = new FileOutputStream(dst)) {
            Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? Bitmap.CompressFormat.WEBP_LOSSY
                    : Bitmap.CompressFormat.WEBP;
            if (!bitmap.compress(format, 80, output))
                throw new IOException("Failed to encode WebP: " + dst.getAbsolutePath());
        } finally {
            bitmap.recycle();
        }
    }

    private final static String QQ_GROUP_KEY = FCLPath.GENERAL_SETTING.getProperty("qq-group-key", "1azSqG2kZxf3Cn5gis7wi_LYd519OUre");

    public void joinQQGroup(String key) {
        Intent intent = new Intent();
        intent.setData(Uri.parse("mqqopensdkapi://bizAgent/qm/qr?url=http%3A%2F%2Fqm.qq.com%2Fcgi-bin%2Fqm%2Fqr%3Ffrom%3Dapp%26p%3Dandroid%26jump_from%3Dwebapi%26k%3D" + key));
        try {
            getContext().startActivity(intent);
        } catch (Exception ignored) {
        }
    }
}