package com.tungsten.fcl.control;

import static android.content.Context.MODE_PRIVATE;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.gif.GifDrawable;
import com.bumptech.glide.request.target.CustomViewTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.tabs.TabLayout;
import com.google.gson.GsonBuilder;
import com.mio.touchcontroller.TouchController;
import com.mio.touchcontroller.TouchControllerInputView;
import com.mio.ui.dialog.GamepadMapDialog;
import com.mio.ui.view.CursorView;
import com.mio.ui.view.DraggableTextView;
import com.mio.util.AndroidUtilKt;
import com.mio.util.ImageUtil;
import com.tungsten.fcl.BuildConfig;
import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.JVMActivity;
import com.tungsten.fcl.activity.JVMCrashActivity;
import com.tungsten.fcl.control.data.ButtonStyles;
import com.tungsten.fcl.control.data.ControlButtonData;
import com.tungsten.fcl.control.data.ControlButtonStyle;
import com.tungsten.fcl.control.data.ControlDirectionData;
import com.tungsten.fcl.control.data.ControlDirectionStyle;
import com.tungsten.fcl.control.data.ControlViewGroup;
import com.tungsten.fcl.control.data.CustomControl;
import com.tungsten.fcl.control.data.DirectionStyles;
import com.tungsten.fcl.control.data.QuickInputTexts;
import com.tungsten.fcl.control.keyboard.LwjglCharSender;
import com.tungsten.fcl.control.keyboard.TouchCharInput;
import com.tungsten.fcl.control.view.EditHistory;
import com.tungsten.fcl.control.view.GameItemBar;
import com.tungsten.fcl.control.view.InputMagnifierView;
import com.tungsten.fcl.control.view.LogWindow;
import com.tungsten.fcl.control.view.MenuView;
import com.tungsten.fcl.control.view.TouchPad;
import com.tungsten.fcl.control.view.ViewManager;
import com.mio.dialog.ItemSelectionDialog;
import com.tungsten.fcl.game.sdl.GamepadInputMode;
import com.tungsten.fcl.game.sdl.SdlBridge;
import com.tungsten.fcl.game.sdl.SdlSettings;
import com.tungsten.fcl.setting.Controller;
import com.tungsten.fcl.setting.Controllers;
import com.tungsten.fcl.setting.GameOption;
import com.tungsten.fcl.setting.MenuSetting;
import com.tungsten.fclauncher.bridge.FCLBridge;
import com.tungsten.fclauncher.bridge.FCLBridgeCallback;
import com.tungsten.fclauncher.keycodes.AndroidKeycodeMap;
import com.tungsten.fclauncher.keycodes.FCLKeycodes;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.IntegerProperty;
import com.tungsten.fclcore.fakefx.beans.property.ObjectProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleIntegerProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleObjectProperty;
import com.tungsten.fclcore.fakefx.collections.FXCollections;
import com.tungsten.fclcore.fakefx.collections.ObservableList;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fcllibrary.component.FCLActivity;
import com.tungsten.fcllibrary.component.dialog.EditDialog;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;
import com.tungsten.fcllibrary.component.view.FCLProgressBar;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLTabLayout;
import com.tungsten.fcllibrary.component.view.FCLTextView;
import com.tungsten.fcllibrary.util.ConvertUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

import fr.spse.gamepad_remapper.Remapper;
import kotlin.Unit;

public class GameMenu implements MenuCallback, FCLBridgeCallback {

    private boolean simulated;
    private FCLActivity activity;
    @Nullable
    private FCLBridge fclBridge;
    private FCLInput fclInput;
    private MenuSetting menuSetting;
    private float cursorX;
    private float cursorY;
    private float pointerX;
    private float pointerY;

    private View layout;
    private RelativeLayout baseLayout;
    private TouchPad touchPad;
    private GameItemBar gameItemBar;
    private LogWindow logWindow;
    public DraggableTextView fpsText;
    public DraggableTextView memoryText;
    private TouchCharInput touchCharInput;
    private InputMagnifierView inputMagnifier;
    private TouchControllerInputView touchControllerInputView;
    private FCLProgressBar launchProgress;
    private CursorView cursorView;
    private ViewManager viewManager;
    private Gyroscope gyroscope;
    private GameOption gameOption;

    private LeftMenuAdapter leftMenuAdapter;
    private RightMenuAdapter rightMenuAdapter;
    private FCLTextView rightMenuTitle;
    private FCLTabLayout menuTabs;
    private FCLButton addGroupButton;
    private LinearLayout editHistoryBar;
    private FCLButton editHistoryUndoButton;
    private FCLButton editHistoryRedoButton;
    private RecyclerView rightMenuList;

    private MultiplayerDialog multiplayerDialog;

    private MenuView menuView;

    private TouchController touchController;

    private boolean gamepadControl = true;
    private Thread fpsThread;
    private Thread memoryThread;
    private int lastCursorMode = FCLBridge.CursorEnabled;

    public void setMenuView(MenuView menuView) {
        this.menuView = menuView;
    }

    public MenuView getMenuView() {
        return menuView;
    }

    public FCLActivity getActivity() {
        return activity;
    }

    public boolean isSimulated() {
        return simulated;
    }

    public MenuSetting getMenuSetting() {
        return menuSetting;
    }

    @Override
    public int getCursorMode() {
        return cursorModeProperty.get();
    }

    public float getCursorX() {
        return cursorX;
    }

    public float getCursorY() {
        return cursorY;
    }

    public float getPointerX() {
        return pointerX;
    }

    public float getPointerY() {
        return pointerY;
    }

    public void setCursorX(float cursorX) {
        this.cursorX = cursorX;
    }

    public void setCursorY(float cursorY) {
        this.cursorY = cursorY;
    }

    public void setPointerX(float pointerX) {
        this.pointerX = pointerX;
    }

    public void setPointerY(float pointerY) {
        this.pointerY = pointerY;
    }

    public ViewManager getViewManager() {
        return viewManager;
    }

    public RelativeLayout getBaseLayout() {
        return baseLayout;
    }

    public TouchPad getTouchPad() {
        return touchPad;
    }

    public TouchCharInput getTouchCharInput() {
        return touchCharInput;
    }

    public void captureMagnifierFrame() {
        if (inputMagnifier != null) {
            inputMagnifier.captureFrame();
        }
    }

    private final BooleanProperty editModeProperty = new SimpleBooleanProperty(this, "editMode", false);

    public BooleanProperty editModeProperty() {
        return editModeProperty;
    }

    public void setEditMode(boolean editMode) {
        editModeProperty.set(editMode);
    }

    public boolean isEditMode() {
        return editModeProperty.get();
    }

    private final IntegerProperty cursorModeProperty = new SimpleIntegerProperty(this, "cursorMode", FCLBridge.CursorEnabled);

    public IntegerProperty cursorModeProperty() {
        return cursorModeProperty;
    }

    private final BooleanProperty showViewBoundariesProperty = new SimpleBooleanProperty(this, "showViewBoundaries", false);

    public BooleanProperty showViewBoundariesProperty() {
        return showViewBoundariesProperty;
    }

    public void setShowViewBoundaries(boolean showViewBoundaries) {
        showViewBoundariesProperty.set(showViewBoundaries);
    }

    public boolean isShowViewBoundaries() {
        return showViewBoundariesProperty.get();
    }

    private final BooleanProperty hideAllViewsProperty = new SimpleBooleanProperty(this, "hideAllViews", false);

    public BooleanProperty hideAllViewsProperty() {
        return hideAllViewsProperty;
    }

    public void setHideAllViews(boolean viewVisible) {
        hideAllViewsProperty.set(viewVisible);
    }

    public boolean isHideAllViews() {
        return hideAllViewsProperty.get();
    }

    /**
     * 编辑会话内手动开启显示的控件组（默认只显示当前编辑组，避免大型布局多组叠加渲染卡顿）
     */
    private final Set<String> editorVisibleGroups = new HashSet<>();

