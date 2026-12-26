package com.tungsten.fcl.control.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.tungsten.fcl.R;
import com.tungsten.fcl.control.GameMenu;
import com.tungsten.fcl.control.GameTextSender;
import com.tungsten.fcl.control.GestureMode;
import com.tungsten.fcl.control.MouseMoveMode;
import com.tungsten.fcl.control.TouchClickDetector;
import com.tungsten.fcl.control.data.BaseInfoData;
import com.tungsten.fcl.control.data.ButtonEventData;
import com.tungsten.fcl.control.data.ControlButtonData;
import com.tungsten.fcl.control.data.ControlViewGroup;
import com.tungsten.fcl.control.data.CustomControl;
import com.mio.util.AndroidUtilKt;
import com.tungsten.fclauncher.bridge.FCLBridge;
import com.tungsten.fclcore.fakefx.beans.InvalidationListener;
import com.tungsten.fclcore.fakefx.beans.binding.Bindings;
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.BooleanPropertyBase;
import com.tungsten.fclcore.fakefx.beans.property.ObjectProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleObjectProperty;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;
import com.tungsten.fcllibrary.util.ConvertUtils;

import java.util.Objects;
import java.util.UUID;


/**
 * Custom game control button.
 */
@SuppressLint("ViewConstructor")
public class ControlButton extends AppCompatButton implements CustomView {

    private InvalidationListener notifyListener;
    private InvalidationListener dataChangeListener;
    private InvalidationListener boundaryListener;
    private InvalidationListener visibilityListener;
    private InvalidationListener alphaListener;

    private final GameMenu menu;
    private Path boundaryPath;
    private final Paint boundaryPaint;
    private final int screenWidth;
    private final int screenHeight;
    private int cursorMode;

    private BooleanProperty visibilityProperty;

    private boolean ghost = false;

    @Override
    public void setGhost(boolean ghost) {
        this.ghost = ghost;
        updateAlpha();
    }

    @Override
    public boolean isGhost() {
        return ghost;
    }

    /** alpha 合并优先级：一键隐藏 > 编辑参考组 > 全局不透明度 */
    private void updateAlpha() {
        setAlpha(menu.getViewManager().resolveAlpha(this));
    }

    @Override
    public void setSelected(boolean selected) {
        this.selected = selected;
        if (selected) {
            // 线框与手柄跟随主题色
            int color = ThemeEngine.getInstance().getTheme().getColor();
            selectedPaint.setColor(color);
            handlePaint.setColor(color);
        }
        invalidate();
    }

    @Override
    public boolean isSelected() {
        return selected;
    }

    private final BooleanProperty parentVisibilityProperty = new SimpleBooleanProperty(this, "parentVisibility", true);

    public BooleanProperty parentVisibilityProperty() {
        return parentVisibilityProperty;
    }

    public void setParentVisibility(boolean parentVisibility) {
        parentVisibilityProperty.set(parentVisibility);
    }

    public boolean isParentVisibility() {
        return parentVisibilityProperty.get();
    }

    private final ObjectProperty<ControlButtonData> dataProperty = new SimpleObjectProperty<>(this, "data", new ControlButtonData(UUID.randomUUID().toString()));

    public ObjectProperty<ControlButtonData> dataProperty() {
        return dataProperty;
    }

    public void setData(ControlButtonData data) {
        dataProperty.set(data);
    }

    public ControlButtonData getData() {
        return dataProperty.get();
    }

    /** 置空 outline：按键悬浮在游戏画面上不投影阴影，elevation 仍决定按键堆叠 z 序 */
    private static final ViewOutlineProvider NO_SHADOW_OUTLINE = new ViewOutlineProvider() {
        @Override
        public void getOutline(@NonNull View view, @NonNull Outline outline) {
            outline.setEmpty();
        }
    };

