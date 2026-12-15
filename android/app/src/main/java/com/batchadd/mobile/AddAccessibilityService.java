package com.batchadd.mobile;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AddAccessibilityService extends AccessibilityService {
    private static final long TOAST_KEEP_MS = 9000L;

    private static final String[] RISK_KEYWORDS = {
            "操作频繁", "添加频繁", "添加过于频繁", "操作过于频繁", "请求太频繁",
            "请求频繁", "发送频繁", "发送太频繁", "过于频繁", "消息发送太频繁",
            "安全验证", "滑块验证", "人机验证", "请完成验证", "访问受限", "账号异常",
            "账户异常", "封禁", "冻结", "验证码", "今日添加", "添加次数已达上限"
    };

    private static final String[] ADD_BUTTON_LABELS = {"加为好友", "添加好友", "加好友"};
    private static final String[] CONFIRM_LABELS = {"发送", "确定", "确认"};
    private static final String[] CANCEL_LABELS = {"取消"};
    private static final String[] NOW_FRIEND_MARKERS = {"发消息", "音视频通话", "语音通话", "视频通话"};
    private static final String[] PENDING_APPLY_MARKERS = {
            "等待验证", "已申请添加", "已发送申请", "申请中", "已提交好友申请"
    };
    private static final String[] SUCCESS_MARKERS = {
            "成功发送好友申请", "已提交好友申请", "已发送好友申请", "申请已提交",
            "已申请添加", "发送好友申请", "已发送申请", "好友申请已发送", "添加成功", "等待验证"
    };
    private static final String[] FAILED_MARKERS = {
            "添加失败", "请求错误", "请稍后重试", "好友数量已达上限", "无法添加",
            "存在异常", "忽略了你的好友请求"
    };
    private static final String[] PENDING_OLD_MARKERS = {
            "请求已提交过", "已申请过", "已经申请"
    };

    private static volatile AddAccessibilityService instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object pauseLock = new Object();
    private final Object toastLock = new Object();
    private final ArrayDeque<ToastRecord> recentToasts = new ArrayDeque<>();

    private volatile boolean running = false;
    private volatile boolean paused = false;
    private volatile boolean pauseRequested = false;
    private volatile boolean stopRequested = false;
    private volatile long totalPausedMs = 0L;

    private Thread workerThread;
    private WindowManager windowManager;
    private LinearLayout overlayView;
    private TextView overlayHint;
    private TextView overlayPause;
    private TextView overlayStop;
    private int screenWidth = 1080;
    private int screenHeight = 2400;
    private volatile boolean waitingForVerification = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        BatChatTarget.refresh(this);
        updateScreenSize();
        AutomationBus.setState(AutomationBus.IDLE, "无障碍服务已开启");
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        mainHandler.post(this::removeOverlay);
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            return;
        }
        CharSequence className = event.getClassName();
        if (className != null && className.toString().contains("Notification")) {
            return;
        }
        List<CharSequence> texts = event.getText();
        if (texts == null || texts.isEmpty()) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        for (CharSequence text : texts) {
            if (text != null && text.length() > 0) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(text);
            }
        }
        String value = builder.toString().trim();
        if (value.isEmpty()) {
            return;
        }
        synchronized (toastLock) {
            recentToasts.addLast(new ToastRecord(value, SystemClock.elapsedRealtime()));
            pruneToastsLocked();
        }
        if (value.contains("好友") || value.contains("添加") || value.contains("频繁")) {
            AutomationBus.log("系统提示：" + value);
        }
    }

    public static boolean isConnected() {
        return instance != null;
    }

    public static boolean startBatch(Context context) {
        AddAccessibilityService service = instance;
        return service != null && service.startBatchInternal(context);
    }

    public static void togglePause() {
        AddAccessibilityService service = instance;
        if (service != null) {
            service.togglePauseInternal();
        }
    }

    public static void requestStop() {
        AddAccessibilityService service = instance;
        if (service != null) {
            service.stopInternal();
        }
    }

    private boolean startBatchInternal(Context context) {
        if (running) {
            return false;
        }
        BatChatTarget.refresh(context);
        List<TaskStore.Task> tasks = TaskStore.loadTasks(context);
        TaskStore.normalizeStaleProcessing(tasks);
        TaskStore.saveTasks(context, tasks);

        int pendingCount = 0;
        for (TaskStore.Task task : tasks) {
            if (TaskStore.PENDING.equals(task.status)) {
                pendingCount++;
            }
        }
        if (pendingCount == 0) {
            return false;
        }

        TaskStore.Settings settings = TaskStore.loadSettings(context);
        clearToasts();
        running = true;
        paused = false;
        pauseRequested = false;
        stopRequested = false;
        totalPausedMs = 0L;

        AutomationBus.resetForRun(pendingCount);
        AutomationBus.log("开始运行：待处理 " + pendingCount + " 个，间隔 " + settings.interval + " 秒"
                + (settings.dryRun ? "，演练模式" : ""));
        mainHandler.post(this::showOverlay);

        Context appContext = context.getApplicationContext();
        workerThread = new Thread(() -> runBatch(appContext, tasks, settings), "batchadd-worker");
        workerThread.start();
        return true;
    }

    private void togglePauseInternal() {
        if (!running) {
            return;
        }
        if (paused || pauseRequested) {
            resumeInternal();
        } else {
            pauseRequested = true;
            AutomationBus.setState(AutomationBus.PAUSING, "当前号码完成后暂停");
            AutomationBus.log("已请求暂停：当前号码完成后暂停");
            updateOverlayPauseLabel();
        }
    }

    private void resumeInternal() {
        if (!running) {
            return;
        }
        synchronized (pauseLock) {
            paused = false;
            pauseRequested = false;
            pauseLock.notifyAll();
        }
        AutomationBus.setCountdown("");
        AutomationBus.setState(AutomationBus.RUNNING, "继续运行…");
        AutomationBus.log("已继续运行");
        updateOverlayPauseLabel();
    }

    private void stopInternal() {
        if (!running || stopRequested) {
            return;
        }
        stopRequested = true;
        synchronized (pauseLock) {
            pauseLock.notifyAll();
        }
        AutomationBus.setState(AutomationBus.STOPPING, "正在停止…");
        AutomationBus.log("正在停止…");
    }

    private void runBatch(Context context, List<TaskStore.Task> tasks, TaskStore.Settings settings) {
        int total = 0;
        for (TaskStore.Task task : tasks) {
            if (TaskStore.PENDING.equals(task.status)) {
                total++;
            }
        }
        int processed = 0;
        int consecutiveFailures = 0;
        boolean started = false;
        try {
            sleepInterruptible(900);
            prepareHome();
            started = true;

            while (!stopRequested) {
                if (!waitAtTaskBoundaryIfPaused()) {
                    break;
                }
                int index = nextPendingIndex(tasks);
                if (index < 0) {
                    break;
                }
                TaskStore.Task task = tasks.get(index);
                task.status = TaskStore.PROCESSING;
                task.detail = "";
                task.time = "";
                saveAndPublish(context, tasks, false);
                AutomationBus.setStep("正在处理 " + task.id + " …");

                try {
                    Outcome outcome = processTask(task.id, settings);
                    task.status = outcome.status;
                    task.detail = outcome.detail;
                    task.time = TaskStore.nowTime();
                    saveAndPublish(context, tasks, true);
                    String suffix = outcome.detail.isEmpty() ? "" : "（" + outcome.detail + "）";
                    AutomationBus.log(task.id + " → " + outcome.status + suffix);
                    processed++;
                    AutomationBus.setProgress(processed, total);
                    consecutiveFailures = 0;
                } catch (CancelledException exc) {
                    task.status = TaskStore.PENDING;
                    task.detail = "已手动停止";
                    task.time = "";
                    saveAndPublish(context, tasks, true);
                    AutomationBus.log("已停止：" + task.id + " 保留为待处理");
                    break;
                } catch (Exception exc) {
                    task.status = TaskStore.FAILED;
                    task.detail = safeMessage(exc);
                    task.time = TaskStore.nowTime();
                    saveAndPublish(context, tasks, true);
                    AutomationBus.log(task.id + " → 失败：" + safeMessage(exc));
                    processed++;
                    AutomationBus.setProgress(processed, total);
                    consecutiveFailures++;
                    try {
                        prepareHome();
                    } catch (Exception ignored) {
                    }
                    if (consecutiveFailures >= 2) {
                        paused = true;
                        pauseRequested = false;
                        AutomationBus.setState(AutomationBus.PAUSED, "连续失败，已暂停，请检查手机状态");
                        AutomationBus.log("连续失败，已暂停");
                        updateOverlayPauseLabel();
                    }
                }

                if (nextPendingIndex(tasks) < 0) {
                    break;
                }
                if (!waitInterval(settings.interval)) {
                    break;
                }
            }

            if (stopRequested) {
                AutomationBus.log("运行已停止");
            } else {
                AutomationBus.log("运行结束：共处理 " + processed + " 个");
            }
        } catch (CancelledException exc) {
            AutomationBus.log("运行已停止");
        } catch (Exception exc) {
            AutomationBus.log((started ? "运行中断：" : "无法开始：") + safeMessage(exc));
            if (!started) {
                AutomationBus.setState(AutomationBus.IDLE, safeMessage(exc));
            } else {
                AutomationBus.setState(AutomationBus.IDLE, "运行中断，请查看日志");
            }
        } finally {
            running = false;
            paused = false;
            pauseRequested = false;
            waitingForVerification = false;
            synchronized (pauseLock) {
                pauseLock.notifyAll();
            }
            TaskStore.saveTasks(context, tasks);
            AutomationBus.bumpTaskRevision(false);
            AutomationBus.setCountdown("");
            AutomationBus.setProgress(processed, total);
            if (stopRequested) {
                AutomationBus.setState(AutomationBus.IDLE, "已停止");
            } else if (started) {
                AutomationBus.setState(AutomationBus.IDLE, "运行完成");
            }
            mainHandler.post(this::removeOverlay);
        }
    }

    private void saveAndPublish(Context context, List<TaskStore.Task> tasks, boolean outcomeChanged) {
        TaskStore.saveTasks(context, tasks);
        AutomationBus.bumpTaskRevision(outcomeChanged);
    }

    private int nextPendingIndex(List<TaskStore.Task> tasks) {
        for (int i = 0; i < tasks.size(); i++) {
            if (TaskStore.PENDING.equals(tasks.get(i).status)) {
                return i;
            }
        }
        return -1;
    }

    private boolean waitAtTaskBoundaryIfPaused() throws CancelledException {
        if (stopRequested) {
            return false;
        }
        if (!paused && !pauseRequested) {
            return true;
        }
        if (!paused) {
            paused = true;
            pauseRequested = false;
            AutomationBus.setState(AutomationBus.PAUSED, "已暂停");
            AutomationBus.log("已暂停");
            updateOverlayPauseLabel();
        }
        synchronized (pauseLock) {
            while (paused && !stopRequested) {
                try {
                    pauseLock.wait(150);
                } catch (InterruptedException exc) {
                    Thread.currentThread().interrupt();
                    throw new CancelledException();
                }
            }
        }
        if (stopRequested) {
            return false;
        }
        AutomationBus.setState(AutomationBus.RUNNING, "继续运行…");
        updateOverlayPauseLabel();
        return true;
    }

    private boolean waitInterval(int seconds) throws CancelledException {
        long remaining = seconds * 1000L;
        long lastShown = -1;
        while (remaining > 0 && !stopRequested) {
            if (paused || pauseRequested) {
                if (!paused) {
                    paused = true;
                    pauseRequested = false;
                    AutomationBus.setState(AutomationBus.PAUSED, "已暂停（等待间隔）");
                    AutomationBus.log("已暂停");
                    updateOverlayPauseLabel();
                }
                synchronized (pauseLock) {
                    while (paused && !stopRequested) {
                        try {
                            pauseLock.wait(150);
                        } catch (InterruptedException exc) {
                            Thread.currentThread().interrupt();
                            throw new CancelledException();
                        }
                    }
                }
                if (stopRequested) {
                    break;
                }
                AutomationBus.setState(AutomationBus.RUNNING, "继续运行…");
                AutomationBus.log("已继续运行");
                updateOverlayPauseLabel();
            }

            long shown = (remaining + 999) / 1000;
            if (shown != lastShown) {
                AutomationBus.setCountdown("等待间隔：" + shown + " 秒");
                AutomationBus.setStep("等待间隔：" + shown + " 秒后处理下一个号码");
                lastShown = shown;
            }
            long start = SystemClock.elapsedRealtime();
            sleepInterruptible(100);
            remaining -= Math.max(1, SystemClock.elapsedRealtime() - start);
        }
        AutomationBus.setCountdown("");
        return !stopRequested;
    }

    private void sleepInterruptible(long millis) throws CancelledException {
        long end = SystemClock.elapsedRealtime() + millis;
        while (SystemClock.elapsedRealtime() < end) {
            if (stopRequested) {
                throw new CancelledException();
            }
            try {
                Thread.sleep(Math.min(80L, Math.max(1L, end - SystemClock.elapsedRealtime())));
            } catch (InterruptedException exc) {
                Thread.currentThread().interrupt();
                throw new CancelledException();
            }
        }
        if (stopRequested) {
            throw new CancelledException();
        }
    }

    // --------------------------------------------------------------- core flow

    private Outcome processTask(String batId, TaskStore.Settings settings) throws Exception {
        clearToasts();
        prepareHome();
        Outcome notFound = openSearchAndOpenProfile(batId);
        if (notFound != null) {
            prepareHome();
            return notFound;
        }
        sleepInterruptible(850);

        ProfileState profile = waitForProfile(6000);
        if (profile.kind.equals("friend")) {
            prepareHome();
            return new Outcome(TaskStore.ALREADY_FRIEND, "对方已是好友，无需重复添加");
        }
        if (profile.kind.equals("pending")) {
            prepareHome();
            return new Outcome(TaskStore.ALREADY_PENDING, "资料页显示：" + profile.detail);
        }
        if (!profile.kind.equals("stranger") || profile.addButton == null) {
            prepareHome();
            throw new AutomationException("资料页未识别到“加为好友”按钮");
        }

        AutomationBus.setStep("发送好友申请 " + batId);
        clickNode(profile.addButton);
        sleepInterruptible(850);

        Outcome directToast = outcomeFromToasts(false);
        if (directToast != null) {
            prepareHome();
            return directToast;
        }

        VerifyPage verify = waitForVerifyPage(3800);
        if (verify == null) {
            Outcome toastAgain = outcomeFromToasts(false);
            if (toastAgain != null) {
                prepareHome();
                return toastAgain;
            }
            prepareHome();
            throw new AutomationException("未识别到加好友验证页面");
        }

        String message = settings.message == null ? "" : settings.message.trim();
        if (!message.isEmpty()) {
            if (verify.input == null || !fillInput(verify.input, message)) {
                throw new AutomationException("无法填写验证消息");
            }
            sleepInterruptible(250);
            VerifyPage refreshed = findVerifyPage();
            if (refreshed != null) {
                verify = refreshed;
            }
        }

        if (settings.dryRun) {
            if (verify.cancel != null) {
                clickNode(verify.cancel);
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK);
            }
            sleepInterruptible(500);
            prepareHome();
            return new Outcome(TaskStore.SKIPPED, "演练完成：已到验证页面，未真正发送");
        }

        clearToasts();
        clickNode(verify.confirm);
        sleepInterruptible(850);
        Outcome after = waitPostSendOutcome(4500);
        if (after != null) {
            prepareHome();
            return after;
        }

        performGlobalAction(GLOBAL_ACTION_BACK);
        sleepInterruptible(750);
        ProfileState afterPage = waitForProfile(3000);
        prepareHome();
        if (afterPage.kind.equals("pending")) {
            return new Outcome(TaskStore.SUCCESS, "申请已发送（" + afterPage.detail + "）");
        }
        if (afterPage.kind.equals("friend")) {
            return new Outcome(TaskStore.ALREADY_FRIEND, "对方已是好友");
        }
        throw new AutomationException("已点击发送，但未识别到申请结果");
    }

    private Outcome openSearchAndOpenProfile(String batId) throws Exception {
        tapRatio(0.917, 0.075);
        sleepInterruptible(420);

        AccessibilityNodeInfo menuItem = findButton(allNodes(), "加好友/群");
        if (menuItem != null) {
            clickNode(menuItem);
        } else {
            tapRatio(0.824, 0.1375);
        }
        sleepInterruptible(950);

        tapRatio(0.463, 0.152);
        sleepInterruptible(680);

        AccessibilityNodeInfo input = waitForNodeByShortId("inputView", 3500, true);
        if (input == null) {
            tapRatio(0.463, 0.152);
            sleepInterruptible(650);
            input = waitForNodeByShortId("inputView", 3000, true);
        }
        if (input == null) {
            throw new AutomationException("搜索页面无响应");
        }

        if (!fillInput(input, batId)) {
            tapBounds(input);
            sleepInterruptible(260);
            input = waitForNodeByShortId("inputView", 1800, true);
            if (input == null || !fillInput(input, batId)) {
                throw new AutomationException("无法输入蝙蝠 ID");
            }
        }
        sleepInterruptible(220);
        submitSearch(input, batId);

        long deadline = activeNow() + 8500;
        long tabsEmptySince = 0;
        long lastEnterAt = activeNow();
        int enterRetries = 0;

        while (activeNow() < deadline) {
            checkCancelled();
            List<AccessibilityNodeInfo> nodes = allNodes();
            if (nodes.isEmpty()) {
                sleepInterruptible(220);
                continue;
            }
            checkRisk(nodes);
            nodes = allNodes();
            if (nodes.isEmpty()) {
                sleepInterruptible(220);
                continue;
            }

            List<AccessibilityNodeInfo> nickNodes = findVisibleById(nodes, "tvNickName");
            for (AccessibilityNodeInfo nick : nickNodes) {
                String digits = digitsOnly(textOf(nick));
                if (batId.equals(digits)) {
                    tapBounds(nick);
                    return null;
                }
            }

            AccessibilityNodeInfo noData = findFirstVisibleById(nodes, "tvNoData");
            if (noData != null) {
                String value = compact(textOf(noData));
                if (value.contains("没有找到") || value.contains("不存在") || value.contains("暂无") || value.contains("关闭")) {
                    return new Outcome(TaskStore.NOT_FOUND, "未找到该 ID（用户不存在或已关闭搜索）");
                }
            }

            boolean hasTabs = !findVisibleById(nodes, "tv_tab_title").isEmpty();
            if (hasTabs) {
                if (!nickNodes.isEmpty()) {
                    return new Outcome(TaskStore.NOT_FOUND, "搜索结果中无精确匹配 ID");
                }
                long now = activeNow();
                if (tabsEmptySince == 0) {
                    tabsEmptySince = now;
                } else if (now - tabsEmptySince > 1300) {
                    return new Outcome(TaskStore.NOT_FOUND, "未找到相关结果");
                }
            } else {
                tabsEmptySince = 0;
                long now = activeNow();
                if (now - lastEnterAt > 1700 && enterRetries < 2) {
                    AccessibilityNodeInfo inputNow = findFirstById("inputView");
                    if (inputNow != null) {
                        submitSearch(inputNow, batId);
                    }
                    enterRetries++;
                    lastEnterAt = now;
                }
            }
            sleepInterruptible(220);
        }
        throw new AutomationException("搜索页面无响应");
    }

    private ProfileState waitForProfile(long timeoutMs) throws Exception {
        long end = activeNow() + timeoutMs;
        long lastSwipe = 0;
        boolean loadingSeen = false;
        ProfileState last = new ProfileState("none", null, "");
        while (activeNow() < end) {
            checkCancelled();
            List<AccessibilityNodeInfo> nodes = allNodes();
            if (nodes.isEmpty()) {
                sleepInterruptible(250);
                continue;
            }
            checkRisk(nodes);
            nodes = allNodes();
            if (nodes.isEmpty()) {
                sleepInterruptible(250);
                continue;
            }
            last = inspectProfile(nodes);
            if (last.kind.equals("stranger") || last.kind.equals("friend") || last.kind.equals("pending")) {
                return last;
            }
            if (last.kind.equals("loading")) {
                loadingSeen = true;
            }
            long now = activeNow();
            if (now - lastSwipe > 2600 && (loadingSeen || now > end - (timeoutMs / 2))) {
                swipeUp();
                lastSwipe = now;
                sleepInterruptible(600);
            } else {
                sleepInterruptible(220);
            }
        }
        return last;
    }

    private ProfileState inspectProfile(List<AccessibilityNodeInfo> nodes) {
        AccessibilityNodeInfo addButton = findAddButton(nodes);
        if (addButton != null) {
            return new ProfileState("stranger", addButton, textOf(addButton));
        }
        String joined = joinedText(nodes);
        String compactJoined = compact(joined);

        boolean hasMessage = containsAny(compactJoined, NOW_FRIEND_MARKERS[0], NOW_FRIEND_MARKERS[0]);
        boolean hasCall = containsAny(compactJoined, NOW_FRIEND_MARKERS[1], NOW_FRIEND_MARKERS[2], NOW_FRIEND_MARKERS[3]);
        if (hasMessage && hasCall) {
            return new ProfileState("friend", null, "");
        }

        for (String marker : PENDING_APPLY_MARKERS) {
            if (compactJoined.contains(compact(marker))) {
                return new ProfileState("pending", null, marker);
            }
        }
        if (compactJoined.contains("加载中") || compactJoined.contains("正在加载")) {
            return new ProfileState("loading", null, "");
        }
        return new ProfileState("none", null, "");
    }

    private AccessibilityNodeInfo findAddButton(List<AccessibilityNodeInfo> nodes) {
        AccessibilityNodeInfo byId = findFirstVisibleById(nodes, "addFriend");
        if (byId != null) {
            return byId;
        }
        for (AccessibilityNodeInfo node : nodes) {
            if (!isVisible(node)) {
                continue;
            }
            String value = compact(textOf(node));
            if (value.contains("加好友/群")) {
                continue;
            }
            for (String label : ADD_BUTTON_LABELS) {
                if (value.equals(compact(label))) {
                    return node;
                }
            }
        }
        return null;
    }

    private VerifyPage waitForVerifyPage(long timeoutMs) throws Exception {
        long end = activeNow() + timeoutMs;
        while (activeNow() < end) {
            checkCancelled();
            Outcome toast = outcomeFromToasts(false);
            if (toast != null) {
                return null;
            }
            VerifyPage page = findVerifyPage();
            if (page != null) {
                return page;
            }
            sleepInterruptible(180);
        }
        return null;
    }

    private VerifyPage findVerifyPage() {
        List<AccessibilityNodeInfo> nodes = allNodes();
        if (nodes.isEmpty()) {
            return null;
        }
        checkRisk(nodes);
        nodes = allNodes();
        if (nodes.isEmpty()) {
            return null;
        }
        AccessibilityNodeInfo confirm = findFirstVisibleById(nodes, "btnSend");
        if (confirm == null) {
            confirm = findButton(nodes, CONFIRM_LABELS);
        }
        AccessibilityNodeInfo cancel = findButton(nodes, CANCEL_LABELS);
        AccessibilityNodeInfo input = findVerifyInput(nodes);
        String compactJoined = compact(joinedText(nodes));
        boolean hasVerifyText = compactJoined.contains("验证信息")
                || compactJoined.contains("验证消息")
                || compactJoined.contains("验证申请")
                || compactJoined.contains("加好友验证");
        if (confirm != null && (input != null || cancel != null || hasVerifyText)) {
            return new VerifyPage(input, confirm, cancel);
        }
        return null;
    }

    private AccessibilityNodeInfo findVerifyInput(List<AccessibilityNodeInfo> nodes) {
        AccessibilityNodeInfo first = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (!isVisible(node)) {
                continue;
            }
            CharSequence className = node.getClassName();
            if (className != null && className.toString().endsWith("EditText")) {
                if (node.isFocused()) {
                    return node;
                }
                if (first == null) {
                    first = node;
                }
            }
        }
        return first;
    }

    private Outcome waitPostSendOutcome(long timeoutMs) throws Exception {
        long end = activeNow() + timeoutMs;
        while (activeNow() < end) {
            checkCancelled();
            Outcome fromToast = outcomeFromToasts(false);
            if (fromToast != null) {
                return fromToast;
            }
            List<AccessibilityNodeInfo> nodes = allNodes();
            if (!nodes.isEmpty()) {
                checkRisk(nodes);
                nodes = allNodes();
                if (nodes.isEmpty()) {
                    sleepInterruptible(180);
                    continue;
                }
                String compactJoined = compact(joinedText(nodes));
                Outcome fromPage = outcomeFromStatusText(compactJoined, true);
                if (fromPage != null) {
                    return fromPage;
                }
            }
            sleepInterruptible(180);
        }
        return null;
    }

    private Outcome outcomeFromToasts(boolean beforeSend) {
        List<String> values = new ArrayList<>();
        synchronized (toastLock) {
            pruneToastsLocked();
            for (ToastRecord record : recentToasts) {
                values.add(record.text);
            }
        }
        for (String value : values) {
            Outcome outcome = outcomeFromText(value, beforeSend);
            if (outcome != null) {
                return outcome;
            }
        }
        return null;
    }

    private Outcome outcomeFromStatusText(String compactJoined, boolean postSend) {
        return outcomeFromText(compactJoined, postSend);
    }

    private Outcome outcomeFromText(String rawText, boolean postSend) {
        String text = compact(rawText);
        for (String keyword : RISK_KEYWORDS) {
            if (text.contains(compact(keyword))) {
                handleRisk(keyword);
                return null;
            }
        }
        if (text.contains("已经是朋友") || text.contains("已是好友") || text.contains("已经是好友")) {
            return new Outcome(TaskStore.ALREADY_FRIEND, "系统提示：" + rawText);
        }
        for (String marker : PENDING_OLD_MARKERS) {
            if (text.contains(compact(marker))) {
                return new Outcome(TaskStore.ALREADY_PENDING, "系统提示：" + rawText);
            }
        }
        for (String marker : FAILED_MARKERS) {
            if (text.contains(compact(marker))) {
                return new Outcome(TaskStore.FAILED, "系统提示：" + rawText);
            }
        }
        for (String marker : SUCCESS_MARKERS) {
            if (text.contains(compact(marker))) {
                return new Outcome(TaskStore.SUCCESS, "申请已发送（" + rawText + "）");
            }
        }
        return null;
    }

    private void recordToast(String text) {
        synchronized (toastLock) {
            recentToasts.addLast(new ToastRecord(text, SystemClock.elapsedRealtime()));
            pruneToastsLocked();
        }
    }

    private void clearToasts() {
        synchronized (toastLock) {
            recentToasts.clear();
        }
    }

    private void pruneToastsLocked() {
        long now = SystemClock.elapsedRealtime();
        while (!recentToasts.isEmpty() && now - recentToasts.peekFirst().at > TOAST_KEEP_MS) {
            recentToasts.removeFirst();
        }
    }

    // -------------------------------------------------------------- navigation

    private void prepareHome() throws Exception {
        for (int attempt = 0; attempt < 3; attempt++) {
            if (!hasBatChatWindow()) {
                if (isSystemLaunchPromptVisible()) {
                    waitForSystemLaunchPrompt();
                } else {
                    launchBatChat();
                    sleepInterruptible(700);
                    if (isSystemLaunchPromptVisible()) {
                        waitForSystemLaunchPrompt();
                    }
                }
            }
            for (int step = 0; step < 9; step++) {
                checkCancelled();
                if (!hasBatChatWindow()) {
                    break;
                }
                checkRiskOnScreen();
                if (dismissUpdatePopupIfNeeded()) {
                    sleepInterruptible(450);
                    continue;
                }
                if (isHome()) {
                    return;
                }
                performGlobalAction(GLOBAL_ACTION_BACK);
                sleepInterruptible(380);
            }
        }
        if (isHome()) {
            return;
        }
        if (isSystemLaunchPromptVisible()) {
            throw new AutomationException(
                    "系统正在等待确认是否允许打开蝙蝠聊天，请选择“始终允许”后重试");
        }
        throw new AutomationException("无法回到蝙蝠聊天首页，请确认已登录并保持解锁");
    }

    private boolean isSystemLaunchPromptVisible() {
        try {
            List<AccessibilityNodeInfo> roots = new ArrayList<>();
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) {
                roots.add(active);
            }
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null
                            || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                        continue;
                    }
                    AccessibilityNodeInfo root = window.getRoot();
                    if (root != null) {
                        roots.add(root);
                    }
                }
            }
            for (AccessibilityNodeInfo root : roots) {
                CharSequence pkgObj = root.getPackageName();
                String pkg = pkgObj == null ? "" : pkgObj.toString();
                if (BatChatTarget.isBatChatPackage(pkg) || getPackageName().equals(pkg)) {
                    continue;
                }
                List<AccessibilityNodeInfo> one = new ArrayList<>();
                one.add(root);
                String joined = compact(joinedText(collectNodes(one)));
                boolean isOpenPrompt = joined.contains("想要打开")
                        || joined.contains("启动应用")
                        || joined.contains("是否允许");
                boolean mentionsTarget = joined.contains("蝙蝠")
                        || joined.contains("batchat");
                boolean hasChoice = joined.contains("允许")
                        || joined.contains("拒绝");
                if (isOpenPrompt && mentionsTarget && hasChoice) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void waitForSystemLaunchPrompt() throws Exception {
        AutomationBus.setStep("请在系统弹窗中点击“始终允许”以打开蝙蝠聊天");
        AutomationBus.log("系统要求确认是否允许打开蝙蝠聊天，等待用户点击“始终允许”");
        long deadline = activeNow() + 20000;
        while (activeNow() < deadline) {
            checkCancelled();
            if (hasBatChatWindow()) {
                return;
            }
            if (!isSystemLaunchPromptVisible()) {
                sleepInterruptible(250);
                if (hasBatChatWindow()) {
                    return;
                }
                throw new AutomationException(
                        "未允许打开蝙蝠聊天，请在系统弹窗中选择“始终允许”后重试");
            }
            sleepInterruptible(250);
        }
        throw new AutomationException(
                "等待确认超时：请在系统弹窗中点击“始终允许”后重试");
    }

    private void checkRiskOnScreen() {
        List<AccessibilityNodeInfo> nodes = allNodes();
        if (!nodes.isEmpty()) {
            checkRisk(nodes);
        }
    }

    private long activeNow() {
        return SystemClock.elapsedRealtime() - totalPausedMs;
    }

    private boolean dismissUpdatePopupIfNeeded() {
        String compactJoined = compact(joinedText(allNodes()));
        if (compactJoined.contains("蝙蝠·发现新版本")
                || compactJoined.contains("发现新版本")
                || compactJoined.contains("v3.8.9更新")) {
            tapRatio(0.938, 0.389);
            return true;
        }
        return false;
    }

    private boolean isHome() {
        List<AccessibilityNodeInfo> nodes = allNodes();
        boolean hasTitle = false;
        boolean hasBar = false;
        for (AccessibilityNodeInfo node : nodes) {
            if (matchesId(node, "titleBar")) {
                hasBar = true;
            }
            if (matchesId(node, "tvTitle") && "聊天".equals(compact(textOf(node)))) {
                hasTitle = true;
            }
        }
        return hasTitle && hasBar;
    }

    private void launchBatChat() throws AutomationException {
        Intent intent = BatChatTarget.resolveLaunchIntent(this);
        if (intent == null) {
            throw new AutomationException("手机上未安装受支持的蝙蝠聊天");
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(intent);
        } catch (Exception exc) {
            throw new AutomationException("无法打开蝙蝠聊天，请手动打开后继续");
        }
    }

    // --------------------------------------------------------------- node utils

    private List<AccessibilityNodeInfo> allNodes() {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        Set<Integer> windowIds = new HashSet<>();
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null && isBatChatPackage(active)) {
            roots.add(active);
            windowIds.add(active.getWindowId());
        }
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null || window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) {
                        continue;
                    }
                    AccessibilityNodeInfo root = window.getRoot();
                    if (root != null && isBatChatPackage(root) && windowIds.add(root.getWindowId())) {
                        roots.add(root);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (roots.isEmpty()) {
            return new ArrayList<>();
        }
        return collectNodes(roots);
    }

    private List<AccessibilityNodeInfo> collectNodes(List<AccessibilityNodeInfo> roots) {
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>(roots);
        int guard = 0;
        while (!queue.isEmpty() && guard < 900) {
            AccessibilityNodeInfo node = queue.removeFirst();
            if (node == null) {
                continue;
            }
            result.add(node);
            guard++;
            int count = node.getChildCount();
            for (int i = 0; i < count && i < 120; i++) {
                try {
                    AccessibilityNodeInfo child = node.getChild(i);
                    if (child != null) {
                        queue.addLast(child);
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return result;
    }

    private boolean hasBatChatWindow() {
        return !allNodes().isEmpty();
    }

    private boolean isBatChatPackage(AccessibilityNodeInfo root) {
        CharSequence pkg = root.getPackageName();
        return BatChatTarget.isBatChatPackage(pkg);
    }

    private AccessibilityNodeInfo findFirstById(String shortId) {
        return findFirstVisibleById(allNodes(), shortId);
    }

    private AccessibilityNodeInfo findFirstVisibleById(List<AccessibilityNodeInfo> nodes, String shortId) {
        for (AccessibilityNodeInfo node : nodes) {
            if (isVisible(node) && matchesId(node, shortId)) {
                return node;
            }
        }
        return null;
    }

    private List<AccessibilityNodeInfo> findVisibleById(List<AccessibilityNodeInfo> nodes, String shortId) {
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        for (AccessibilityNodeInfo node : nodes) {
            if (isVisible(node) && matchesId(node, shortId)) {
                result.add(node);
            }
        }
        return result;
    }

    private boolean matchesId(AccessibilityNodeInfo node, String shortId) {
        String id = node.getViewIdResourceName();
        return id != null && (id.equals(shortId) || id.endsWith(":id/" + shortId));
    }

    private AccessibilityNodeInfo waitForNodeByShortId(String shortId, long timeoutMs, boolean editableOnly)
            throws Exception {
        long end = activeNow() + timeoutMs;
        while (activeNow() < end) {
            checkCancelled();
            List<AccessibilityNodeInfo> nodes = allNodes();
            if (!nodes.isEmpty()) {
                checkRisk(nodes);
                nodes = allNodes();
            }
            for (AccessibilityNodeInfo node : nodes) {
                if (!isVisible(node) || !matchesId(node, shortId)) {
                    continue;
                }
                if (editableOnly) {
                    CharSequence cls = node.getClassName();
                    if (cls == null || !cls.toString().endsWith("EditText")) {
                        continue;
                    }
                }
                return node;
            }
            sleepInterruptible(180);
        }
        return null;
    }

    private AccessibilityNodeInfo findButton(List<AccessibilityNodeInfo> nodes, String... labels) {
        for (String label : labels) {
            String target = compact(label);
            for (AccessibilityNodeInfo node : nodes) {
                if (isVisible(node) && node.isClickable() && compact(textOf(node)).equals(target)) {
                    return node;
                }
            }
        }
        for (String label : labels) {
            String target = compact(label);
            for (AccessibilityNodeInfo node : nodes) {
                if (isVisible(node) && compact(textOf(node)).equals(target)) {
                    AccessibilityNodeInfo clickable = findClickableAncestor(node);
                    return clickable != null ? clickable : node;
                }
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        for (int depth = 0; depth < 8 && current != null; depth++) {
            if (current.isClickable()) {
                return current;
            }
            AccessibilityNodeInfo parent = current.getParent();
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return null;
    }

    private boolean isVisible(AccessibilityNodeInfo node) {
        if (node == null) {
            return false;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        return !bounds.isEmpty()
                && bounds.right > 0
                && bounds.bottom > 0
                && bounds.left < screenWidth
                && bounds.top < screenHeight
                && node.isVisibleToUser();
    }

    private String textOf(AccessibilityNodeInfo node) {
        if (node == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        appendPart(builder, node.getText());
        appendPart(builder, node.getContentDescription());
        appendPart(builder, node.getHintText());
        return builder.toString();
    }

    private void appendPart(StringBuilder builder, CharSequence part) {
        if (part == null || part.length() == 0) {
            return;
        }
        if (builder.length() > 0) {
            builder.append(' ');
        }
        builder.append(part);
    }

    private String joinedText(List<AccessibilityNodeInfo> nodes) {
        StringBuilder builder = new StringBuilder();
        for (AccessibilityNodeInfo node : nodes) {
            if (!isVisible(node)) {
                continue;
            }
            String value = textOf(node);
            if (!value.isEmpty()) {
                if (builder.length() > 0) {
                    builder.append(' ');
                }
                builder.append(value);
            }
        }
        return builder.toString();
    }

    private void checkRisk(List<AccessibilityNodeInfo> nodes) {
        String keyword = findRiskKeyword(nodes);
        if (keyword != null) {
            handleRisk(keyword);
        }
    }

    private String findRiskKeyword(List<AccessibilityNodeInfo> nodes) {
        String joined = compact(joinedText(nodes));
        for (String keyword : RISK_KEYWORDS) {
            if (joined.contains(compact(keyword))) {
                return keyword;
            }
        }
        return null;
    }

    private boolean hasRiskPrompt() {
        return findRiskKeyword(allNodes()) != null;
    }

    private void handleRisk(String keyword) {
        paused = true;
        pauseRequested = false;
        waitingForVerification = true;
        AutomationBus.setState(AutomationBus.PAUSED,
                "触发平台安全提示，请先在手机上完成安全验证");
        AutomationBus.log("已自动暂停：触发平台安全提示（手机界面显示：" + keyword + "）");
        updateOverlayPauseLabel();

        long pauseStartedAt = SystemClock.elapsedRealtime();
        try {
            while (!stopRequested) {
                boolean riskVisible = hasRiskPrompt();
                if (!riskVisible && !paused) {
                    break;
                }
                if (riskVisible && !paused) {
                    paused = true;
                    AutomationBus.setState(AutomationBus.PAUSED,
                            "安全验证尚未完成，请先在手机上处理");
                    AutomationBus.log("安全验证仍在，完成验证后再点击“继续”");
                    updateOverlayPauseLabel();
                }
                synchronized (pauseLock) {
                    try {
                        pauseLock.wait(280);
                    } catch (InterruptedException exc) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        } finally {
            totalPausedMs += Math.max(0L, SystemClock.elapsedRealtime() - pauseStartedAt);
        }
        waitingForVerification = false;
        if (stopRequested) {
            return;
        }
        clearToasts();
        AutomationBus.setState(AutomationBus.RUNNING, "验证已完成，继续运行…");
        AutomationBus.log("验证已完成，继续运行");
        updateOverlayPauseLabel();
        try {
            sleepInterruptible(600);
        } catch (CancelledException ignored) {
        }
    }

    private boolean containsAny(String compactText, String... values) {
        for (String value : values) {
            if (compactText.contains(compact(value))) {
                return true;
            }
        }
        return false;
    }

    private String compact(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private String digitsOnly(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '0' && ch <= '9') {
                builder.append(ch);
            }
        }
        return builder.toString();
    }

    // ------------------------------------------------------------------ actions

    private boolean fillInput(AccessibilityNodeInfo input, String text) {
        if (input == null) {
            return false;
        }
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        Bundle arguments = new Bundle();
        arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
    }

    private boolean performEnter(AccessibilityNodeInfo input) {
        if (input == null) {
            return false;
        }
        input.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        if (Build.VERSION.SDK_INT >= 30) {
            return input.performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
        }
        return false;
    }

    private boolean submitSearch(AccessibilityNodeInfo input, String batId) {
        List<AccessibilityNodeInfo> nodes = allNodes();
        for (AccessibilityNodeInfo node : nodes) {
            if (!isVisible(node)) {
                continue;
            }
            String value = compact(textOf(node));
            if (value.contains("找人") && value.contains(batId)) {
                if (clickNode(node)) {
                    return true;
                }
            }
        }
        AccessibilityNodeInfo current = findFirstById("inputView");
        return performEnter(current != null ? current : input);
    }

    private boolean clickNode(AccessibilityNodeInfo node) {
        if (node == null) {
            return false;
        }
        AccessibilityNodeInfo target = node;
        if (!target.isClickable()) {
            AccessibilityNodeInfo ancestor = findClickableAncestor(node);
            if (ancestor != null) {
                target = ancestor;
            }
        }
        if (target.isClickable()) {
            try {
                if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return tapBounds(target);
    }

    private boolean tapBounds(AccessibilityNodeInfo node) {
        if (node == null) {
            return false;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.isEmpty()) {
            return false;
        }
        return tap((bounds.left + bounds.right) / 2f, (bounds.top + bounds.bottom) / 2f);
    }

    private boolean tapRatio(double rx, double ry) {
        return tap((float) (screenWidth * rx), (float) (screenHeight * ry));
    }

    private boolean tap(float x, float y) {
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] result = {false};
        Runnable action = () -> {
            try {
                Path path = new Path();
                path.moveTo(x, y);
                GestureDescription.StrokeDescription stroke =
                        new GestureDescription.StrokeDescription(path, 0, 55);
                GestureDescription gesture =
                        new GestureDescription.Builder().addStroke(stroke).build();
                dispatchGesture(gesture, new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        result[0] = true;
                        latch.countDown();
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        result[0] = false;
                        latch.countDown();
                    }
                }, null);
            } catch (Exception exc) {
                result[0] = false;
                latch.countDown();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            mainHandler.post(action);
        }
        try {
            latch.await(2200, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exc) {
            Thread.currentThread().interrupt();
        }
        return result[0];
    }

    private void swipeUp() {
        CountDownLatch latch = new CountDownLatch(1);
        Runnable action = () -> {
            try {
                float x = screenWidth * 0.5f;
                Path path = new Path();
                path.moveTo(x, screenHeight * 0.76f);
                path.lineTo(x, screenHeight * 0.38f);
                GestureDescription.StrokeDescription stroke =
                        new GestureDescription.StrokeDescription(path, 0, 320);
                GestureDescription gesture =
                        new GestureDescription.Builder().addStroke(stroke).build();
                dispatchGesture(gesture, new GestureResultCallback() {
                    @Override
                    public void onCompleted(GestureDescription gestureDescription) {
                        latch.countDown();
                    }

                    @Override
                    public void onCancelled(GestureDescription gestureDescription) {
                        latch.countDown();
                    }
                }, null);
            } catch (Exception exc) {
                latch.countDown();
            }
        };
        mainHandler.post(action);
        try {
            latch.await(2500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exc) {
            Thread.currentThread().interrupt();
        }
    }

    private void checkCancelled() throws CancelledException {
        if (stopRequested) {
            throw new CancelledException();
        }
    }

    private String safeMessage(Exception exc) {
        String message = exc.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return exc.getClass().getSimpleName();
        }
        return message.trim();
    }

    // ----------------------------------------------------------------- overlay

    private void updateScreenSize() {
        try {
            WindowManager manager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            if (Build.VERSION.SDK_INT >= 30 && manager != null) {
                Rect bounds = manager.getCurrentWindowMetrics().getBounds();
                if (bounds.width() > 0 && bounds.height() > 0) {
                    screenWidth = bounds.width();
                    screenHeight = bounds.height();
                    return;
                }
            }
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            screenWidth = metrics.widthPixels;
            screenHeight = metrics.heightPixels;
        } catch (Exception ignored) {
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showOverlay() {
        if (overlayView != null) {
            updateOverlayPauseLabel();
            return;
        }
        try {
            windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xCC1E293B);
            background.setCornerRadius(dp(21));
            box.setBackground(background);
            box.setPadding(dp(2), dp(6), dp(2), dp(7));

            overlayHint = new TextView(this);
            overlayHint.setTextColor(0xFFFFD37A);
            overlayHint.setTextSize(9);
            overlayHint.setGravity(Gravity.CENTER);
            overlayHint.setSingleLine(true);
            overlayHint.setVisibility(View.GONE);
            box.addView(overlayHint, new LinearLayout.LayoutParams(dp(40), dp(18)));

            overlayPause = makeOverlayButton("Ⅱ", "暂停或继续");
            overlayPause.setOnClickListener(v -> togglePauseInternal());
            overlayStop = makeOverlayButton("■", "停止运行");
            overlayStop.setTextColor(0xFFFF7A7A);
            overlayStop.setOnClickListener(v -> stopInternal());
            box.addView(overlayPause);
            box.addView(overlayStop, overlayParamsWithTop(6));

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    dp(44),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            params.x = dp(2);
            windowManager.addView(box, params);
            overlayView = box;
            updateOverlayPauseLabel();
        } catch (Exception exc) {
            AutomationBus.log("悬浮控制条创建失败：" + safeMessage(exc));
        }
    }

    private LinearLayout.LayoutParams overlayParamsWithTop(int topDp) {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(dp(40), dp(40));
        params.topMargin = dp(topDp);
        return params;
    }

    private TextView makeOverlayButton(String label, String description) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(18);
        view.setGravity(Gravity.CENTER);
        view.setContentDescription(description);
        view.setClickable(true);
        view.setFocusable(false);
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return view;
    }

    private void updateOverlayPauseLabel() {
        mainHandler.post(() -> {
            if (overlayPause == null) {
                return;
            }
            if (!running) {
                return;
            }
            boolean pausedNow = paused || pauseRequested;
            overlayPause.setText(pausedNow ? "▶" : "Ⅱ");
            if (overlayHint != null) {
                if (paused && waitingForVerification) {
                    overlayHint.setText("需验证");
                    overlayHint.setTextColor(0xFFFFD37A);
                    overlayHint.setVisibility(View.VISIBLE);
                } else if (paused) {
                    overlayHint.setText("已暂停");
                    overlayHint.setTextColor(0xFFD6E3FF);
                    overlayHint.setVisibility(View.VISIBLE);
                } else if (pauseRequested) {
                    overlayHint.setText("待暂停");
                    overlayHint.setTextColor(0xFFD6E3FF);
                    overlayHint.setVisibility(View.VISIBLE);
                } else {
                    overlayHint.setVisibility(View.GONE);
                }
            }
        });
    }

    private void removeOverlay() {
        if (overlayView == null) {
            return;
        }
        try {
            if (windowManager != null) {
                windowManager.removeView(overlayView);
            }
        } catch (Exception ignored) {
        }
        overlayView = null;
        overlayHint = null;
        overlayPause = null;
        overlayStop = null;
    }

    // ---------------------------------------------------------------- inner types

    private static class Outcome {
        final String status;
        final String detail;

        Outcome(String status, String detail) {
            this.status = status;
            this.detail = detail == null ? "" : detail;
        }
    }

    private static class ProfileState {
        final String kind;
        final AccessibilityNodeInfo addButton;
        final String detail;

        ProfileState(String kind, AccessibilityNodeInfo addButton, String detail) {
            this.kind = kind;
            this.addButton = addButton;
            this.detail = detail == null ? "" : detail;
        }
    }

    private static class VerifyPage {
        final AccessibilityNodeInfo input;
        final AccessibilityNodeInfo confirm;
        final AccessibilityNodeInfo cancel;

        VerifyPage(AccessibilityNodeInfo input,
                   AccessibilityNodeInfo confirm,
                   AccessibilityNodeInfo cancel) {
            this.input = input;
            this.confirm = confirm;
            this.cancel = cancel;
        }
    }

    private static class ToastRecord {
        final String text;
        final long at;

        ToastRecord(String text, long at) {
            this.text = text;
            this.at = at;
        }
    }

    private static class CancelledException extends Exception {
    }

    private static class AutomationException extends Exception {
        AutomationException(String message) {
            super(message);
        }
    }
}
