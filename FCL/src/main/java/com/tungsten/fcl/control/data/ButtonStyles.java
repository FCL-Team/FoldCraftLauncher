package com.tungsten.fcl.control.data;

import static com.tungsten.fcl.util.FXUtils.onInvalidating;
import static com.tungsten.fclcore.fakefx.collections.FXCollections.observableArrayList;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.fakefx.beans.Observable;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListProperty;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListWrapper;
import com.tungsten.fclcore.fakefx.collections.ObservableList;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

public class ButtonStyles {

    private ButtonStyles() {
    }

    private static final ObservableList<ControlButtonStyle> styles = observableArrayList(style -> new Observable[]{style});
    private static final ReadOnlyListWrapper<ControlButtonStyle> stylesWrapper = new ReadOnlyListWrapper<>(styles);
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    public static void checkStyles() {
        if (!initialized)
            return;
        if (styles.isEmpty()) {
            styles.add(ControlButtonStyle.DEFAULT_BUTTON_STYLE);
            saveStyles();
        }
    }

    /**
     * True if {@link #init()} hasn't been called.
     */
    private static boolean initialized = false;

    /** 批量应用样式期间抑制逐次落盘，由批量入口在结束后统一保存一次 */
    private static volatile boolean batchUpdating = false;

    public static boolean isInitialized() {
        return initialized;
    }

    private static void updateStylesStorages() {
        // don't update the underlying storage before data loading is completed
        // otherwise it might cause data loss
        if (!initialized || batchUpdating)
            return;
        // update storage
        saveStyles();
    }

    static {
        styles.addListener(onInvalidating(ButtonStyles::updateStylesStorages));
        styles.addListener(onInvalidating(ButtonStyles::checkStyles));
    }

    public static void init() {
        if (initialized)
            return;

        styles.addAll(getStylesFromDisk());
        checkStyles();

        initialized = true;
    }

    private static ArrayList<ControlButtonStyle> getStylesFromDisk() {
        ArrayList<ControlButtonStyle> list = new ArrayList<>();
        try {
            String json = FileUtils.readText(new File(FCLPath.CONTROLLER_DIR + "/styles/button_styles.json"));
            JsonElement element = JsonParser.parseString(json);
            if (element.isJsonArray()) {
                for (JsonElement item : element.getAsJsonArray()) {
                    list.add(new ControlButtonStyle.Serializer().deserialize(item, null, null));
                }
            } else {
                new File(FCLPath.CONTROLLER_DIR + "/styles/button_styles.json").delete();
            }
        } catch (IOException e) {
            Logging.LOG.log(Level.SEVERE, "Failed to get button styles", e);
        } catch (JsonSyntaxException e) {
            new File(FCLPath.CONTROLLER_DIR + "/styles/button_styles.json").delete();
        }
        return list;
    }

    public static ObservableList<ControlButtonStyle> getStyles() {
        return styles;
    }

    public static ReadOnlyListProperty<ControlButtonStyle> stylesProperty() {
        return stylesWrapper.getReadOnlyProperty();
    }

    public static void saveStyles() {
        JsonArray array = new JsonArray();
        for (ControlButtonStyle style : styles) {
            array.add(new ControlButtonStyle.Serializer().serialize(style, null, null));
        }
        String json = PRETTY_GSON.toJson(array);
        try {
            FileUtils.writeText(new File(FCLPath.CONTROLLER_DIR + "/styles/button_styles.json"), json);
        } catch (IOException e) {
            Logging.LOG.log(Level.SEVERE, "Failed to save button styles", e);
        }
    }

    public static void addStyle(ControlButtonStyle style) {
        addStyle(style, getStyles().size());
    }

    public static void addStyle(ControlButtonStyle style, int index) {
        if (!initialized || style == null)
            return;
        for (ControlButtonStyle buttonStyle : getStyles()) {
            if (buttonStyle.getName().equals(style.getName())) {
                // update the registered style in place instead of dropping the new one,
                // so re-loading a controller picks up modified style properties;
                // keep the object identity because buttons hold references to it.
                // the list extractor doesn't fire on in-place property changes, so persist explicitly
                buttonStyle.setAll(style);
                saveStyles();
                return;
            }
        }
        styles.add(index, style);
    }

    /**
     * 批量添加/更新样式：逐条应用期间不落盘，结束后统一保存一次。
     */
    public static void addStyles(List<ControlButtonStyle> newStyles) {
        if (!initialized || newStyles == null || newStyles.isEmpty())
            return;
        batchUpdating = true;
        try {
            for (ControlButtonStyle style : newStyles) {
                addStyleInternal(style);
            }
        } finally {
            batchUpdating = false;
        }
        saveStyles();
    }

    /** 添加或就地更新样式，不触发落盘 */
    private static void addStyleInternal(ControlButtonStyle style) {
        if (style == null)
            return;
        for (ControlButtonStyle buttonStyle : getStyles()) {
            if (buttonStyle.getName().equals(style.getName())) {
                buttonStyle.setAll(style);
                return;
            }
        }
        styles.add(style);
    }

    public static void removeStyles(ControlButtonStyle style) {
        if (!initialized) return;
        styles.remove(style);
    }

    public static ControlButtonStyle findStyleByName(String name) {
        checkStyles();
        return styles.stream().filter(it -> it.getName().equals(name)).findFirst().orElse(styles.get(0));
    }

    public static int findStyleIndexByName(String name) {
        checkStyles();
        return styles.indexOf(findStyleByName(name));
    }

}