    public ControlButton(@NonNull Context context, GameMenu gameMenu, ViewListener listener) {
        super(context);
        this.menu = gameMenu;
        setElevation(113.0f);
        setOutlineProvider(NO_SHADOW_OUTLINE);

        setStateListAnimator(null);

        boundaryPath = new Path();
        boundaryPaint = new Paint();
        boundaryPaint.setAntiAlias(true);
        boundaryPaint.setColor(Color.RED);
        boundaryPaint.setStyle(Paint.Style.STROKE);
        boundaryPaint.setStrokeWidth(3);
        selectedPaint.setAntiAlias(true);
        selectedPaint.setStyle(Paint.Style.STROKE);
        selectedPaint.setStrokeWidth(4);
        handlePaint.setAntiAlias(true);
        handlePaint.setStyle(Paint.Style.FILL);
        screenWidth = AndroidUtilKt.getScreenWidth();
        screenHeight = AndroidUtilKt.getScreenHeight();

        notifyListener = invalidate -> Schedulers.androidUIThread().execute(() -> {
            notifyData();
            cancelAllEvent();
        });
        dataChangeListener = invalidate -> Schedulers.androidUIThread().execute(() -> {
            notifyData();
            cancelAllEvent();
            getData().addListener(notifyListener);
        });
        boundaryListener = invalidate -> Schedulers.androidUIThread().execute(() -> {
            boundaryPath = new Path();
            invalidate();
        });
        visibilityListener = invalidate -> Schedulers.androidUIThread().execute(() -> {
            if (!visibilityProperty.get()) {
                cancelAllEvent();
            }
        });
        alphaListener = invalidate -> Schedulers.androidUIThread().execute(this::updateAlpha);

        post(() -> {
            notifyData();
            if (notifyListener == null || dataChangeListener == null || boundaryListener == null || visibilityListener == null) {
                return;
            }
            menu.editModeProperty().addListener(notifyListener);
            dataProperty.addListener(dataChangeListener);
            getData().addListener(notifyListener);
            menu.showViewBoundariesProperty().addListener(boundaryListener);
            updateAlpha();
            menu.hideAllViewsProperty().addListener(alphaListener);
            if (listener != null) {
                listener.onReady(this);
            }
        });
    }

    private void notifyData() {
        if (visibilityListener == null) {
            return;
        }
        ControlButtonData data = getData();

        setText(data.getText());
        refreshBaseInfo(data);
        post(() -> {
            refreshStyle(data);
            boundaryPath = new Path();
            invalidate();
        });
    }

    private void refreshBaseInfo(ControlButtonData data) {
        // Size
        int width;
        int height;
        if (data.getBaseInfo().getSizeType() == BaseInfoData.SizeType.ABSOLUTE) {
            width = ConvertUtils.dip2px(getContext(), data.getBaseInfo().getAbsoluteWidth());
            height = ConvertUtils.dip2px(getContext(), data.getBaseInfo().getAbsoluteHeight());
        } else {
            width = data.getBaseInfo().getPercentageWidth().getReference() == BaseInfoData.PercentageSize.Reference.SCREEN_WIDTH ?
                    (int) (screenWidth * (data.getBaseInfo().getPercentageWidth().getSize() / 1000f)) :
                    (int) (screenHeight * (data.getBaseInfo().getPercentageWidth().getSize() / 1000f));
            height = data.getBaseInfo().getPercentageHeight().getReference() == BaseInfoData.PercentageSize.Reference.SCREEN_WIDTH ?
                    (int) (screenWidth * (data.getBaseInfo().getPercentageHeight().getSize() / 1000f)) :
                    (int) (screenHeight * (data.getBaseInfo().getPercentageHeight().getSize() / 1000f));
        }
        ViewGroup.LayoutParams layoutParams = getLayoutParams();
        layoutParams.width = width;
        layoutParams.height = height;
        setLayoutParams(layoutParams);

        // Position
        post(() -> {
            int x;
            int y;
            x = Math.round((screenWidth - width) * (data.getBaseInfo().getXPosition() / 1000f));
            y = Math.round((screenHeight - height) * (data.getBaseInfo().getYPosition() / 1000f));
            setX(x);
            setY(y);
        });

        // Visibility
        visibilityProperty().unbind();
        if (ghost) {
            // 编辑参考组控件始终可见
            visibilityProperty().set(true);
        } else if (menu.isEditMode()) {
            visibilityProperty().bind(Bindings.createBooleanBinding(() -> menu.getViewGroup() != null && (menu.getViewGroup().getViewData().buttonList().stream().anyMatch(it -> it.getId().equals(getData().getId()))),
                    menu.editModeProperty(), menu.viewGroupProperty()));
        } else {
            visibilityProperty().bind(Bindings.createBooleanBinding(() -> isParentVisibility() && (data.getBaseInfo().getVisibilityType() == BaseInfoData.VisibilityType.ALWAYS ||
                            (data.getBaseInfo().getVisibilityType() == BaseInfoData.VisibilityType.IN_GAME && menu.getCursorMode() == FCLBridge.CursorDisabled) ||
                            (data.getBaseInfo().getVisibilityType() == BaseInfoData.VisibilityType.MENU && menu.getCursorMode() == FCLBridge.CursorEnabled)),
                    menu.cursorModeProperty(), parentVisibilityProperty()));
        }
        visibilityProperty().addListener(visibilityListener);
    }