    public boolean isEditorGroupHidden(@NonNull ControlViewGroup group) {
        // 当前编辑组始终显示
        return group != getViewGroup() && !editorVisibleGroups.contains(group.getId());
    }

    public void setEditorGroupHidden(@NonNull ControlViewGroup group, boolean hidden) {
        if (hidden) {
            editorVisibleGroups.remove(group.getId());
        } else {
            editorVisibleGroups.add(group.getId());
        }
    }

    /**
     * 编辑会话内是否允许直接编辑参考组控件（跨组编辑）：关闭时参考组仅作参照，不响应编辑触摸。
     * 默认关闭，避免编辑当前组时误触参考组控件
     */
    private boolean crossGroupEditEnabled = false;

    public boolean isCrossGroupEditEnabled() {
        return crossGroupEditEnabled;
    }

    public void setCrossGroupEditEnabled(boolean enabled) {
        crossGroupEditEnabled = enabled;
        if (!enabled) {
            // 取消参考组控件的选中，避免操作栏悬停在已冻结的控件上
            viewManager.clearGhostSelection();
        }
    }

    /**
     * 复制控件组：完整克隆按键与方向键数据（控件 id 重新生成），
     * 新组插入源组之后并立即在编辑画布显示
     */
    private void copyViewGroup(@NonNull ControlViewGroup group) {
        ControlViewGroup copy = new ControlViewGroup(UUID.randomUUID().toString());
        copy.setName(group.getName() + getActivity().getString(R.string.menu_control_view_group_copy_suffix));
        copy.setVisibility(group.getVisibility());
        ControlViewGroup.ViewData viewData = new ControlViewGroup.ViewData();
        for (ControlButtonData button : group.getViewData().buttonList()) {
            viewData.buttonList().add(button.clone());
        }
        for (ControlDirectionData direction : group.getViewData().directionList()) {
            viewData.directionList().add(direction.clone());
        }
        copy.setViewData(viewData);
        copy.setDataLoaded(true);
        List<ControlViewGroup> groups = getController().viewGroups();
        groups.add(groups.indexOf(group) + 1, copy);
        // 副本在编辑画布立即显示
        setEditorGroupHidden(copy, false);
        rightMenuAdapter.rebuild();
        viewManager.saveController();
        viewManager.initializeController();
    }

    /**
     * 新建控件组（右侧面板"添加控件组"）
     */
    private void addEditGroup() {
        EditViewGroupDialog dialog = new EditViewGroupDialog(getActivity(), this, new ControlViewGroup(UUID.randomUUID().toString()), (name, visibility) -> {
            ControlViewGroup viewGroup = new ControlViewGroup(UUID.randomUUID().toString());
            viewGroup.setName(name);
            viewGroup.setVisibility(visibility);
            // 内存新建的组按键数据天然完整，无需从磁盘补全；不标记会因按需加载失败而无法添加按键
            viewGroup.setDataLoaded(true);
            getController().addViewGroup(viewGroup);
            rightMenuAdapter.rebuild();
            viewManager.saveController();
            viewManager.initializeController();
        });
        dialog.show();
    }

    /**
     * 控件组合并：把 source 的全部控件移动到 target（控件 id 保持不变），原组保留但清空。
     * 双方按键数据未加载时先按需加载再执行。
     */
    private void mergeViewGroup(ControlViewGroup source, ControlViewGroup target) {
        if (source == null || target == null || source == target) {
            return;
        }
        loadGroupThen(source, () -> loadGroupThen(target, () -> {
            for (ControlButtonData button : new ArrayList<>(source.getViewData().buttonList())) {
                target.getViewData().addButton(button);
            }
            for (ControlDirectionData direction : new ArrayList<>(source.getViewData().directionList())) {
                target.getViewData().addDirection(direction);
            }
            source.getViewData().buttonList().clear();
            source.getViewData().directionList().clear();
            viewManager.saveController();
            rightMenuAdapter.rebuild();
            viewManager.initializeController();
        }));
    }

