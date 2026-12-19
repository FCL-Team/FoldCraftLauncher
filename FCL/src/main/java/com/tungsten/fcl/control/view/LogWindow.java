package com.tungsten.fcl.control.view;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

import com.tungsten.fcl.R;
import com.tungsten.fcllibrary.component.view.FCLTextView;

import java.util.ArrayDeque;
import java.util.Deque;

public class LogWindow extends ScrollView {

    private static final long FLUSH_INTERVAL_MS = 50;
    private static final int MAX_LINES = 100;
    private static final int MAX_CHARS = 64 * 1024;

    private final boolean autoTint;
    private FCLTextView textView;
    private int lineCount;
    private volatile boolean visible;

    // 日志入队后由 UI 线程合并刷新，避免高频日志卡顿
    private final Deque<String> pending = new ArrayDeque<>();
    private final Object pendingLock = new Object();
    private int pendingChars;
    private boolean flushScheduled;

    private final Runnable flushRunnable = this::flushPending;

    public LogWindow(Context context) {
        super(context);
        autoTint = false;
        init(context);
    }

    public LogWindow(Context context, AttributeSet attrs) {
        super(context, attrs);
        try (TypedArray typedArray = context.obtainStyledAttributes(attrs, R.styleable.LogWindow)) {
            autoTint = typedArray.getBoolean(R.styleable.LogWindow_auto_log_tint, false);
        }
        init(context);
    }

    public LogWindow(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        try (TypedArray typedArray = context.obtainStyledAttributes(attrs, R.styleable.LogWindow)) {
            autoTint = typedArray.getBoolean(R.styleable.LogWindow_auto_log_tint, false);
        }
        init(context);
    }

    private void init(Context context) {
        this.textView = new FCLTextView(context);
        textView.setAutoTint(autoTint);
        textView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(textView);
        textView.setTextColor(Color.BLACK);
        textView.setTextSize(15);
        textView.setLineSpacing(0, 1f);
        textView.setEllipsize(null);
        visible = getVisibility() == VISIBLE;
    }

    public final void setVisibility(boolean visibility) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post(() -> setVisibility(visibility));
            return;
        }
        visible = visibility;
        super.setVisibility(visibility ? VISIBLE : GONE);
        if (!visibility) {
            cleanLog();
        }
    }

    public void appendLog(String str) {
        if (!visible || str == null || str.isEmpty()) {
            return;
        }
        if (str.length() > MAX_CHARS) {
            str = str.substring(str.length() - MAX_CHARS);
        }
        boolean schedule = false;
        synchronized (pendingLock) {
            pending.addLast(str);
            pendingChars += str.length();
            while (pendingChars > MAX_CHARS && pending.size() > 1) {
                pendingChars -= pending.removeFirst().length();
            }
            if (!flushScheduled) {
                flushScheduled = true;
                schedule = true;
            }
        }
        if (schedule) {
            postDelayed(flushRunnable, FLUSH_INTERVAL_MS);
        }
    }

    private void flushPending() {
        String chunk;
        synchronized (pendingLock) {
            flushScheduled = false;
            if (!visible || pending.isEmpty()) {
                pending.clear();
                pendingChars = 0;
                return;
            }
            StringBuilder builder = new StringBuilder(pendingChars);
            while (!pending.isEmpty()) {
                builder.append(pending.removeFirst());
            }
            pendingChars = 0;
            chunk = builder.toString();
        }

        int newLines = countNewlines(chunk);
        if (lineCount + newLines <= MAX_LINES && textView.length() + chunk.length() <= MAX_CHARS) {
            textView.append(chunk);
            lineCount += newLines;
        } else {
            String tail = trimTail(textView.getText().toString() + chunk);
            textView.setText(tail);
            lineCount = countNewlines(tail);
        }
        fullScroll(View.FOCUS_DOWN);
    }

    public void cleanLog() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post(this::cleanLog);
            return;
        }
        textView.setText("");
        lineCount = 0;
        synchronized (pendingLock) {
            pending.clear();
            pendingChars = 0;
        }
    }

    private static int countNewlines(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    // 截取末尾不超过 MAX_LINES 行且不超过 MAX_CHARS 字符的内容
    private static String trimTail(String text) {
        int start = Math.max(0, text.length() - MAX_CHARS);
        int newlines = 0;
        for (int i = text.length() - 1; i >= start; i--) {
            if (text.charAt(i) == '\n' && ++newlines >= MAX_LINES) {
                start = i + 1;
                break;
            }
        }
        return start == 0 ? text : text.substring(start);
    }
}