    private GradientDrawable drawableNormal;
    private GradientDrawable drawablePressed;

    private void refreshStyle(ControlButtonData data) {
        drawableNormal = new GradientDrawable();
        drawableNormal.setCornerRadius(ConvertUtils.dip2px(getContext(), data.getStyle().getCornerRadius() / 10f));
        drawableNormal.setStroke(ConvertUtils.dip2px(getContext(), data.getStyle().getStrokeWidth() / 10f), data.getStyle().getStrokeColor());
        drawableNormal.setColor(data.getStyle().getFillColor());
        drawablePressed = new GradientDrawable();
        drawablePressed.setCornerRadius(ConvertUtils.dip2px(getContext(), data.getStyle().getCornerRadiusPressed() / 10f));
        drawablePressed.setStroke(ConvertUtils.dip2px(getContext(), data.getStyle().getStrokeWidthPressed() / 10f), data.getStyle().getStrokeColorPressed());
        drawablePressed.setColor(data.getStyle().getFillColorPressed());
        setGravity(Gravity.CENTER);
        setPadding(0, 0, 0, 0);
        setAllCaps(false);
        setTextSize(data.getStyle().getTextSize());
        setTextColor(data.getStyle().getTextColor());
        setBackground(drawableNormal);
    }

    private void setNormalStyle() {
        setTextSize(getData().getStyle().getTextSize());
        setTextColor(getData().getStyle().getTextColor());
        setBackground(drawableNormal);
    }

    private void setPressedStyle() {
        setTextSize(getData().getStyle().getTextSizePressed());
        setTextColor(getData().getStyle().getTextColorPressed());
        setBackground(drawablePressed);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (menu.isShowViewBoundaries() && !ghost) {
            boundaryPath.moveTo(0, 0);
            boundaryPath.lineTo(getWidth(), 0);
            boundaryPath.lineTo(getWidth(), getHeight());
            boundaryPath.lineTo(0, getHeight());
            boundaryPath.lineTo(0, 0);
            canvas.drawPath(boundaryPath, boundaryPaint);
        }
        if (selected && menu.isEditMode()) {
            // 选中框与按钮边缘保持间隔；手柄画在控件内角，命中区与视觉重合
            float gap = ConvertUtils.dip2px(getContext(), SELECT_GAP_DP);
            float visual = ConvertUtils.dip2px(getContext(), HANDLE_VISUAL_DP);
            canvas.drawRect(-gap, -gap, getWidth() + gap, getHeight() + gap, selectedPaint);
            canvas.drawRect(0, 0, visual, visual, handlePaint);
            canvas.drawRect(getWidth() - visual, getHeight() - visual, getWidth(), getHeight(), handlePaint);
        }
    }

    private float downX;
    private float downY;
    // 游戏模式点击判定的屏幕坐标起点：可移动按钮会跟随手指移动，本地坐标只能反映逐帧增量
    private float gestureDownRawX;
    private float gestureDownRawY;
    private boolean clickMovedOut;
    private float initialX;
    private float initialY;
    // 指针跟随：上一 MOVE 事件触点位置，用于计算逐帧视角增量
    private float lastLookX;
    private float lastLookY;
    private float positionX;
    private float positionY;
    private long downTime;
    private boolean pressEvent = false;
    private boolean longPress = false;
    private boolean longPressEvent = false;
    private boolean clickEvent = false;
    private int clickCount = 0;
    private long firstClickTime;
    private boolean doubleClickEvent = false;

    // 滑动链：swipePressed 为当前被链式按住的按钮（初始是自己，滑出释放后可能为 null），
    // swipeEngaged 标记出过界（抬起时不再触发单击/双击）
    private ControlButton swipePressed;
    private boolean swipeEngaged = false;

    // 编辑模式选中态与双角手柄缩放：手柄画在控件内角（命中区与视觉重合，仅手柄可缩放），选中框外扩间隔
    private static final float SELECT_GAP_DP = 4f;
    private static final float HANDLE_VISUAL_DP = 12f;
    private static final float HANDLE_TOUCH_DP = HANDLE_VISUAL_DP;
    private boolean selected = false;
    private boolean resizing = false;
    private boolean resizeFromTopLeft = false;
    private float resizeStartX;
    private float resizeStartY;
    private int resizeStartWidth;
    private int resizeStartHeight;
    // 缩放位移用屏幕坐标：拖左上手柄时 view 自身移动，view 坐标会形成正反馈抖动
    private float downRawX;
    private float downRawY;
    private final Paint selectedPaint = new Paint();
    private final Paint handlePaint = new Paint();