    /** 数据就绪后（必要时按需加载）在主线程执行动作 */
    private void loadGroupThen(ControlViewGroup group, Runnable action) {
        if (group.isDataLoaded()) {
            action.run();
            return;
        }
        Controllers.loadViewGroup(getController(), group, new Controllers.ViewGroupLoadCallback() {
            @Override
            public void onLoaded(ControlViewGroup viewGroup) {
                action.run();
            }

            @Override
            public void onFailed(Throwable e) {
                Logging.LOG.log(Level.WARNING, "Failed to load view group " + group.getId(), e);
                Toast.makeText(getActivity(), getActivity().getString(R.string.edit_view_group_load_failed), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * 切换当前编辑组（含样式名重解析），并刷新控件组面板
     */
    private void selectViewGroup(@Nullable ControlViewGroup viewGroup) {
        setViewGroup(viewGroup);
        if (viewGroup != null) {
            viewGroup.getViewData().buttonList().forEach(it -> {
                String name = it.getStyle().getName();
                ControlButtonStyle style = ButtonStyles.findStyleByName(name);
                if (name.equals(style.getName())) {
                    it.setStyle(style);
                }
            });
            viewGroup.getViewData().directionList().forEach(it -> {
                String name = it.getStyle().getName();
                ControlDirectionStyle style = DirectionStyles.findStyleByName(name);
                if (name.equals(style.getName())) {
                    it.setStyle(style);
                }
            });
        }
        if (rightMenuAdapter != null) {
            rightMenuAdapter.rebuild();
        }
    }

    private final ObjectProperty<Controller> controllerProperty = new SimpleObjectProperty<>(this, "controller", null);

    public ObjectProperty<Controller> controllerProperty() {
        return controllerProperty;
    }

    public void setController(Controller controller) {
        controllerProperty.set(controller);
    }

    public Controller getController() {
        return controllerProperty.get();
    }

    private final ObjectProperty<ControlViewGroup> viewGroupProperty = new SimpleObjectProperty<>(this, "viewGroup", null);

    public ObjectProperty<ControlViewGroup> viewGroupProperty() {
        return viewGroupProperty;
    }

    public void setViewGroup(ControlViewGroup viewGroup) {
        viewGroupProperty.set(viewGroup);
    }

    /**
     * 编辑模式下未选中视图组时选中第一个，保证编辑视图立即可加载，不依赖菜单列表绑定时的兜底回调
     */
    private void selectDefaultViewGroup() {
        if (editModeProperty.get() && getViewGroup() == null && !getController().viewGroups().isEmpty()) {
            setViewGroup(getController().viewGroups().get(0));
        }
    }

    @Nullable
    public ControlViewGroup getViewGroup() {
        return viewGroupProperty.get();
    }

    public boolean isGamepadControl() {
        return gamepadControl;
    }

    public void setGamepadControl(boolean gamepadControl) {
        this.gamepadControl = gamepadControl;
        SharedPreferences sharedPreferences = getActivity().getSharedPreferences("launcher", MODE_PRIVATE);
        sharedPreferences.edit().putBoolean("gamepad_control", gamepadControl).apply();
    }

    private void initLeftMenu() {
        RecyclerView leftMenuList = findViewById(R.id.left_menu_list);
        leftMenuList.setLayoutManager(new LinearLayoutManager(activity));
        leftMenuAdapter = new LeftMenuAdapter(activity, this, new LeftMenuAdapter.Listener() {
            @Override
            public void onButtonClick(@NonNull LeftMenuTag tag) {
                handleLeftButtonClick(tag);
            }

            @Override
            public void onSwitchToggle(@NonNull LeftMenuTag tag, boolean checked) {
                handleLeftSwitchToggle(tag, checked);
            }

            @Override
            public void onSpinnerSelect(@NonNull LeftMenuTag tag, int position) {
                handleLeftSpinnerSelect(tag, position);
            }

            @Override
            public void onSeekBarChange(@NonNull LeftMenuTag tag, int progress) {
                handleLeftSeekBarChange(tag, progress);
            }
        });
        leftMenuList.setAdapter(leftMenuAdapter);
        leftMenuAdapter.rebuild();
        leftMenuList.addItemDecoration(new SpacingDecoration(
                Math.round(6 * activity.getResources().getDisplayMetrics().density)));

        // 撤销/恢复操作区（抽屉底部固定、列表之外）：编辑历史由 ViewManager 持有，历史变化刷新置灰态
        editHistoryBar = findViewById(R.id.edit_history_bar);
        editHistoryUndoButton = findViewById(R.id.edit_history_undo);
        editHistoryRedoButton = findViewById(R.id.edit_history_redo);
        editHistoryUndoButton.setOnClickListener(v -> getViewManager().getEditHistory().undo());
        editHistoryRedoButton.setOnClickListener(v -> getViewManager().getEditHistory().redo());
        getViewManager().getEditHistory().setOnChanged(this::updateEditHistoryState);
        editHistoryBar.setVisibility(isEditMode() ? View.VISIBLE : View.GONE);
        updateEditHistoryState();

        getController().addListener(i -> leftMenuAdapter.rebuild());
        controllerProperty.addListener(invalidate -> {
            setViewGroup(null);
            if (isEditMode()) {
                selectDefaultViewGroup();
            }
            leftMenuAdapter.rebuild();
            if (rightMenuAdapter != null) {
                rightMenuAdapter.rebuild();
            }
            getController().addListener(i -> leftMenuAdapter.rebuild());
        });
        editModeProperty.addListener(i -> {
            leftMenuAdapter.rebuild();
            if (!isEditMode()) {
                // 退出编辑：恢复分类标签页面板（分类保持标签栏当前选中项）
                if (rightMenuAdapter != null) {
                    rightMenuAdapter.rebuild();
                }
                if (rightMenuList != null) {
                    rightMenuList.scrollToPosition(0);
                }
                if (addGroupButton != null) {
                    addGroupButton.setVisibility(View.GONE);
                }
                if (editHistoryBar != null) {
                    editHistoryBar.setVisibility(View.GONE);
                }
                if (rightMenuTitle != null) {
                    rightMenuTitle.setVisibility(View.GONE);
                }
                if (menuTabs != null) {
                    menuTabs.setVisibility(View.VISIBLE);
                }
                return;
            }
            // 进入编辑：隐藏标签栏，右菜单整体替换为控件组面板
            if (rightMenuAdapter != null) {
                rightMenuAdapter.rebuild();
            }
            if (addGroupButton != null) {
                addGroupButton.setVisibility(View.VISIBLE);
            }
            if (editHistoryBar != null) {
                editHistoryBar.setVisibility(View.VISIBLE);
            }
            if (rightMenuTitle != null) {
                rightMenuTitle.setVisibility(View.VISIBLE);
            }
            if (menuTabs != null) {
                menuTabs.setVisibility(View.GONE);
            }
        });

        hideAllViewsProperty.addListener(i -> {
            if (isHideAllViews()) {
                // 菜单视图隐藏后音量键用于唤回菜单，不再保留未完成的按键监听
                cancelKeyBindListen();
                Toast.makeText(activity, R.string.tip_hide_menu_view, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void initRightMenu() {
        rightMenuList = findViewById(R.id.right_menu_list);
        rightMenuList.setLayoutManager(new LinearLayoutManager(activity));
        rightMenuAdapter = new RightMenuAdapter(activity, this, new RightMenuAdapter.Listener() {
            @Override
            public void onButtonClick(@NonNull RightMenuTag tag) {
                handleRightButtonClick(tag);
            }

            @Override
            public void onSwitchToggle(@NonNull RightMenuTag tag, boolean checked) {
                handleRightSwitchToggle(tag, checked);
            }

            @Override
            public void onSwitchLongClick(@NonNull RightMenuTag tag) {
                handleRightSwitchLongClick(tag);
            }

            @Override
            public void onSpinnerSelect(@NonNull RightMenuTag tag, int position) {
                handleRightSpinnerSelect(tag, position);
            }

            @Override
            public void onKeyBindClick(@NonNull RightMenuTag tag) {
                startKeyBindListen(tag);
            }

            @Override
            public void onSeekBarChange(@NonNull RightMenuTag tag, int progress) {
                handleRightSeekBarChange(tag, progress);
            }

            @Override
            public void onEditGroupSelect(@NonNull ControlViewGroup group) {
                selectViewGroup(group);
            }

            @Override
            public void onEditGroupToggle(@NonNull ControlViewGroup group, boolean visible) {
                setEditorGroupHidden(group, !visible);
                viewManager.initializeController();
            }

            @Override
            public void onEditGroupCopy(@NonNull ControlViewGroup group) {
                // 轻量加载的组先补全 viewData 再整体克隆
                Controllers.loadViewGroup(getController(), group, new Controllers.ViewGroupLoadCallback() {
                    @Override
                    public void onLoaded(ControlViewGroup loaded) {
                        copyViewGroup(loaded);
                    }

                    @Override
                    public void onFailed(Throwable e) {
                        Logging.LOG.log(Level.SEVERE, "Failed to copy view group", e);
                        Toast.makeText(getActivity(), getActivity().getString(R.string.menu_control_view_group_copy_failed), Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onEditGroupAdd() {
                addEditGroup();
            }

            @Override
            public void onEditGroupEdit(@NonNull ControlViewGroup group) {
                EditViewGroupDialog.Callback callback = new EditViewGroupDialog.Callback() {
                    @Override
                    public void onPositive(String name, ControlViewGroup.Visibility visibility) {
                        group.setName(name);
                        group.setVisibility(visibility);
                        getController().updateViewGroup(group);
                        viewManager.saveController();
                        rightMenuAdapter.rebuild();
                    }

                    @Override
                    public boolean supportsMerge() {
                        return true;
                    }

                    @Override
                    public void onMergeToGroup(ControlViewGroup source) {
                        // 选择目标组后把 source 全部控件转移过去（控件组合并）
                        ArrayList<ControlViewGroup> candidates = new ArrayList<>(getController().viewGroups());
                        candidates.remove(source);
                        if (candidates.isEmpty()) {
                            Toast.makeText(getActivity(), getActivity().getString(R.string.edit_view_no_group), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        ArrayList<String> names = new ArrayList<>();
                        for (ControlViewGroup group : candidates) {
                            names.add(group.getName());
                        }
                        ItemSelectionDialog.show(getActivity(),
                                getActivity().getString(R.string.select_target_group_title), names, true, -1,
                                (position, item) -> mergeViewGroup(source, candidates.get(position)));
                    }
                };
                EditViewGroupDialog dialog = new EditViewGroupDialog(getActivity(), GameMenu.this, group, callback);
                dialog.show();
            }

            @Override
            public void onEditGroupRemove(@NonNull ControlViewGroup group) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(activity);
                builder.setCancelable(false);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO);
                builder.setMessage(activity.getString(R.string.menu_control_view_group_delete));
                builder.setPositiveButton(() -> {
                    getController().removeViewGroup(group);
                    if (group == getViewGroup()) {
                        setViewGroup(null);
                    }
                    rightMenuAdapter.rebuild();
                    viewManager.saveController();
                    viewManager.initializeController();
                });
                builder.setNegativeButton(null);
                builder.create().show();
            }
        });
        rightMenuList.setAdapter(rightMenuAdapter);
        rightMenuAdapter.rebuild();
        rightMenuList.addItemDecoration(new SpacingDecoration(
                Math.round(6 * activity.getResources().getDisplayMetrics().density)));
        // 编辑模式控件组长按拖动排序：拖动中实时交换组顺序，松手持久化并按新 z 序重建控件
        ItemTouchHelper.SimpleCallback dragCallback = new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean isLongPressDragEnabled() {
                return isEditMode();
            }

            @Override
            public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                return rightMenuAdapter.isControlGroupPosition(viewHolder.getBindingAdapterPosition())
                        ? makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0)
                        : makeMovementFlags(0, 0);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = rightMenuAdapter.groupIndexOf(viewHolder.getBindingAdapterPosition());
                int to = rightMenuAdapter.groupIndexOf(target.getBindingAdapterPosition());
                List<ControlViewGroup> groups = getController().viewGroups();
                if (from < 0 || to < 0 || from >= groups.size() || to >= groups.size()) {
                    return false;
                }
                Collections.swap(groups, from, to);
                rightMenuAdapter.notifyItemMoved(viewHolder.getBindingAdapterPosition(), target.getBindingAdapterPosition());
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                // 拖动结束：持久化组顺序并按新 z 序重建控件
                getViewManager().saveController();
                viewManager.initializeController();
            }
        };
        new ItemTouchHelper(dragCallback).attachToRecyclerView(rightMenuList);

        // 分类标签栏：顶部图标切换分类，下方列表直接显示所选分类的功能项。
        // menu_right.xml 的 TabItem 顺序须与 RightMenuCategory 声明顺序一致
        menuTabs = findViewById(R.id.menu_tabs);
        RightMenuCategory[] categories = RightMenuCategory.values();
        for (int i = 0; i < menuTabs.getTabCount() && i < categories.length; i++) {
            TabLayout.Tab tab = menuTabs.getTabAt(i);
            if (tab != null) {
                // 纯图标 Tab 无文字，以分类名作无障碍描述
                tab.setContentDescription(activity.getString(categories[i].getTitleRes()));
            }
        }
        menuTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(@NonNull TabLayout.Tab tab) {
                if (tab.getPosition() < categories.length) {
                    rightMenuAdapter.showCategory(categories[tab.getPosition()]);
                    rightMenuList.scrollToPosition(0);
                }
            }

            @Override
            public void onTabUnselected(@NonNull TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(@NonNull TabLayout.Tab tab) {
            }
        });
        // XML 声明的 TabItem 无默认选中态，需显式选中第一个分类
        menuTabs.selectTab(menuTabs.getTabAt(0));

        rightMenuTitle = findViewById(R.id.menu_title);
        // 编辑模式控件组面板的底部固定按钮
        addGroupButton = findViewById(R.id.add_group_button);
        addGroupButton.setOnClickListener(v -> addEditGroup());
        addGroupButton.setVisibility(isEditMode() ? View.VISIBLE : View.GONE);
        // editModeProperty 的监听注册于本方法之前，启动即处于编辑态（布局编辑器）时
        // 监听回调会因标题未初始化而跳过，此处补一次同步
        rightMenuTitle.setVisibility(isEditMode() ? View.VISIBLE : View.GONE);
        menuTabs.setVisibility(isEditMode() ? View.GONE : View.VISIBLE);

        logWindow.setVisibility(menuSetting.isShowLog() || (!isSimulated() && menuSetting.isAutoShowLog())
                ? View.VISIBLE : View.GONE);
    }

    /** 撤销/恢复可用性：空栈半透明置灰禁点（EditHistory 每次记录/回放/清空后回调） */
    private void updateEditHistoryState() {
        if (editHistoryUndoButton == null || editHistoryRedoButton == null) {
            return;
        }
        EditHistory history = getViewManager().getEditHistory();
        boolean canUndo = history.canUndo();
        boolean canRedo = history.canRedo();
        editHistoryUndoButton.setEnabled(canUndo);
        editHistoryUndoButton.setAlpha(canUndo ? 1f : 0.4f);
        editHistoryRedoButton.setEnabled(canRedo);
        editHistoryRedoButton.setAlpha(canRedo ? 1f : 0.4f);
    }

    @Override
    public void setup(FCLActivity activity, FCLBridge fclBridge) {
        this.activity = activity;
        this.fclBridge = fclBridge;
        this.simulated = fclBridge == null;
        this.gamepadControl = activity.getSharedPreferences("launcher", MODE_PRIVATE).getBoolean("gamepad_control", true);
        this.fclInput = new FCLInput(this);
        if (!Controllers.isInitialized()) {
            Controllers.init();
        }
        if (!ButtonStyles.isInitialized()) {
            ButtonStyles.init();
        }
        if (!DirectionStyles.isInitialized()) {
            DirectionStyles.init();
        }
        if (!QuickInputTexts.isInitialized()) {
            QuickInputTexts.init();
        }

        if (Files.exists(new File(FCLPath.FILES_DIR + "/menu_setting.json").toPath())) {
            try {
                this.menuSetting = new GsonBuilder()
                        .setPrettyPrinting()
                        .create()
                        .fromJson(FileUtils.readText(new File(FCLPath.FILES_DIR + "/menu_setting.json")), MenuSetting.class);
                //如果文件损坏，menuSetting可能为空
                if (this.menuSetting == null) {
                    this.menuSetting = new MenuSetting();
                    new File(FCLPath.FILES_DIR + "/menu_setting.json").delete();
                }
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to load menu setting, use default", e);
                this.menuSetting = new MenuSetting();
            }
        } else {
            this.menuSetting = new MenuSetting();
        }

        this.menuSetting.addOnChangeListener(() -> {
            String content = new GsonBuilder().setPrettyPrinting().create().toJson(menuSetting);
            try {
                FileUtils.writeText(new File(FCLPath.FILES_DIR + "/menu_setting.json"), content);
            } catch (IOException e) {
                Logging.LOG.log(Level.SEVERE, "Failed to save menu setting", e);
            }
        });

        editModeProperty.set(isSimulated());
        controllerProperty.set(Controllers.findControllerById(activity.getIntent().getExtras().getString("controller")));
        selectDefaultViewGroup();

        baseLayout = findViewById(R.id.base_layout);
        touchPad = findViewById(R.id.touch_pad);
        gameItemBar = findViewById(R.id.game_item_bar);
        logWindow = findViewById(R.id.log_window);
        fpsText = findViewById(R.id.fps);
        memoryText = findViewById(R.id.memory);
        touchCharInput = findViewById(R.id.input_scanner);
        inputMagnifier = findViewById(R.id.input_magnifier);
        touchControllerInputView = findViewById(R.id.touchcontroller_input_view);
        launchProgress = findViewById(R.id.launch_progress);
        cursorView = findViewById(R.id.cursor);

        if (!isSimulated()) {
            inputMagnifier.setup(activity.findViewById(R.id.texture_view), touchCharInput, menuSetting);
            if (menuSetting.isShowLaunchProgress()) {
                ImageUtil.loadInto(baseLayout, ThemeEngine.getInstance().getTheme().getBackground(activity));
                launchProgress.setVisibility(View.VISIBLE);
            }
            assert getBridge() != null;
            gameOption = new GameOption(getBridge().getGameDir());
            touchPad.post(() -> gameItemBar.setup(this, gameOption));
        }
        touchPad.init(this);
        touchCharInput.setCharacterSender(this, new LwjglCharSender(this));
        initCursorView(activity);

        gyroscope = new Gyroscope(this);

        viewManager = new ViewManager(this);

        initLeftMenu();
        initRightMenu();

        viewManager.setup();

        // 初始化时应用开关副作用（FPS/内存线程、持续性能模式），
        // 使重启后已开启的设置保持生效（开关行绑定不触发副作用回调）
        toggleFps(menuSetting.isShowFps());
        toggleMemory(menuSetting.isShowMemory());
        activity.getWindow().setSustainedPerformanceMode(menuSetting.isPerformanceMode());

        if (new File(FCLPath.FILES_DIR, "cursor.gif").exists()) {
            Glide.with(getCursor()).asGif().skipMemoryCache(true).load(new File(FCLPath.FILES_DIR, "cursor.gif")).into(new CustomViewTarget<CursorView, GifDrawable>(getCursor()) {
                @Override
                public void onLoadFailed(@Nullable Drawable errorDrawable) {
                }

                @Override
                public void onResourceReady(@NonNull GifDrawable resource, @Nullable Transition<? super GifDrawable> transition) {
                    getCursor().setImageDrawable(resource);
                    resource.start();
                }

                @Override
                protected void onResourceCleared(@Nullable Drawable placeholder) {
                }
            });
        } else if (new File(FCLPath.FILES_DIR, "cursor.png").exists()) {
            Bitmap bitmap = BitmapFactory.decodeFile(new File(FCLPath.FILES_DIR, "cursor.png").getAbsolutePath());
            BitmapDrawable drawable = new BitmapDrawable(getActivity().getResources(), bitmap);
            getCursor().setImageDrawable(drawable);
        }

        if (getBridge() != null && getBridge().hasTouchController()) {
            SharedPreferences sharedPreferences = getActivity().getSharedPreferences("launcher", MODE_PRIVATE);
            touchController = new TouchController(getActivity(), AndroidUtilKt.getScreenWidth(), AndroidUtilKt.getScreenHeight(), sharedPreferences.getInt("vibrationDuration", 100));

            touchControllerInputView.setClient(touchController.getClient());
            touchControllerInputView.setFclInput(fclInput);
            touchControllerInputView.setSize(AndroidUtilKt.getScreenWidth(), AndroidUtilKt.getScreenHeight());
            touchControllerInputView.setDisableFullScreenInput(sharedPreferences.getBoolean("disableFullscreenInput", true));
        }

        touchPad.setOnGenericMotionListener((view, motionEvent) -> {
            if (motionEvent.isFromSource(InputDevice.SOURCE_MOUSE) && menuSetting.isPhysicalMouseMode()) {
                if (getCursorMode() == FCLBridge.CursorEnabled && motionEvent.getAction() == MotionEvent.ACTION_HOVER_MOVE) {
                    getInput().setPointer(motionEvent.getRawX(), motionEvent.getRawY());
                    return true;
                }
                return fclInput.handleExternalMouseEvent(motionEvent);
            }
            return false;
        });
        if (menuSetting.isHideMenuView()) {
            Toast.makeText(activity, R.string.tip_hide_menu_view, Toast.LENGTH_LONG).show();
        }
    }

    private void initCursorView(FCLActivity activity) {
        ViewGroup.LayoutParams layoutParams = cursorView.getLayoutParams();
        layoutParams.width = ConvertUtils.dip2px(activity, menuSetting.getMouseSize());
        layoutParams.height = ConvertUtils.dip2px(activity, menuSetting.getMouseSize());
        cursorView.setLayoutParams(layoutParams);
        cursorView.setOffsetX(menuSetting.getMouseOffsetX());
        cursorView.setOffsetY(menuSetting.getMouseOffsetY());
    }

    @Override
    public View getLayout() {
        if (layout == null) {
            layout = LayoutInflater.from(activity).inflate(R.layout.view_game_menu, null);
            DrawerLayout drawerLayout = (DrawerLayout) layout;
            drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
            // 右菜单收起即退出按键监听态：悬置的监听会吞掉所有按键（含唤回菜单的音量键），
            // 并把下一个按下的键误绑定为快捷键
            drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
                @Override
                public void onDrawerClosed(@NonNull View drawerView) {
                    if (isRightMenuDrawer(drawerView)) {
                        cancelKeyBindListen();
                    }
                }
            });
        }
        return layout;
    }

    @Override
    @Nullable
    public FCLBridge getBridge() {
        return fclBridge;
    }

    @Override
    public FCLBridgeCallback getCallbackBridge() {
        return this;
    }

    @Override
    public FCLInput getInput() {
        return fclInput;
    }

    @Override
    public CursorView getCursor() {
        return cursorView;
    }

    public GameOption getGameOption() {
        return gameOption;
    }

    @Override
    public void onPause() {
        if (cursorModeProperty.get() == FCLBridge.CursorDisabled) {
            fclInput.sendKeyEvent(FCLKeycodes.KEY_ESC, true);
            fclInput.sendKeyEvent(FCLKeycodes.KEY_ESC, false);
        }
        fclInput.stopCaptureWatchdog();
        fclInput.resetExternalMouseState();
        cancelKeyBindListen();
        gyroscope.disableSensor();
    }

    @Override
    public void onResume() {
        fclInput.startCaptureWatchdog();
        if (menuSetting != null && menuSetting.isEnableGyroscope() && gyroscope != null) {
            gyroscope.enableSensor();
        }
    }

    /** 游戏是否已渲染首帧（onGraphicOutput 置位），日志窗自动显隐的阶段判断依据 */
    private boolean graphicOutput = false;

    @Override
    public void onGraphicOutput() {
        graphicOutput = true;
        baseLayout.setBackground(null);
        baseLayout.removeView(launchProgress);
        if (!menuSetting.isShowLog() && menuSetting.isAutoShowLog()) {
            logWindow.setVisibility(View.GONE);
        }
    }

    @Override
    public void onCursorModeChange(int mode) {
        activity.runOnUiThread(() -> {
            if (lastCursorMode == mode)
                return;
            lastCursorMode = mode;
            this.cursorModeProperty.set(mode);
            // 模式切换只重对齐来源，不补发鼠标键释放：按住中的键等来源自身抬起时再释放，
            // 抢先释放会打断「按住某键」的交互（如机械动力数值设置界面松开右键才确认）；
            // 手动捕获接管同步回归自动管理
            getInput().onCursorModeChanged();
            getInput().resetManualCaptureControl();
            if (mode == FCLBridge.CursorEnabled) {
                getCursor().setVisibility(View.VISIBLE);
                gameItemBar.setVisibility(View.GONE);
                getInput().setPointer(AndroidUtilKt.getScreenWidth() / 2, AndroidUtilKt.getScreenHeight() / 2, "Gyro");
                if (menuSetting.isPhysicalMouseMode()) {
                    getInput().getFocusableView().releasePointerCapture();
                    getInput().getFocusableView().clearFocus();
                } else {
                    // 游戏退出捕获时系统可能顺带释放 pointer capture，立即补回
                    getInput().ensurePointerCapture();
                }
            } else {
                getCursor().setVisibility(View.GONE);
                if (getBridge() != null && !getBridge().hasTouchController()) {
                    gameItemBar.setVisibility(View.VISIBLE);
                }
                if (menuSetting.isPhysicalMouseMode()) {
                    getInput().getFocusableView().requestFocus();
                    getInput().getFocusableView().requestPointerCapture();
                } else {
                    getInput().ensurePointerCapture();
                }
            }
        });
    }

    private boolean firstLog = true;

    @Override
    public void onLog(String log) {
        if (fclBridge != null) {
            if (log.contains("version string:") || log.contains("OR:") || log.contains("ERROR:") || log.contains("INTERNAL ERROR:")) {
                return;
            }
            logWindow.appendLog(log);
            if (BuildConfig.DEBUG) {
                Log.d("FCL Debug", log);
            }
            try {
                if (firstLog) {
                    FileUtils.writeText(new File(fclBridge.getLogPath()), log);
                    firstLog = false;
                } else {
                    FileUtils.writeTextWithAppendMode(new File(fclBridge.getLogPath()), log);
                }
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Can't log game log to target file", e.getMessage());
            }
        }
    }

    @Override
    public void onExit(int exitCode) {
        if (exitCode != 0 && fclBridge != null) {
            JVMCrashActivity.startCrashActivity(true, activity, exitCode, fclBridge.getLogPath());
            Logging.LOG.log(Level.INFO, "JVM crashed, start jvm crash activity to show errors now!");
        }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    @NonNull
    public final <T extends View> T findViewById(int id) {
        return getLayout().findViewById(id);
    }

    public void openQuickInput() {
        QuickInputDialog dialog = new QuickInputDialog(activity, this);
        dialog.show();
    }

    private void handleLeftButtonClick(LeftMenuTag tag) {
        switch (tag) {
            case ADD_BUTTON: {
                if (getViewGroup() == null) {
                    Toast.makeText(getActivity(), getActivity().getString(R.string.edit_view_no_group), Toast.LENGTH_SHORT).show();
                } else {
                    // 新控件默认落在屏幕中心：默认 (0,0) 会被打开着的左侧菜单挡住，看起来像"添加后消失"
                    ControlButtonData data = new ControlButtonData(UUID.randomUUID().toString());
                    data.getBaseInfo().setXPosition(500);
                    data.getBaseInfo().setYPosition(500);
                    EditViewDialog dialog = new EditViewDialog(getActivity(), data, this, new EditViewDialog.Callback() {
                        @Override
                        public void onPositive(CustomControl view) {
                            viewManager.addView(view);
                        }

                        @Override
                        public void onClone(CustomControl view) {
                            // Ignore
                        }
                    }, false);
                    dialog.show();
                }
                break;
            }
            case ADD_DIRECTION: {
                if (getViewGroup() == null) {
                    Toast.makeText(getActivity(), getActivity().getString(R.string.edit_view_no_group), Toast.LENGTH_SHORT).show();
                } else {
                    // 新控件默认落在屏幕中心：默认 (0,0) 会被打开着的左侧菜单挡住，看起来像"添加后消失"
                    ControlDirectionData data = new ControlDirectionData(UUID.randomUUID().toString());
                    data.getBaseInfo().setXPosition(500);
                    data.getBaseInfo().setYPosition(500);
                    EditViewDialog dialog = new EditViewDialog(getActivity(), data, this, new EditViewDialog.Callback() {
                        @Override
                        public void onPositive(CustomControl view) {
                            viewManager.addView(view);
                        }

                        @Override
                        public void onClone(CustomControl view) {
                            // Ignore
                        }
                    }, false);
                    dialog.show();
                }
                break;
            }
            case MANAGE_BUTTON_STYLE: {
                ButtonStyleDialog dialog = new ButtonStyleDialog(getActivity(), false, null, null);
                dialog.show();
                break;
            }
            case MANAGE_DIRECTION_STYLE: {
                DirectionStyleDialog dialog = new DirectionStyleDialog(getActivity(), false, null, null);
                dialog.show();
                break;
            }
        }
    }

    private void handleLeftSwitchToggle(LeftMenuTag tag, boolean checked) {
        switch (tag) {
            case EDIT_MODE:
                setEditMode(checked);
                if (checked) {
                    // 每次进入编辑模式重置为只显示当前编辑组，其他组由右侧面板手动开启
                    editorVisibleGroups.clear();
                    selectDefaultViewGroup();
                    Toast.makeText(getActivity(), R.string.menu_controls_edit_hint, Toast.LENGTH_LONG).show();
                }
                break;
            case SHOW_BOUNDARY:
                setShowViewBoundaries(checked);
                break;
            case HIDE_ALL:
                setHideAllViews(checked);
                break;
            case AUTO_FIT:
                menuSetting.setAutoFit(checked);
                break;
            case SNAP_ADJACENT_ONLY:
                menuSetting.setSnapAdjacentOnly(checked);
                break;
            case CROSS_GROUP_EDIT:
                setCrossGroupEditEnabled(checked);
                break;
        }
    }

    private void handleLeftSpinnerSelect(LeftMenuTag tag, int position) {
        if (tag == LeftMenuTag.CURRENT_CONTROLLER) {
            setController(Controllers.getControllers().get(position));
        }
    }

    private void handleLeftSeekBarChange(LeftMenuTag tag, int progress) {
        if (tag == LeftMenuTag.AUTO_FIT_DIST) {
            menuSetting.setAutoFitDist(progress);
        } else if (tag == LeftMenuTag.CONTROLS_OPACITY) {
            menuSetting.setControlsOpacity(progress);
            viewManager.applyControlsOpacity();
        }
    }

    private void handleRightButtonClick(RightMenuTag tag) {
        switch (tag) {
            case OPEN_MULTIPLAYER: {
                if (multiplayerDialog == null) {
                    int width = (int) (AndroidUtilKt.getScreenWidth() * 0.7);
                    int height = (int) (AndroidUtilKt.getScreenHeight() * 0.9);
                    multiplayerDialog = new MultiplayerDialog(getActivity(), getActivity(), width, height);
                }
                multiplayerDialog.show();
                break;
            }
            case OPEN_QUICK_INPUT:
                openQuickInput();
                break;
            case OPEN_SEND_KEY: {
                ObservableList<Integer> list = FXCollections.observableList(new ArrayList<>());
                new SelectKeycodeDialog(getActivity(), list, false, true, (dialog) -> {
                    Schedulers.io().execute(() -> {
                        list.forEach(key -> getInput().sendKeyEvent(key, true));
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException ignore) {
                        }
                        list.forEach(key -> getInput().sendKeyEvent(key, false));
                    });
                    return Unit.INSTANCE;
                }).show();
                break;
            }
            case GAMEPAD_RESET_MAPPER:
                Remapper.wipePreferences(getActivity());
                getInput().resetMapper();
                break;
            case GAMEPAD_BUTTON_BINDING:
                fclInput.checkGamepad();
                if (fclInput.getGamepad() != null) {
                    new GamepadMapDialog(getActivity(), fclInput).show();
                }
                break;
            case FORCE_RESOLUTION_SIZE:
                editForceResolutionSize();
                break;
            case TOUCH_CLICK_RESET:
                menuSetting.setTouchClickMinMs(MenuSetting.DEFAULT_TOUCH_CLICK_MIN_MS);
                menuSetting.setTouchClickMaxMs(MenuSetting.DEFAULT_TOUCH_CLICK_MAX_MS);
                menuSetting.setTouchClickToleranceXDp(MenuSetting.DEFAULT_TOUCH_CLICK_TOLERANCE_X_DP);
                menuSetting.setTouchClickToleranceYDp(MenuSetting.DEFAULT_TOUCH_CLICK_TOLERANCE_Y_DP);
                if (rightMenuAdapter != null) {
                    rightMenuAdapter.rebuild();
                }
                break;
            case FORCE_EXIT: {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(activity);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setMessage(activity.getString(R.string.menu_settings_force_exit_msg));
                builder.setPositiveButton(() -> android.os.Process.killProcess(android.os.Process.myPid()));
                builder.setNegativeButton(null);
                builder.setCancelable(false);
                builder.create().show();
                break;
            }
        }
    }

    private void handleRightSwitchToggle(RightMenuTag tag, boolean checked) {
        switch (tag) {
            case LOCK_VIEW:
                menuSetting.setLockMenuView(checked);
                break;
            case HIDE_VIEW:
                menuSetting.setHideMenuView(checked);
                menuView.setVisibility(checked ? View.INVISIBLE : View.VISIBLE);
                if (checked) {
                    Toast.makeText(activity, R.string.tip_hide_menu_view, Toast.LENGTH_LONG).show();
                }
                break;
            case SHOW_FPS:
                toggleFps(checked);
                break;
            case SHOW_MEMORY:
                toggleMemory(checked);
                break;
            case SOFT_KEYBOARD_ADJUST:
                menuSetting.setDisableSoftKeyAdjust(checked);
                break;
            case IME_MAGNIFIER_AUTO_SHOW:
                menuSetting.setImeMagnifierAutoShow(checked);
                break;
            case FORCE_RESOLUTION:
                menuSetting.setForceResolution(checked);
                if (checked) {
                    // 实验性选项提示；默认 1920x1080 直接生效，宽高经"设置"按钮修改
                    Toast.makeText(activity, R.string.settings_advanced_force_resolution_desc, Toast.LENGTH_LONG).show();
                }
                applyForceResolution();
                break;
            case DISABLE_GESTURE:
                menuSetting.setDisableGesture(checked);
                break;
            case DISABLE_LEFT_TOUCH:
                menuSetting.setDisableLeftTouch(checked);
                break;
            case GYRO:
                menuSetting.setEnableGyroscope(checked);
                if (checked) {
                    gyroscope.enableSensor();
                } else {
                    gyroscope.disableSensor();
                }
                break;
            case GYRO_INVERT_X:
                menuSetting.setInvertGyroscopeX(checked);
                break;
            case GYRO_INVERT_Y:
                menuSetting.setInvertGyroscopeY(checked);
                break;
            case PHYSICAL_MOUSE:
                menuSetting.setPhysicalMouseMode(checked);
                // 模式切换即时生效：菜单态改用系统指针时释放捕获，改回虚拟指针时立即补回，不等看门狗轮询
                if (checked) {
                    if (getCursorMode() == FCLBridge.CursorEnabled) {
                        View focusView = getInput().getFocusableView();
                        if (focusView != null && focusView.hasPointerCapture()) {
                            focusView.releasePointerCapture();
                        }
                    }
                } else {
                    getInput().ensurePointerCapture();
                }
                break;
            case SLIDE_ACCELERATION:
                menuSetting.setSlideAcceleration(checked);
                break;
            case DISTANCE_ACCELERATION:
                menuSetting.setDistanceAcceleration(checked);
                break;
            case SIMULTANEOUS_VIEW_CONTROL:
                menuSetting.setSimultaneousViewControl(checked);
                // 切换后清空占用者，避免上一模式的占用残留阻塞另一来源
                getInput().resetLookOwner();
                break;
            case GAMEPAD_CONTROL:
                setGamepadControl(checked);
                // 联动刷新：手柄关闭时输入模式选择器禁用
                rightMenuAdapter.rebuild();
                break;
            case PERFORMANCE_MODE:
                menuSetting.setPerformanceMode(checked);
                activity.getWindow().setSustainedPerformanceMode(checked);
                break;
            case REQUEST_MAX_REFRESH_RATE:
                menuSetting.setRequestMaxRefreshRate(checked);
                if (getActivity() instanceof JVMActivity jvmActivity) {
                    jvmActivity.applyMaxRefreshRatePolicy();
                }
                break;
            case FULLSCREEN:
                // 与启动器设置页同一功能：更新主题持久化值并应用到当前窗口，
                // 后续焦点恢复/onPostResume 会按主题值重放全屏标志
                ThemeEngine.getInstance().applyAndSave(activity, activity.getWindow(), checked);
                break;
            case SHOW_LAUNCH_PROGRESS:
                // 无即时副作用，下次启动生效
                menuSetting.setShowLaunchProgress(checked);
                break;
            case SHOW_LOG:
                menuSetting.setShowLog(checked);
                logWindow.setVisibility(menuSetting.isShowLog() ? View.VISIBLE : View.GONE);
                break;
            case AUTO_SHOW_LOG:
                menuSetting.setAutoShowLog(checked);
                // 仅首帧渲染前即时生效（此时日志窗由启动流程接管显隐）；首帧后不再打断现状
                if (!graphicOutput) {
                    logWindow.setVisibility(menuSetting.isShowLog() || (!isSimulated() && checked)
                            ? View.VISIBLE : View.GONE);
                }
                break;
            case SDL_AUTO_SHOW_IME:
                SdlSettings.setSdlAutoShowIme(checked);
                break;
        }
    }

    private void handleRightSwitchLongClick(RightMenuTag tag) {
        if (tag == RightMenuTag.SHOW_FPS) {
            fpsText.resetPosition();
        } else if (tag == RightMenuTag.SHOW_MEMORY) {
            memoryText.resetPosition();
        }
    }

    private void handleRightSpinnerSelect(RightMenuTag tag, int position) {
        if (tag == RightMenuTag.GESTURE_MODE) {
            menuSetting.setGestureMode(GestureMode.getById(position));
        } else if (tag == RightMenuTag.MOUSE_MODE) {
            menuSetting.setMouseMoveMode(MouseMoveMode.getById(position));
        } else if (tag == RightMenuTag.GAMEPAD_INPUT_MODE) {
            SdlSettings.setGamepadInputMode(GamepadInputMode.values()[position]);
        } else if (tag == RightMenuTag.CAPTURE_POINTER_MODIFIER) {
            if (isHotkeyConflict(menuSetting.getCapturePointerKey(), position,
                    menuSetting.getImeToggleKey(), menuSetting.getImeToggleModifier())) {
                rejectHotkeyConflict();
                return;
            }
            menuSetting.setCapturePointerModifier(position);
        } else if (tag == RightMenuTag.IME_TOGGLE_MODIFIER) {
            if (isHotkeyConflict(menuSetting.getImeToggleKey(), position,
                    menuSetting.getCapturePointerKey(), menuSetting.getCapturePointerModifier())) {
                rejectHotkeyConflict();
                return;
            }
            menuSetting.setImeToggleModifier(position);
        }
    }

    /**
     * 两个快捷键的键码与修饰键完全一致时会同时触发，视为冲突
     */
    private static boolean isHotkeyConflict(int key, int modifier, int otherKey, int otherModifier) {
        return key != 0 && key == otherKey && modifier == otherModifier;
    }

    /**
     * 拒绝冲突的快捷键配置并还原菜单显示
     */
    private void rejectHotkeyConflict() {
        Toast.makeText(activity, R.string.key_bind_conflict, Toast.LENGTH_SHORT).show();
        if (rightMenuAdapter != null) {
            rightMenuAdapter.rebuild();
        }
    }

    /**
     * 正在等待快捷键绑定按键时为对应菜单项，null 表示未监听
     */
    @Nullable
    private RightMenuTag keyBindListeningTag;

    /**
     * 快捷键设置行点击：进入按键监听，下一个按下的物理键即被绑定
     */
    private void startKeyBindListen(@NonNull RightMenuTag tag) {
        keyBindListeningTag = tag;
        Toast.makeText(activity, R.string.key_bind_listening, Toast.LENGTH_SHORT).show();
    }

    /**
     * 放弃按键监听（右菜单收起、菜单视图隐藏、页面暂停）：未完成的绑定不生效
     */
    private void cancelKeyBindListen() {
        keyBindListeningTag = null;
    }

    /**
     * 抽屉是否为右菜单，快捷键设置行位于其中
     */
    private static boolean isRightMenuDrawer(@NonNull View drawerView) {
        ViewGroup.LayoutParams params = drawerView.getLayoutParams();
        return params instanceof DrawerLayout.LayoutParams
                && ((DrawerLayout.LayoutParams) params).gravity == GravityCompat.END;
    }

    public boolean isKeyBindListening() {
        return keyBindListeningTag != null;
    }

    /**
     * 按键监听期间由 FCLInput 在分发最前调用，消费所有按键；
     * BACK 取消绑定，无法识别的键忽略继续等待
     */
    public void handleKeyBindCaptured(@NonNull KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_UP) {
            return;
        }
        RightMenuTag tag = keyBindListeningTag;
        keyBindListeningTag = null;
        if (tag == null) {
            return;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            return;
        }
        int fclKeycode = AndroidKeycodeMap.convertKeycode(event.getKeyCode());
        if (fclKeycode == FCLKeycodes.KEY_UNKNOWN) {
            Toast.makeText(activity, R.string.key_bind_unknown, Toast.LENGTH_SHORT).show();
            return;
        }
        // 绑定键码配合当前修饰键后不得与另一快捷键完全一致，否则一次按键两个功能同时触发
        if (tag == RightMenuTag.CAPTURE_POINTER_KEY && isHotkeyConflict(fclKeycode, menuSetting.getCapturePointerModifier(),
                menuSetting.getImeToggleKey(), menuSetting.getImeToggleModifier())) {
            Toast.makeText(activity, R.string.key_bind_conflict, Toast.LENGTH_SHORT).show();
            return;
        }
        if (tag == RightMenuTag.IME_TOGGLE_KEY && isHotkeyConflict(fclKeycode, menuSetting.getImeToggleModifier(),
                menuSetting.getCapturePointerKey(), menuSetting.getCapturePointerModifier())) {
            Toast.makeText(activity, R.string.key_bind_conflict, Toast.LENGTH_SHORT).show();
            return;
        }
        if (tag == RightMenuTag.CAPTURE_POINTER_KEY) {
            menuSetting.setCapturePointerKey(fclKeycode);
        } else if (tag == RightMenuTag.IME_TOGGLE_KEY) {
            menuSetting.setImeToggleKey(fclKeycode);
        }
        Toast.makeText(activity, activity.getString(R.string.key_bind_done, RightMenuAdapter.keycodeName(fclKeycode)), Toast.LENGTH_SHORT).show();
        if (rightMenuAdapter != null) {
            rightMenuAdapter.rebuild();
        }
    }

    private void handleRightSeekBarChange(RightMenuTag tag, int progress) {
        int screenWidth = AndroidUtilKt.getScreenWidth();
        int screenHeight = AndroidUtilKt.getScreenHeight();
        switch (tag) {
            case ITEM_BAR_WIDTH:
                menuSetting.setItemBarWidth((int) (screenWidth / 100f * progress));
                GameOption.GameOptionListener widthListener = gameItemBar.getOptionListener();
                if (widthListener != null) {
                    widthListener.onOptionChanged(true);
                }
                break;
            case ITEM_BAR_HEIGHT:
                menuSetting.setItemBarHeight((int) (screenHeight / 100f * progress));
                GameOption.GameOptionListener heightListener = gameItemBar.getOptionListener();
                if (heightListener != null) {
                    heightListener.onOptionChanged(true);
                }
                break;
            case WINDOW_SCALE: {
                double doubleValue = progress / 100d;
                menuSetting.setWindowScale(doubleValue);
                refreshWindowsSize(doubleValue);
                break;
            }
            case CURSOR_OFFSET:
                menuSetting.setCursorOffset(progress);
                if (fclBridge != null) {
                    refreshWindowsSize(menuSetting.getWindowScale());
                }
                break;
            case MOUSE_SENSITIVITY:
                menuSetting.setMouseSensitivity(progress / 100d);
                break;
            case MOUSE_CURSOR_SENSITIVITY:
                menuSetting.setMouseSensitivityCursor(progress / 100d);
                break;
            case MOUSE_SIZE:
                menuSetting.setMouseSize(progress);
                initCursorView(activity);
                break;
            case MOUSE_OFFSET_X:
                menuSetting.setMouseOffsetX(progress);
                cursorView.setOffsetX(menuSetting.getMouseOffsetX());
                break;
            case MOUSE_OFFSET_Y:
                menuSetting.setMouseOffsetY(progress);
                cursorView.setOffsetY(menuSetting.getMouseOffsetY());
                break;
            case GAMEPAD_DEADZONE:
                menuSetting.setGamepadDeadzone(progress / 100d);
                break;
            case GYRO_SENSITIVITY_X:
                // 进度值按百分比显示（100% = 存储倍率 10）
                menuSetting.setGyroscopeSensitivityX(progress / 10);
                break;
            case GYRO_SENSITIVITY_Y:
                menuSetting.setGyroscopeSensitivityY(progress / 10);
                break;
            case TOUCH_CLICK_MIN_MS:
                int oldTouchClickMaxMs = menuSetting.getTouchClickMaxMs();
                menuSetting.setTouchClickMinMs(progress);
                if (menuSetting.getTouchClickMaxMs() != oldTouchClickMaxMs && rightMenuAdapter != null) {
                    rightMenuAdapter.refreshSeekBar(RightMenuTag.TOUCH_CLICK_MAX_MS);
                }
                break;
            case TOUCH_CLICK_MAX_MS:
                int oldTouchClickMinMs = menuSetting.getTouchClickMinMs();
                menuSetting.setTouchClickMaxMs(progress);
                if (menuSetting.getTouchClickMinMs() != oldTouchClickMinMs && rightMenuAdapter != null) {
                    rightMenuAdapter.refreshSeekBar(RightMenuTag.TOUCH_CLICK_MIN_MS);
                }
                break;
            case TOUCH_CLICK_TOLERANCE_X:
                menuSetting.setTouchClickToleranceXDp(progress);
                break;
            case TOUCH_CLICK_TOLERANCE_Y:
                menuSetting.setTouchClickToleranceYDp(progress);
                break;
        }
    }

    @SuppressLint("SetTextI18n")
    private void toggleFps(boolean checked) {
        menuSetting.setShowFps(checked);
        if (isSimulated()) {
            return;
        }
        if (checked) {
            fpsThread = new Thread(() -> {
                FCLBridge.getFps();
                while (menuSetting.isShowFps() && !Thread.currentThread().isInterrupted()) {
                    Schedulers.androidUIThread().execute(() -> fpsText.setText("FPS:" + FCLBridge.getFps()));
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                    }
                }
            });
            fpsThread.setName("FCL FPS Thread");
            fpsThread.start();
        } else {
            if (fpsThread != null) {
                fpsThread.interrupt();
                fpsThread = null;
            }
            fpsText.setText("");
        }
    }

    @SuppressLint("SetTextI18n")
    private void toggleMemory(boolean checked) {
        menuSetting.setShowMemory(checked);
        if (isSimulated()) {
            return;
        }
        if (checked) {
            memoryThread = new Thread(() -> {
                while (menuSetting.isShowMemory() && !Thread.currentThread().isInterrupted()) {
                    long usedMemory = AndroidUtilKt.getUsedMemory(getActivity()) / 1024 / 1024;
                    long totalMemory = AndroidUtilKt.getTotalMemory(getActivity()) / 1024 / 1024;
                    long usage;
                    if (totalMemory > 0) {
                        usage = usedMemory * 100 / totalMemory;
                    } else {
                        usage = -1;
                    }
                    Schedulers.androidUIThread().execute(() -> memoryText.setText("Mem(" + usage + "%): " + usedMemory + " / " + totalMemory + " MB"));
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                    }
                }
            });
            memoryThread.setName("FCL Memory Thread");
            memoryThread.start();
        } else {
            if (memoryThread != null) {
                memoryThread.interrupt();
                memoryThread = null;
            }
            memoryText.setText("");
        }
    }

    private void refreshWindowsSize(double factor) {
        int screenWidth = AndroidUtilKt.getScreenWidth();
        int screenHeight = AndroidUtilKt.getScreenHeight();
        if (fclBridge != null) {
            fclBridge.setScaleFactor(factor);
            int width = (int) ((screenWidth + menuSetting.getCursorOffset()) * factor);
            int height = (int) (screenHeight * factor);
            if (FCLBridge.FORCE_RESOLUTION) {
                width = FCLBridge.FORCE_RESOLUTION_WIDTH;
                height = FCLBridge.FORCE_RESOLUTION_HEIGHT;
            }
            fclBridge.getSurfaceTexture().setDefaultBufferSize(width, height);
            fclBridge.pushEventWindow(width, height);
            // SDL 窗口尺寸不消费 GLFW 窗口事件，调整缩放等不改视图尺寸的变化须显式同步 SDL 分辨率；
            // 须在 pushEventWindow 更新 CallbackBridge.windowWidth/Height 之后调，surfaceChanged() 读的才是新值
            SdlBridge.syncResolution(width, height);
        }
    }

    /**
     * 强制分辨率实时应用：同步静态配置 → 重排 TextureView letterbox → 刷新渲染 buffer 与窗口事件
     */
    private void applyForceResolution() {
        FCLBridge.initForceResolution(menuSetting);
        if (fclBridge == null || isSimulated()) {
            return;
        }
        ((JVMActivity) activity).applyForceResolutionLayout();
        refreshWindowsSize(menuSetting.getWindowScale());
    }

    /**
     * 强制分辨率宽高编辑：输入 "宽x高"，确认后实时应用（仅经"设置"按钮进入）
     */
    private void editForceResolutionSize() {
        EditDialog dialog = new EditDialog(activity,
                menuSetting.getForceResolutionWidth() + "x" + menuSetting.getForceResolutionHeight(),
                str -> {
                    String[] split = str.toLowerCase().trim().split("x");
                    if (split.length == 2) {
                        try {
                            int w = Integer.parseInt(split[0].trim());
                            int h = Integer.parseInt(split[1].trim());
                            if (w > 0 && h > 0) {
                                menuSetting.setForceResolutionWidth(w);
                                menuSetting.setForceResolutionHeight(h);
                                if (menuSetting.isForceResolution()) {
                                    applyForceResolution();
                                }
                                return;
                            }
                        } catch (NumberFormatException ignore) {
                        }
                    }
                    Toast.makeText(activity, R.string.menu_settings_force_resolution_invalid, Toast.LENGTH_SHORT).show();
                });
        dialog.setTitle(R.string.menu_settings_force_resolution_size);
        dialog.show();
    }

    @Nullable
    public TouchController getTouchController() {
        return touchController;
    }
}