    private final Handler handler = new Handler();
    private final Runnable runnable = () -> handleLongPressEvent(!longPressEvent);

    private void deleteView() {
        if (menu != null) {
            menu.getViewManager().removeView(getData());
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // 参考组控件在编辑模式下同样可选中/拖动/编辑（改动写入其归属组）；
        // 游戏模式或跨组编辑关闭时仅作参照，不响应触摸
        if (ghost && !(menu.isEditMode() && menu.isCrossGroupEditEnabled())) {
            return true;
        }
        if (menu.isEditMode()) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    setPressedStyle();
                    downX = event.getX();
                    downY = event.getY();
                    positionX = getX();
                    positionY = getY();
                    downTime = System.currentTimeMillis();
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    // 按下点落在缩放手柄上：本次手势为缩放而非移动
                    resizeFromTopLeft = inTopLeftHandle(event.getX(), event.getY());
                    resizing = resizeFromTopLeft || inBottomRightHandle(event.getX(), event.getY());
                    if (resizing) {
                        resizeStartX = getX();
                        resizeStartY = getY();
                        resizeStartWidth = getWidth();
                        resizeStartHeight = getHeight();
                    }
                    menu.getViewManager().hideEditBar();
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (resizing) {
                        int minWidth = ConvertUtils.dip2px(getContext(), 5);
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        int newWidth;
                        int newHeight;
                        if (resizeFromTopLeft) {
                            // 左上手柄：右下角锚定
                            newWidth = Math.max(minWidth, resizeStartWidth - (int) dx);
                            newHeight = Math.max(minWidth, resizeStartHeight - (int) dy);
                            setX(resizeStartX + resizeStartWidth - newWidth);
                            setY(resizeStartY + resizeStartHeight - newHeight);
                        } else {
                            // 右下手柄：左上角锚定
                            newWidth = Math.max(minWidth, resizeStartWidth + (int) dx);
                            newHeight = Math.max(minWidth, resizeStartHeight + (int) dy);
                        }
                        ViewGroup.LayoutParams layoutParams = getLayoutParams();
                        layoutParams.width = newWidth;
                        layoutParams.height = newHeight;
                        setLayoutParams(layoutParams);
                    } else {
                        // 拖动基准与吸附解耦：期望位置每帧由手指屏幕坐标独立计算，
                        // 吸附修正不参与下一帧基准，避免"吸附→弹回"的位置抖动
                        float desiredX = positionX + (event.getRawX() - downRawX);
                        float desiredY = positionY + (event.getRawY() - downRawY);
                        float[] p = menu.getViewManager().snapPosition(this, desiredX, desiredY);
                        setX(p[0]);
                        setY(p[1]);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    menu.getTouchPad().removeLine(0);
                    menu.getTouchPad().removeLine(1);
                    setNormalStyle();
                    if (resizing) {
                        resizing = false;
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            // 缩放结束：把最终像素尺寸与位置写回数据（位置与视觉一致，避免刷新后跳变）
                            writeBackResizeSize();
                        } else {
                            // 手势中断：未写回数据，按数据恢复
                            notifyData();
                        }
                        menu.getViewManager().showEditBar(this);
                        break;
                    }
                    if (System.currentTimeMillis() - downTime <= 100
                            && Math.abs(event.getX() - downX) <= 10
                            && Math.abs(event.getY() - downY) <= 10) {
                        setX(positionX);
                        setY(positionY);
                        // 轻点切换选中：已选中（操作栏显示中）时取消选中，未选中时选中
                        if (selected) {
                            menu.getViewManager().clearSelection();
                        } else {
                            menu.getViewManager().selectView(this);
                        }
                    } else {
                        // 写回前记录撤销点：此刻数据仍是拖动前状态
                        menu.getViewManager().recordForUndo(getData());
                        getData().getBaseInfo().setXPosition(Math.round((1000 * getX()) / (screenWidth - getMeasuredWidth())));
                        getData().getBaseInfo().setYPosition(Math.round((1000 * getY()) / (screenHeight - getMeasuredHeight())));
                        menu.getViewManager().saveController();
                    }
                    menu.getViewManager().showEditBar(this);
                    break;
            }
        } else {
            if (menu.getTouchController() != null && getData().getEvent().isPointerFollow()) {
                menu.getTouchController().moveView(event);
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cursorMode = menu.getCursorMode();
                    setPressedStyle();
                    downX = event.getX();
                    downY = event.getY();
                    gestureDownRawX = event.getRawX();
                    gestureDownRawY = event.getRawY();
                    lastLookX = event.getX();
                    lastLookY = event.getY();
                    clickMovedOut = false;
                    setInitialPosition();
                    positionX = getX();
                    positionY = getY();
                    downTime = System.currentTimeMillis();
                    swipePressed = this;
                    swipeEngaged = false;
                    handlePressEvent(!pressEvent);
                    handler.postDelayed(runnable, 400);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (cursorMode != menu.getCursorMode()) {
                        cursorMode = menu.getCursorMode();
                        setInitialPosition();
                        lastLookX = event.getX();
                        lastLookY = event.getY();
                    }
                    // 滑动链与指针跟随/可移动并存：链式切换只改变按住的按钮，指针移动照常
                    if (getData().getEvent().isSwipable()) {
                        handleSwipeMove(event);
                    }
                    handleMoveEvent(event);
                    // 位移超过点击容差即不再算点击，同时撤掉长按计时，避免出现既非点击也非长按的死区
                    float clickToleranceX = TouchClickDetector.toleranceXPx(menu.getMenuSetting(), getContext());
                    float clickToleranceY = TouchClickDetector.toleranceYPx(menu.getMenuSetting(), getContext());
                    if ((Math.abs(event.getRawX() - gestureDownRawX) > clickToleranceX
                            || Math.abs(event.getRawY() - gestureDownRawY) > clickToleranceY)) {
                        clickMovedOut = true;
                        if (System.currentTimeMillis() - downTime < 400) {
                            handler.removeCallbacks(runnable);
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    menu.getInput().releaseLookOwner(getData().getId());
                    if (swipeEngaged) {
                        // 滑动链结束：释放链上被按住的按钮（滑回自己时是自己），不触发单击/双击
                        if (swipePressed != null) {
                            swipePressed.handleSwipeExit();
                            swipePressed = null;
                        }
                        setNormalStyle();
                        if (Objects.equals(menu.getInput().getPointerId(), getData().getId())) {
                            menu.getInput().setPointerId(null);
                        }
                        handler.removeCallbacks(runnable);
                        break;
                    }
                    swipePressed = null;
                    if (!getData().getEvent().getPressEvent().isAutoKeep() && !(getData().getEvent().getLongPressEvent().isAutoKeep() && longPressEvent)) {
                        setNormalStyle();
                    }
                    if (Objects.equals(menu.getInput().getPointerId(), getData().getId())) {
                        menu.getInput().setPointerId(null);
                    }
                    handler.removeCallbacks(runnable);
                    handleUpAfterPressEvent();
                    if (longPress) {
                        handleUpAfterLongPressEvent();
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && !clickMovedOut
                            && TouchClickDetector.isClick(menu.getMenuSetting(), getContext(),
                            System.currentTimeMillis() - downTime,
                            event.getRawX() - gestureDownRawX, event.getRawY() - gestureDownRawY)) {
                        handleClickEvent(!clickEvent);
                        clickCount++;
                        if (clickCount == 1) {
                            firstClickTime = System.currentTimeMillis();
                        }
                        if (clickCount == 2) {
                            if (System.currentTimeMillis() - firstClickTime < 400) {
                                handleDoubleEvent(!doubleClickEvent);
                                clickCount = 0;
                            } else {
                                clickCount = 1;
                                firstClickTime = System.currentTimeMillis();
                            }
                        }
                    }
                    break;
            }
        }
        return true;
    }

    private void setInitialPosition() {
        initialX = cursorMode == FCLBridge.CursorEnabled ? menu.getCursorX() : menu.getPointerX();
        initialY = cursorMode == FCLBridge.CursorEnabled ? menu.getCursorY() : menu.getPointerY();
    }

    /** 触点是否落在左上/右下缩放手柄的命中区域（区域覆盖控件内侧角） */
    private boolean inTopLeftHandle(float x, float y) {
        if (!selected) {
            return false;
        }
        int touch = ConvertUtils.dip2px(getContext(), HANDLE_TOUCH_DP);
        return x <= touch && y <= touch;
    }

    private boolean inBottomRightHandle(float x, float y) {
        if (!selected) {
            return false;
        }
        int touch = ConvertUtils.dip2px(getContext(), HANDLE_TOUCH_DP);
        return x >= getWidth() - touch && y >= getHeight() - touch;
    }

    /** 缩放结束：把最终像素尺寸与当前位置写回数据（百分比保持各自参考轴，[1,1000]；绝对为 dp），并刷新视图 */
    private void writeBackResizeSize() {
        // 写回前记录撤销点：此刻数据仍是缩放前状态
        menu.getViewManager().recordForUndo(getData());
        BaseInfoData baseInfo = getData().getBaseInfo();
        int width = getWidth();
        int height = getHeight();
        // 位置夹到屏内后与尺寸一起写回，保证刷新后视觉位置不变
        float x = Math.max(0, Math.min(screenWidth - width, getX()));
        float y = Math.max(0, Math.min(screenHeight - height, getY()));
        setX(x);
        setY(y);
        if (baseInfo.getSizeType() == BaseInfoData.SizeType.ABSOLUTE) {
            float density = getResources().getDisplayMetrics().density;
            baseInfo.setAbsoluteWidth(Math.max(5, Math.round(width / density)));
            baseInfo.setAbsoluteHeight(Math.max(5, Math.round(height / density)));
        } else {
            baseInfo.getPercentageWidth().setSize(pixelToPermille(width, baseInfo.getPercentageWidth().getReference()));
            baseInfo.getPercentageHeight().setSize(pixelToPermille(height, baseInfo.getPercentageHeight().getReference()));
        }
        baseInfo.setXPosition(Math.round((1000 * x) / (screenWidth - width)));
        baseInfo.setYPosition(Math.round((1000 * y) / (screenHeight - height)));
        notifyData();
        menu.getViewManager().saveController();
    }

    private int pixelToPermille(int pixel, BaseInfoData.PercentageSize.Reference reference) {
        int base = reference == BaseInfoData.PercentageSize.Reference.SCREEN_WIDTH ? screenWidth : screenHeight;
        return Math.max(1, Math.min(1000, Math.round(pixel * 1000f / base)));
    }

    private void cancelAllEvent() {
        menu.getInput().releaseLookOwner(getData().getId());
        handleUpAfterPressEvent();
        handleUpAfterLongPressEvent();
        cancelTickEvent(getData().getEvent().getPressEvent());
        cancelTickEvent(getData().getEvent().getLongPressEvent());
        cancelTickEvent(getData().getEvent().getClickEvent());
        cancelTickEvent(getData().getEvent().getDoubleClickEvent());
        setNormalStyle();
        pressEvent = false;
        longPress = false;
        longPressEvent = false;
        clickEvent = false;
        clickCount = 0;
        doubleClickEvent = false;
    }

    private void handleMoveEvent(MotionEvent event) {
        if (getData().getEvent().isPointerFollow()) {
            float deltaX = (event.getX() - downX) * (float) menu.getMenuSetting().getMouseSensitivity();
            float deltaY = (event.getY() - downY) * (float) menu.getMenuSetting().getMouseSensitivity();
            if (menu.getCursorMode() == FCLBridge.CursorEnabled) {
                float targetX = Math.max(0, Math.min(screenWidth, initialX + deltaX));
                float targetY = Math.max(0, Math.min(screenHeight, initialY + deltaY));
                menu.getInput().setPointerId(getData().getId());
                menu.getInput().setPointer(targetX, targetY, getData().getId());
            } else if (menu.getBridge() != null) {
                // 捕获态统一走相对增量流，与触控/陀螺仪等来源的增量叠加互不干扰
                float frameDX = event.getX() - lastLookX;
                float frameDY = event.getY() - lastLookY;
                lastLookX = event.getX();
                lastLookY = event.getY();
                // 非同时控制模式下先开始拖动的一方独占视角，被占用时丢弃增量；锚点已推进，不累积位移
                if (menu.getInput().acquireLookOwner(getData().getId())) {
                    double sensitivity = menu.getMenuSetting().getMouseSensitivity();
                    // 强制分辨率下游戏窗口与 windowScale 无关，增量按 1:1 下发，由 pushEventLookDelta 统一除拉伸系数
                    float scaleFactor = FCLBridge.FORCE_RESOLUTION ? 1f : (float) menu.getBridge().getScaleFactor();
                    FCLBridge.pushEventLookDelta((float) (frameDX * sensitivity * scaleFactor),
                            (float) (frameDY * sensitivity * scaleFactor));
                }
            }
        }
        if (getData().getEvent().isMovable()) {
            int deltaX = (int) (event.getX() - downX);
            int deltaY = (int) (event.getY() - downY);
            float targetX = Math.max(0, Math.min(screenWidth - getWidth(), getX() + deltaX));
            float targetY = Math.max(0, Math.min(screenHeight - getHeight(), getY() + deltaY));
            setX(targetX);
            setY(targetY);
        }
    }

    private void handlePressEvent(boolean enable) {
        pressEvent = enable;
        handleTickEvent(enable, getData().getEvent().getPressEvent(), 0);
    }

    /**
     * 滑动链移动：手指在当前按住的按钮内不动，滑出后释放它并按下命中的下一个联动按钮
     * （可滑回自己），悬空滑入任意联动按钮也会按下。
     */
    private void handleSwipeMove(MotionEvent event) {
        float parentX = getX() + event.getX();
        float parentY = getY() + event.getY();
        if (swipePressed != null
                && parentX >= swipePressed.getX() && parentX <= swipePressed.getX() + swipePressed.getWidth()
                && parentY >= swipePressed.getY() && parentY <= swipePressed.getY() + swipePressed.getHeight()) {
            return;
        }
        if (swipePressed == null) {
            // 悬空：滑入任一联动按钮时按下
            ControlButton next = menu.getViewManager().findSwipableButtonAt(parentX, parentY, null);
            if (next != null) {
                swipePressed = next;
                next.handleSwipeEnter();
            }
            return;
        }
        swipePressed.handleSwipeExit();
        handler.removeCallbacks(runnable);
        swipeEngaged = true;
        swipePressed = menu.getViewManager().findSwipableButtonAt(parentX, parentY, null);
        if (swipePressed != null) {
            swipePressed.handleSwipeEnter();
        }
    }

    /** 滑动链进入：触发按下保持事件与按压样式 */
    private void handleSwipeEnter() {
        handlePressEvent(true);
        setPressedStyle();
    }

    /** 滑动链退出：释放按下保持事件（含自动保持锁存）并复位状态、恢复样式 */
    private void handleSwipeExit() {
        handleUpAfterPressEvent();
        cancelTickEvent(getData().getEvent().getPressEvent());
        pressEvent = false;
        setNormalStyle();
    }

    private void handleUpAfterPressEvent() {
        handleUpEvent(getData().getEvent().getPressEvent());
    }

    private void handleLongPressEvent(boolean enable) {
        longPress = true;
        longPressEvent = enable;
        handleTickEvent(enable, getData().getEvent().getLongPressEvent(), 1);
    }

    private void handleUpAfterLongPressEvent() {
        longPress = false;
        handleUpEvent(getData().getEvent().getLongPressEvent());
    }

    private void handleClickEvent(boolean enable) {
        clickEvent = enable;
        handleTickEvent(enable, getData().getEvent().getClickEvent(), 2);
    }

    private void handleDoubleEvent(boolean enable) {
        doubleClickEvent = enable;
        handleTickEvent(enable, getData().getEvent().getDoubleClickEvent(), 3);
    }

    private void handleUpEvent(ButtonEventData.Event event) {
        if (!event.isAutoKeep()) {
            if (event.isAutoClick()) {
                handleAutoClick(event, false);
            } else {
                handleKeyEvent(event, false);
            }
        }
    }

    private boolean keycodeOutputting = false;

    private void handleKeyEvent(ButtonEventData.Event event, boolean press) {
        if (!press && !keycodeOutputting) {
            return;
        }
        if (event.outputKeycodesList().isEmpty()) {
            return;
        }
        for (int keycode : event.outputKeycodesList()) {
            keycodeOutputting = press;
            menu.getInput().sendKeyEvent(keycode, press);
        }
    }

    private boolean autoClick = false;
    private ButtonEventData.Event autoClickEvent;
    private final Handler autoClickHandler = new Handler();
    private final Runnable autoClickRunnable = new Runnable() {
        @Override
        public void run() {
            final ButtonEventData.Event event = autoClickEvent;
            handleKeyEvent(event, true);
            handleKeyEvent(event, false);
            if (autoClick) {
                autoClickHandler.postDelayed(autoClickRunnable, 20);
            }
        }
    };

    private void handleAutoClick(ButtonEventData.Event event, boolean enable) {
        autoClick = enable;
        if (enable) {
            autoClickEvent = event;
            autoClickHandler.post(autoClickRunnable);
        }
    }

    private void cancelTickEvent(ButtonEventData.Event event) {
        if (event.isAutoKeep()) {
            if (event.isAutoClick()) {
                handleAutoClick(event, false);
            } else {
                handleKeyEvent(event, false);
            }
        }
    }

    /**
     * Handle event
     *
     * @param enable    true is start event, false is end event
     * @param event     event data
     * @param eventType 0 is press, 1 is long press, 2 is click, 3 is double click
     */
    private void handleTickEvent(boolean enable, ButtonEventData.Event event, int eventType) {
        if (event.isAutoKeep()) {
            if (event.isAutoClick()) {
                handleAutoClick(event, enable);
            } else {
                handleKeyEvent(event, enable);
            }
            if (enable) {
                setPressedStyle();
            } else {
                setNormalStyle();
            }
        } else {
            switch (eventType) {
                case 0:
                case 1:
                    if (event.isAutoClick()) {
                        handleAutoClick(event, true);
                    } else {
                        handleKeyEvent(event, true);
                    }
                    break;
                case 2:
                case 3:
                    handleKeyEvent(event, true);
                    handleKeyEvent(event, false);
                    break;
            }
        }

        if (event.isOpenMenu()) {
            ((DrawerLayout) menu.getLayout()).openDrawer(GravityCompat.START, true);
            ((DrawerLayout) menu.getLayout()).openDrawer(GravityCompat.END, true);
        }
        if (event.isSwitchTouchMode()) {
            menu.getMenuSetting().setGestureMode(menu.getMenuSetting().getGestureMode() == GestureMode.BUILD ? GestureMode.FIGHT : GestureMode.BUILD);
            Toast.makeText(getContext(), getContext().getString(R.string.menu_settings_gesture_current,
                    menu.getMenuSetting().getGestureMode() == GestureMode.BUILD ?
                            getContext().getString(R.string.menu_settings_gesture_mode_build) :
                            getContext().getString(R.string.menu_settings_gesture_mode_fight)), Toast.LENGTH_SHORT).show();
        }
        if (event.isSwitchMouseMode()) {
            menu.getMenuSetting().setMouseMoveMode(menu.getMenuSetting().getMouseMoveMode() == MouseMoveMode.CLICK ? MouseMoveMode.SLIDE : MouseMoveMode.CLICK);
            Toast.makeText(getContext(), getContext().getString(R.string.menu_settings_gesture_current,
                    menu.getMenuSetting().getMouseMoveMode() == MouseMoveMode.CLICK ?
                            getContext().getString(R.string.menu_settings_mouse_mode_click) :
                            getContext().getString(R.string.menu_settings_mouse_mode_slide)), Toast.LENGTH_SHORT).show();

        }
        if (event.isInput()) {
            menu.getTouchCharInput().switchKeyboardState();
        }
        if (event.isQuickInput()) {
            menu.openQuickInput();
        }
        if (StringUtils.isNotBlank(event.getOutputText())) {
            GameTextSender.send(menu, event.getOutputText());
        }
        for (String bind : event.bindViewGroupList()) {
            // 绑定格式：groupId（按下切换显隐）或 groupId:show / groupId:hide（按下强制为指定状态）
            String groupId = bind;
            String mode = "";
            int separator = bind.indexOf(':');
            if (separator >= 0) {
                groupId = bind.substring(0, separator);
                mode = bind.substring(separator + 1);
            }
            final String targetGroupId = groupId;
            ControlViewGroup viewGroup = menu.getController().viewGroups().stream()
                    .filter(it -> it.getId().equals(targetGroupId))
                    .findFirst().orElse(null);
            if (viewGroup == null) {
                continue;
            }
            switch (mode) {
                case "show":
                    menu.getViewManager().setViewGroupVisibility(viewGroup, true);
                    break;
                case "hide":
                    menu.getViewManager().setViewGroupVisibility(viewGroup, false);
                    break;
                default:
                    menu.getViewManager().switchViewGroupVisibility(viewGroup);
                    break;
            }
        }
    }

    public final BooleanProperty visibilityProperty() {
        if (visibilityProperty == null) {
            visibilityProperty = new BooleanPropertyBase() {

                public void invalidated() {
                    Schedulers.androidUIThread().execute(() -> {
                        boolean visible = get();
                        setVisibility(visible ? VISIBLE : GONE);
                    });
                }

                public Object getBean() {
                    return this;
                }

                public String getName() {
                    return "visibility";
                }
            };
        }

        return visibilityProperty;
    }

    @Override
    public CustomControl.ViewType getType() {
        return CustomControl.ViewType.CONTROL_BUTTON;
    }

    @Override
    public String getViewId() {
        return getData().getId();
    }

    @Override
    public void switchParentVisibility() {
        setParentVisibility(!isParentVisibility());
    }

    @Override
    public void removeListener() {
        menu.editModeProperty().removeListener(notifyListener);
        dataProperty.removeListener(dataChangeListener);
        getData().removeListener(notifyListener);
        menu.showViewBoundariesProperty().removeListener(boundaryListener);
        visibilityProperty().removeListener(visibilityListener);
        menu.hideAllViewsProperty().removeListener(alphaListener);
        notifyListener = null;
        dataChangeListener = null;
        boundaryListener = null;
        visibilityListener = null;
        alphaListener = null;
    }
}
