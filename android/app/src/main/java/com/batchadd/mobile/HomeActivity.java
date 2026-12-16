package com.batchadd.mobile;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class HomeActivity extends AppCompatActivity {
    private static final int REQUEST_IMPORT = 1001;
    private static final int MAX_RENDERED_TASKS = 150;
    private static final int COLLAPSED_TASK_COUNT = 10;

    private MaterialToolbar toolbar;
    private BottomNavigationView navBottom;
    private View pageTasks;
    private View pageRun;
    private View pageSettings;

    private TextInputLayout tilIds;
    private TextInputEditText etIds;
    private TextInputLayout tilInterval;
    private TextInputEditText etInterval;
    private TextInputLayout tilMessage;
    private TextInputEditText etMessage;
    private SwitchMaterial switchDryRun;

    private TextView tvAccessibilityStatus;
    private TextView tvAccessibilityStatusFull;
    private TextView tvDetectedTarget;
    private TextView tvTargetStatusFull;
    private TextView tvGuideBrand;
    private TextView tvGuideStepsSummary;
    private TextView tvGuideRestrictedSettings;
    private TextView tvUpdateStatus;
    private TextView tvUpdateHint;
    private TextView tvSelectionCount;
    private TextView tvListTip;
    private TextView tvListSummary;
    private TextView tvRunStatusHero;
    private TextView tvRunStep;
    private TextView tvRunCountdown;
    private TextView tvProgressPercent;
    private TextView tvProgressCount;
    private TextView tvImportHint;
    private TextView tvVersion;
    private CircularProgressIndicator progressCircular;
    private LinearLayout taskContainer;

    private MaterialButton btnOpenAccessibility;
    private MaterialButton btnOpenAccessibilityFull;
    private MaterialButton btnOpenAppInfoFull;
    private MaterialButton btnAddIds;
    private MaterialButton btnImport;
    private MaterialButton btnManage;
    private MaterialButton btnSelectAll;
    private MaterialButton btnEditSelected;
    private MaterialButton btnDeleteSelected;
    private MaterialButton btnResetFailed;
    private MaterialButton btnClear;
    private MaterialButton btnStart;
    private MaterialButton btnPause;
    private MaterialButton btnStop;
    private MaterialButton btnCheckUpdate;

    private View selectionBar;
    private View normalActions;
    private View selectionActions;

    private List<TaskStore.Task> tasks = new ArrayList<>();
    private int lastTaskRevision = -1;
    private boolean selectionMode = false;
    private boolean automationActive = false;
    private boolean tasksCollapsed = true;
    private final Set<String> selectedIds = new LinkedHashSet<>();
    private AlertDialog guideDialog;
    private View guideDialogRoot;
    private boolean waitingForAccessibility = false;

    private boolean checkingUpdate = false;
    private boolean downloadingUpdate = false;
    private UpdateManager.ReleaseInfo availableUpdate;
    private File pendingUpdateFile;

    private final AutomationBus.Listener busListener =
            (snapshot, logs) -> applySnapshot(snapshot, logs);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home);
        bindViews();
        setupListeners();
        loadSettingsIntoUi();

        tasks = TaskStore.loadTasks(this);
        renderTasks();
        navBottom.setSelectedItemId(R.id.nav_tasks);
        switchTab(R.id.nav_tasks);
        updateAccessibilityStatus();
        updateEnvironmentInfo();
        applyBrandGuide();
        applySnapshot(AutomationBus.snapshot(), AutomationBus.logs());
    }

    @Override
    protected void onResume() {
        super.onResume();
        AutomationBus.Snapshot snapshot = AutomationBus.snapshot();
        tasks = TaskStore.loadTasks(this);
        if (AutomationBus.IDLE.equals(snapshot.state)
                && TaskStore.normalizeStaleProcessing(tasks) > 0) {
            TaskStore.saveTasks(this, tasks);
        }
        renderTasks();
        updateAccessibilityStatus();
        updateEnvironmentInfo();
        applyBrandGuide();
        AutomationBus.setListener(busListener);
        if (!AutomationBus.IDLE.equals(snapshot.state)) {
            navBottom.setSelectedItemId(R.id.nav_run);
        }
        applySnapshot(snapshot, AutomationBus.logs());
        if (waitingForAccessibility && isAccessibilityEnabled()
                && AddAccessibilityService.isConnected()) {
            waitingForAccessibility = false;
            Toast.makeText(this, "无障碍服务已开启，可以开始使用", Toast.LENGTH_SHORT).show();
        }
        refreshGuideDialogIfVisible();
        refreshPendingUpdateUi();
    }

    @Override
    protected void onPause() {
        saveSettingsFromUi();
        AutomationBus.setListener(null);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            setSelectionMode(false);
            return;
        }
        if (navBottom.getSelectedItemId() != R.id.nav_tasks) {
            navBottom.setSelectedItemId(R.id.nav_tasks);
            return;
        }
        super.onBackPressed();
    }

    private void bindViews() {
        toolbar = findViewById(R.id.toolbar);
        navBottom = findViewById(R.id.navBottom);
        pageTasks = findViewById(R.id.pageTasks);
        pageRun = findViewById(R.id.pageRun);
        pageSettings = findViewById(R.id.pageSettings);

        tilIds = findViewById(R.id.tilIds);
        etIds = findViewById(R.id.etIds);
        tilInterval = findViewById(R.id.tilInterval);
        etInterval = findViewById(R.id.etInterval);
        tilMessage = findViewById(R.id.tilMessage);
        etMessage = findViewById(R.id.etMessage);
        switchDryRun = findViewById(R.id.switchDryRun);

        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvAccessibilityStatusFull = findViewById(R.id.tvAccessibilityStatusFull);
        tvDetectedTarget = findViewById(R.id.tvDetectedTarget);
        tvTargetStatusFull = findViewById(R.id.tvTargetStatusFull);
        tvGuideBrand = findViewById(R.id.tvGuideBrand);
        tvGuideStepsSummary = findViewById(R.id.tvGuideStepsSummary);
        tvGuideRestrictedSettings = findViewById(R.id.tvGuideRestrictedSettings);
        tvUpdateStatus = findViewById(R.id.tvUpdateStatus);
        tvUpdateHint = findViewById(R.id.tvUpdateHint);
        tvSelectionCount = findViewById(R.id.tvSelectionCount);
        tvListTip = findViewById(R.id.tvListTip);
        tvListSummary = findViewById(R.id.tvListSummary);
        tvRunStatusHero = findViewById(R.id.tvRunStatusHero);
        tvRunStep = findViewById(R.id.tvRunStep);
        tvRunCountdown = findViewById(R.id.tvRunCountdown);
        tvProgressPercent = findViewById(R.id.tvProgressPercent);
        tvProgressCount = findViewById(R.id.tvProgressCount);
        progressCircular = findViewById(R.id.progressCircular);
        taskContainer = findViewById(R.id.taskContainer);
        tvImportHint = findViewById(R.id.tvImportHint);
        tvVersion = findViewById(R.id.tvVersion);
        selectionBar = findViewById(R.id.selectionBar);
        normalActions = findViewById(R.id.normalActions);
        selectionActions = findViewById(R.id.selectionActions);
        updateVersionLabel();

        btnOpenAccessibility = findViewById(R.id.btnOpenAccessibility);
        btnOpenAccessibilityFull = findViewById(R.id.btnOpenAccessibilityFull);
        btnOpenAppInfoFull = findViewById(R.id.btnOpenAppInfoFull);
        btnAddIds = findViewById(R.id.btnAddIds);
        btnImport = findViewById(R.id.btnImport);
        btnManage = findViewById(R.id.btnManage);
        btnSelectAll = findViewById(R.id.btnSelectAll);
        btnEditSelected = findViewById(R.id.btnEditSelected);
        btnDeleteSelected = findViewById(R.id.btnDeleteSelected);
        btnResetFailed = findViewById(R.id.btnResetFailed);
        btnClear = findViewById(R.id.btnClear);
        btnStart = findViewById(R.id.btnStart);
        btnPause = findViewById(R.id.btnPause);
        btnStop = findViewById(R.id.btnStop);
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate);
    }

    private void setupListeners() {
        navBottom.setOnItemSelectedListener(item -> {
            switchTab(item.getItemId());
            return true;
        });
        btnOpenAccessibility.setOnClickListener(v -> showEnableAccessibilityDialog());
        btnOpenAccessibilityFull.setOnClickListener(v -> showEnableAccessibilityDialog());
        btnOpenAppInfoFull.setOnClickListener(v -> openAppDetails());
        btnAddIds.setOnClickListener(v -> addIdsFromInput());
        btnImport.setOnClickListener(v -> chooseImportFile());
        tvImportHint.setOnClickListener(v -> showImportRulesDialog());
        btnManage.setOnClickListener(v -> setSelectionMode(!selectionMode));
        btnSelectAll.setOnClickListener(v -> toggleSelectAll());
        btnEditSelected.setOnClickListener(v -> openBatchEditDialog());
        btnDeleteSelected.setOnClickListener(v -> confirmDeleteSelected());
        btnResetFailed.setOnClickListener(v -> resetFailedTasks());
        btnClear.setOnClickListener(v -> confirmClearTasks());
        btnStart.setOnClickListener(v -> startAutomation());
        btnPause.setOnClickListener(v -> {
            AutomationBus.Snapshot snapshot = AutomationBus.snapshot();
            boolean verificationPause = AutomationBus.PAUSED.equals(snapshot.state)
                    && snapshot.step != null
                    && (snapshot.step.contains("验证") || snapshot.step.contains("安全"));
            if (verificationPause) {
                if (!AddAccessibilityService.bringBatChatToFront(this)) {
                    Toast.makeText(this, "无法跳转到蝙蝠聊天，请手动打开应用",
                            Toast.LENGTH_SHORT).show();
                }
            } else {
                AddAccessibilityService.togglePause();
            }
        });
        btnStop.setOnClickListener(v -> AddAccessibilityService.requestStop());
        btnCheckUpdate.setOnClickListener(v -> onCheckUpdateClicked());
        switchDryRun.setOnCheckedChangeListener((buttonView, isChecked) -> saveSettingsFromUi());
    }

    private void saveSettingsFromUi() {
        int interval = 10;
        try {
            interval = Integer.parseInt(etInterval.getText().toString().trim());
        } catch (Exception ignored) {
        }
        String message = etMessage.getText() == null ? "" : etMessage.getText().toString().trim();
        if (message.length() > 50) {
            message = message.substring(0, 50);
        }
        TaskStore.Settings settings = new TaskStore.Settings();
        settings.interval = TaskStore.clampInterval(interval);
        settings.message = message;
        settings.dryRun = switchDryRun.isChecked();
        TaskStore.saveSettings(this, settings);
    }

    private void switchTab(int itemId) {
        pageTasks.setVisibility(itemId == R.id.nav_tasks ? View.VISIBLE : View.GONE);
        pageRun.setVisibility(itemId == R.id.nav_run ? View.VISIBLE : View.GONE);
        pageSettings.setVisibility(itemId == R.id.nav_settings ? View.VISIBLE : View.GONE);
        if (itemId == R.id.nav_run) {
            applySnapshot(AutomationBus.snapshot(), AutomationBus.logs());
        }
    }

    private void loadSettingsIntoUi() {
        TaskStore.Settings settings = TaskStore.loadSettings(this);
        etInterval.setText(String.valueOf(settings.interval));
        etMessage.setText(settings.message);
        switchDryRun.setChecked(settings.dryRun);
    }

    private void updateVersionLabel() {
        if (tvVersion == null) {
            return;
        }
        String version = currentVersionName();
        tvVersion.setText(getString(R.string.app_name) + "  v" + version + " · MIT License");
        if (tvUpdateStatus != null && pendingUpdateFile == null) {
            tvUpdateStatus.setText("当前版本 v" + version);
        }
    }

    private String currentVersionName() {
        try {
            PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "1.2.1" : info.versionName;
        } catch (Exception ignored) {
            return "1.2.1";
        }
    }

    private void showEnableAccessibilityDialog() {
        AccessibilityGuide.DeviceGuide guide = AccessibilityGuide.forDevice(this);
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_accessibility_guide, null, false);
        guideDialogRoot = view;
        TextView brand = view.findViewById(R.id.tvGuideBrand);
        TextView intro = view.findViewById(R.id.tvGuideIntro);
        LinearLayout steps = view.findViewById(R.id.guideStepsContainer);
        TextView restricted = view.findViewById(R.id.tvGuideRestricted);
        MaterialButton close = view.findViewById(R.id.btnGuideClose);

        brand.setText("已识别：" + guide.brandLabel);
        intro.setText(guide.intro
                + "\n\n无障碍服务让本应用读取蝙蝠聊天页面并代为点击。"
                + "Android 系统要求手动开启，应用无法自动授权。"
                + "\n\n找不到入口时，请在系统设置顶部搜索“无障碍”或“辅助功能”。"
                + "无障碍页面向下滑到底部，再展开服务列表。");
        steps.removeAllViews();
        for (int i = 0; i < guide.steps.length; i++) {
            steps.addView(buildGuideStep(i + 1, guide.steps[i]));
        }
        if (guide.restrictedNote.isEmpty()) {
            restricted.setVisibility(View.GONE);
        } else {
            restricted.setText(guide.restrictedNote);
            restricted.setVisibility(View.VISIBLE);
        }

        close.setOnClickListener(v -> {
            if (guideDialog != null) {
                guideDialog.dismiss();
            }
        });

        guideDialog = new MaterialAlertDialogBuilder(this)
                .setView(view)
                .create();
        guideDialog.setOnDismissListener(dialog -> {
            guideDialog = null;
            guideDialogRoot = null;
            waitingForAccessibility = false;
        });
        configureGuideDialogButtons(view);
        guideDialog.show();
        refreshGuideDialogIfVisible();
    }

    private void openAccessibilitySettingsFromGuide() {
        waitingForAccessibility = true;
        if (!AccessibilityGuide.openAccessibilitySettings(this)) {
            waitingForAccessibility = false;
            Toast.makeText(this, "无法打开无障碍设置，请手动到系统设置中开启",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void configureGuideDialogButtons(View root) {
        TextView status = root.findViewById(R.id.tvGuideStatus);
        MaterialButton primary = root.findViewById(R.id.btnGuideAccessibility);
        MaterialButton secondary = root.findViewById(R.id.btnGuideAppInfo);
        MaterialButton close = root.findViewById(R.id.btnGuideClose);
        TextView restricted = root.findViewById(R.id.tvGuideRestricted);
        if (status == null || primary == null || secondary == null || close == null) {
            return;
        }

        boolean enabled = isAccessibilityEnabled();
        boolean connected = AddAccessibilityService.isConnected();
        boolean restrictedLocked = !enabled
                && AccessibilityGuide.needsRestrictedSettingsUnlock(this);
        if (restricted != null) {
            boolean showRestricted = !enabled && !TextUtils.isEmpty(restricted.getText());
            restricted.setVisibility(showRestricted ? View.VISIBLE : View.GONE);
        }

        if (enabled && connected) {
            status.setText("当前状态：已开启，可以开始使用");
            status.setTextColor(0xFF137A4B);
            primary.setText("无障碍服务已开启");
            primary.setEnabled(false);
            primary.setOnClickListener(null);
            secondary.setText("打开应用信息");
            secondary.setEnabled(true);
            secondary.setOnClickListener(v -> openAppDetails());
            close.setText("完成");
        } else if (enabled) {
            status.setText("当前状态：正在连接无障碍服务…");
            status.setTextColor(0xFF9A5B00);
            primary.setText("重新打开无障碍设置");
            primary.setEnabled(true);
            primary.setOnClickListener(v -> openAccessibilitySettingsFromGuide());
            secondary.setText("打开应用信息");
            secondary.setEnabled(true);
            secondary.setOnClickListener(v -> openAppDetails());
            close.setText("稍后再说");
        } else if (restrictedLocked) {
            status.setText("当前状态：请先允许“受限设置”，系统才会显示本应用");
            status.setTextColor(0xFFBA1A1A);
            primary.setText("第 1 步：允许受限设置（打开应用信息）");
            primary.setEnabled(true);
            primary.setOnClickListener(v -> openAppDetails());
            secondary.setText("第 2 步：打开无障碍设置");
            secondary.setEnabled(true);
            secondary.setOnClickListener(v -> openAccessibilitySettingsFromGuide());
            close.setText("稍后再说");
        } else {
            status.setText("当前状态：未开启");
            status.setTextColor(0xFFBA1A1A);
            primary.setText("打开无障碍设置");
            primary.setEnabled(true);
            primary.setOnClickListener(v -> openAccessibilitySettingsFromGuide());
            secondary.setText("打开应用信息");
            secondary.setEnabled(true);
            secondary.setOnClickListener(v -> openAppDetails());
            close.setText("稍后再说");
        }
    }

    private View buildGuideStep(int number, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(9);
        row.setLayoutParams(rowParams);

        TextView index = new TextView(this);
        index.setText(String.valueOf(number));
        index.setTextColor(0xFF1E5BFF);
        index.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        index.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        index.setGravity(Gravity.CENTER);
        GradientDrawable indexBg = new GradientDrawable();
        indexBg.setColor(0xFFE4EDFF);
        indexBg.setShape(GradientDrawable.OVAL);
        index.setBackground(indexBg);
        row.addView(index, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(0xFF334155);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        body.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bodyParams.leftMargin = dp(10);
        row.addView(body, bodyParams);
        return row;
    }

    private void refreshGuideDialogIfVisible() {
        if (guideDialog == null || !guideDialog.isShowing()) {
            return;
        }
        if (guideDialogRoot != null) {
            configureGuideDialogButtons(guideDialogRoot);
        }
    }

    private void openAppDetails() {
        if (!AccessibilityGuide.openAppDetails(this)) {
            Toast.makeText(this, "无法打开应用信息，请手动到系统设置中查看",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void updateEnvironmentInfo() {
        BatChatTarget.Target target = BatChatTarget.findInstalled(this);
        if (target != null) {
            String name = target.displayName();
            tvDetectedTarget.setText("已检测到：" + name);
            tvTargetStatusFull.setText("已检测到 " + name + "（" + target.packageName + "）");
        } else {
            tvDetectedTarget.setText("未检测到蝙蝠聊天");
            tvTargetStatusFull.setText("未检测到蝙蝠聊天，请先安装并登录");
        }
    }

    private void applyBrandGuide() {
        AccessibilityGuide.DeviceGuide guide = AccessibilityGuide.forDevice(this);
        tvGuideBrand.setText("已识别：" + guide.brandLabel);
        StringBuilder summary = new StringBuilder();
        for (int i = 0; i < guide.steps.length; i++) {
            if (i > 0) {
                summary.append('\n');
            }
            summary.append(i + 1).append(". ").append(guide.steps[i]);
        }
        summary.append("\n\n找不到入口时，在系统设置顶部搜索“无障碍”或“辅助功能”。");
        tvGuideStepsSummary.setText(summary.toString());
        if (guide.restrictedNote.isEmpty() || isAccessibilityEnabled()) {
            tvGuideRestrictedSettings.setVisibility(View.GONE);
        } else {
            tvGuideRestrictedSettings.setText(guide.restrictedNote);
            tvGuideRestrictedSettings.setVisibility(View.VISIBLE);
        }
    }

    private boolean isAccessibilityEnabled() {
        try {
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(enabled)) {
                return false;
            }
            ComponentName component = AccessibilityGuide.serviceComponent(this);
            String full = component.flattenToString();
            String shortName = component.flattenToShortString();
            int accessibilityEnabled = Settings.Secure.getInt(
                    getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            for (String part : enabled.split(":")) {
                if (part.equalsIgnoreCase(full) || part.equalsIgnoreCase(shortName)) {
                    return AddAccessibilityService.isConnected() || accessibilityEnabled == 1;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void updateAccessibilityStatus() {
        boolean enabled = isAccessibilityEnabled();
        boolean connected = AddAccessibilityService.isConnected();
        if (enabled && connected) {
            tvAccessibilityStatus.setText("已开启，可以开始运行");
            tvAccessibilityStatus.setTextColor(0xFF137A4B);
            tvAccessibilityStatusFull.setText("已开启，可以开始运行");
            tvAccessibilityStatusFull.setTextColor(0xFF137A4B);
            btnOpenAccessibility.setText("已开启");
            btnOpenAccessibility.setEnabled(false);
            btnOpenAccessibilityFull.setText("无障碍服务已开启");
            btnOpenAccessibilityFull.setEnabled(false);
            toolbar.setSubtitle("手机端自动化助手 · 服务已开启");
        } else if (enabled) {
            tvAccessibilityStatus.setText("正在连接无障碍服务…");
            tvAccessibilityStatus.setTextColor(0xFF9A5B00);
            tvAccessibilityStatusFull.setText("正在连接无障碍服务…");
            tvAccessibilityStatusFull.setTextColor(0xFF9A5B00);
            btnOpenAccessibility.setText("重试");
            btnOpenAccessibility.setEnabled(true);
            btnOpenAccessibilityFull.setText("重新打开无障碍设置");
            btnOpenAccessibilityFull.setEnabled(true);
            toolbar.setSubtitle("手机端自动化助手 · 正在连接服务");
        } else {
            tvAccessibilityStatus.setText("未开启");
            tvAccessibilityStatus.setTextColor(0xFFBA1A1A);
            tvAccessibilityStatusFull.setText("未开启");
            tvAccessibilityStatusFull.setTextColor(0xFFBA1A1A);
            btnOpenAccessibility.setText("去开启");
            btnOpenAccessibility.setEnabled(true);
            btnOpenAccessibilityFull.setText("打开无障碍设置");
            btnOpenAccessibilityFull.setEnabled(true);
            toolbar.setSubtitle("手机端自动化助手 · 请先开启服务");
        }
    }

    private void addIdsFromInput() {
        String raw = etIds.getText() == null ? "" : etIds.getText().toString();
        Set<String> existing = new HashSet<>();
        for (TaskStore.Task task : tasks) {
            existing.add(task.id);
        }
        TaskStore.ParseResult parsed = TaskStore.parseIds(raw, existing);
        if (parsed.ids.isEmpty()) {
            String message = "没有可添加的号码";
            if (parsed.duplicates > 0) {
                message += "（重复 " + parsed.duplicates + " 个）";
            }
            if (!parsed.invalid.isEmpty()) {
                message += "（无效 " + parsed.invalid.size() + " 个）";
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        for (String id : parsed.ids) {
            tasks.add(new TaskStore.Task(id));
        }
        TaskStore.saveTasks(this, tasks);
        etIds.setText("");
        renderTasks();
        Toast.makeText(
                this,
                "已添加 " + parsed.ids.size() + " 个号码",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void resetFailedTasks() {
        int count = 0;
        for (TaskStore.Task task : tasks) {
            if (TaskStore.isFailedStatus(task.status)) {
                task.status = TaskStore.PENDING;
                task.detail = "";
                task.time = "";
                count++;
            }
        }
        if (count == 0) {
            Toast.makeText(this, "没有“失败 / 未找到 / 已跳过”的号码", Toast.LENGTH_SHORT).show();
            return;
        }
        TaskStore.saveTasks(this, tasks);
        renderTasks();
        Toast.makeText(this, "已重置 " + count + " 个号码为待处理", Toast.LENGTH_SHORT).show();
    }

    private void confirmClearTasks() {
        if (tasks.isEmpty()) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("清空列表")
                .setMessage("确定清空列表中的 " + tasks.size() + " 个号码及结果吗？")
                .setPositiveButton("清空", (dialog, which) -> {
                    tasks.clear();
                    selectionMode = false;
                    selectedIds.clear();
                    TaskStore.saveTasks(this, tasks);
                    renderTasks();
                    Toast.makeText(this, "已清空号码列表", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void setSelectionMode(boolean enabled) {
        if (automationActive && enabled) {
            Toast.makeText(this, "任务运行中，请先暂停或停止后再修改列表", Toast.LENGTH_SHORT).show();
            return;
        }
        selectionMode = enabled && !tasks.isEmpty();
        if (!selectionMode) {
            selectedIds.clear();
        }
        renderTasks();
    }

    private void toggleSelectAll() {
        if (automationActive || tasks.isEmpty()) {
            return;
        }
        if (selectedIds.size() == tasks.size()) {
            selectedIds.clear();
        } else {
            selectedIds.clear();
            for (TaskStore.Task task : tasks) {
                selectedIds.add(task.id);
            }
        }
        renderTasks();
    }

    private void toggleTaskSelection(String id) {
        if (!selectedIds.remove(id)) {
            selectedIds.add(id);
        }
        renderTasks();
    }

    private void openSingleEditDialog(TaskStore.Task task) {
        if (automationActive) {
            Toast.makeText(this, "任务运行中，请先暂停或停止后再修改号码", Toast.LENGTH_SHORT).show();
            return;
        }
        showEditIdsDialog(
                "修改号码",
                "输入新的蝙蝠 ID，保存后会重置为待处理。",
                task.id,
                "蝙蝠 ID",
                1,
                tokens -> {
                    String newId = tokens.get(0);
                    if (task.id.equals(newId)) {
                        return "";
                    }
                    for (TaskStore.Task other : tasks) {
                        if (other != task && other.id.equals(newId)) {
                            return "该号码已在列表中";
                        }
                    }
                    task.id = newId;
                    task.status = TaskStore.PENDING;
                    task.detail = "";
                    task.time = "";
                    TaskStore.saveTasks(this, tasks);
                    renderTasks();
                    Toast.makeText(this, "已修改为 " + newId, Toast.LENGTH_SHORT).show();
                    return "";
                }
        );
    }

    private void openBatchEditDialog() {
        if (automationActive) {
            Toast.makeText(this, "任务运行中，请先暂停或停止后再修改号码", Toast.LENGTH_SHORT).show();
            return;
        }
        final Set<String> selectedSnapshot = new LinkedHashSet<>(selectedIds);
        final List<String> selectedOrder = new ArrayList<>();
        for (TaskStore.Task task : tasks) {
            if (selectedSnapshot.contains(task.id)) {
                selectedOrder.add(task.id);
            }
        }
        if (selectedOrder.isEmpty()) {
            Toast.makeText(this, "请先选择要修改的号码", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder initial = new StringBuilder();
        for (int i = 0; i < selectedOrder.size(); i++) {
            if (i > 0) {
                initial.append('\n');
            }
            initial.append(selectedOrder.get(i));
        }
        showEditIdsDialog(
                "批量修改号码",
                "已选 " + selectedOrder.size()
                        + " 个号码。每行输入一个替换号码，数量保持一致，保存后会重置为待处理。",
                initial.toString(),
                "每行一个蝙蝠 ID",
                selectedOrder.size(),
                tokens -> {
                    Set<String> replacements = new HashSet<>();
                    for (String token : tokens) {
                        if (!replacements.add(token)) {
                            return "修改后的号码有重复：" + token;
                        }
                    }
                    Set<String> untouched = new HashSet<>();
                    for (TaskStore.Task task : tasks) {
                        if (!selectedSnapshot.contains(task.id)) {
                            untouched.add(task.id);
                        }
                    }
                    for (String token : tokens) {
                        if (untouched.contains(token)) {
                            return "号码 " + token + " 已在未选中的列表中";
                        }
                    }
                    int cursor = 0;
                    for (TaskStore.Task task : tasks) {
                        if (selectedSnapshot.contains(task.id)) {
                            task.id = tokens.get(cursor++);
                            task.status = TaskStore.PENDING;
                            task.detail = "";
                            task.time = "";
                        }
                    }
                    selectionMode = false;
                    selectedIds.clear();
                    TaskStore.saveTasks(this, tasks);
                    renderTasks();
                    Toast.makeText(this, "已修改 " + tokens.size() + " 个号码",
                            Toast.LENGTH_SHORT).show();
                    return "";
                }
        );
    }

    private interface EditSubmitter {
        String apply(List<String> tokens);
    }

    private void showEditIdsDialog(String title, String hint, String initialText,
                                   String inputHint, int expectedCount,
                                   final EditSubmitter submitter) {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_edit_ids, null, false);
        TextView tvTitle = view.findViewById(R.id.tvEditTitle);
        TextView tvHint = view.findViewById(R.id.tvEditHint);
        TextInputLayout inputLayout = view.findViewById(R.id.tilEditIds);
        TextInputEditText input = view.findViewById(R.id.etEditIds);
        TextView error = view.findViewById(R.id.tvEditError);

        tvTitle.setText(title);
        tvHint.setText(hint);
        inputLayout.setHint(inputHint);
        input.setText(initialText);
        input.setSelection(input.getText() == null ? 0 : input.getText().length());

        final AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setView(view)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String raw = input.getText() == null ? "" : input.getText().toString();
                    List<String> tokens = TaskStore.splitInputTokens(raw);
                    if (expectedCount > 0 && tokens.size() != expectedCount) {
                        showEditError(error,
                                "数量与需要修改的不一致：需要 " + expectedCount
                                        + " 个，当前 " + tokens.size() + " 个");
                        return;
                    }
                    if (tokens.isEmpty()) {
                        showEditError(error, "请输入蝙蝠 ID");
                        return;
                    }
                    for (String token : tokens) {
                        if (!TaskStore.isValidId(token)) {
                            showEditError(error, "包含无效号码：" + token
                                    + "（仅支持 4–15 位数字）");
                            return;
                        }
                    }
                    String message = submitter.apply(tokens);
                    if (!TextUtils.isEmpty(message)) {
                        showEditError(error, message);
                        return;
                    }
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private void showEditError(TextView error, String message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    private void confirmDeleteSelected() {
        if (automationActive) {
            Toast.makeText(this, "任务运行中，请先暂停或停止后再删除号码", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selectedIds.isEmpty()) {
            Toast.makeText(this, "请先选择要删除的号码", Toast.LENGTH_SHORT).show();
            return;
        }
        final Set<String> snapshot = new LinkedHashSet<>(selectedIds);
        new MaterialAlertDialogBuilder(this)
                .setTitle("删除所选号码")
                .setMessage("确定删除所选的 " + snapshot.size() + " 个号码吗？删除后无法恢复。")
                .setPositiveButton("删除", (dialog, which) -> {
                    List<TaskStore.Task> kept = new ArrayList<>();
                    for (TaskStore.Task task : tasks) {
                        if (!snapshot.contains(task.id)) {
                            kept.add(task);
                        }
                    }
                    tasks = kept;
                    selectionMode = false;
                    selectedIds.clear();
                    TaskStore.saveTasks(this, tasks);
                    renderTasks();
                    Toast.makeText(this, "已删除 " + snapshot.size() + " 个号码",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void chooseImportFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/plain",
                "text/csv",
                "text/comma-separated-values",
                "application/csv",
                "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/zip",
                "application/octet-stream"
        });
        try {
            startActivityForResult(intent, REQUEST_IMPORT);
        } catch (Exception exc) {
            Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null) {
            return;
        }
        String displayName = queryDisplayName(uri);
        Toast.makeText(this, "正在解析文件…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                byte[] bytes = readBytesFromUri(uri);
                Set<String> existing = new HashSet<>();
                for (TaskStore.Task task : TaskStore.loadTasks(HomeActivity.this)) {
                    existing.add(task.id);
                }
                IdFileParser.Result parsed = IdFileParser.parse(bytes, displayName, existing);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showImportPreview(displayName, parsed);
                    }
                });
            } catch (Exception exc) {
                String message = exc.getMessage() == null
                        ? exc.getClass().getSimpleName() : exc.getMessage();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showImportError(message);
                    }
                });
            }
        }, "batchadd-import").start();
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (!TextUtils.isEmpty(name)) {
                        return name;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    private byte[] readBytesFromUri(Uri uri) throws Exception {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new IllegalStateException("无法打开文件");
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                total += read;
                if (total > IdFileParser.MAX_FILE_BYTES) {
                    throw new IllegalStateException("文件过大（最大支持 10MB）");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private void showImportPreview(String displayName, IdFileParser.Result parsed) {
        StringBuilder message = new StringBuilder();
        if (!TextUtils.isEmpty(displayName)) {
            message.append("文件：").append(displayName).append('\n');
        }
        if (!TextUtils.isEmpty(parsed.format)) {
            message.append("格式：").append(parsed.format).append('\n');
        }
        message.append("新增号码：").append(parsed.ids.size()).append(" 个\n");
        message.append("跳过重复：").append(parsed.duplicates).append(" 个");
        if (!parsed.notes.isEmpty()) {
            message.append("\n\n识别方式：");
            for (String note : parsed.notes) {
                message.append("\n• ").append(note);
            }
        }
        if (!parsed.ids.isEmpty()) {
            message.append("\n\n前几个号码：");
            int previewCount = Math.min(5, parsed.ids.size());
            for (int i = 0; i < previewCount; i++) {
                if (i > 0) {
                    message.append("、");
                }
                message.append(parsed.ids.get(i));
            }
            if (parsed.ids.size() > previewCount) {
                message.append(" 等");
            }
        }

        AlertDialog.Builder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(parsed.ids.isEmpty() ? "未导入新号码" : "导入预览")
                .setMessage(message.toString())
                .setNegativeButton("取消", null);
        if (parsed.ids.isEmpty()) {
            builder.setPositiveButton("查看导入规则",
                    (dialog, which) -> showImportRulesDialog());
        } else {
            builder.setPositiveButton("导入 " + parsed.ids.size() + " 个",
                    (dialog, which) -> applyImportedIds(parsed.ids));
        }
        builder.show();
    }

    private void applyImportedIds(List<String> ids) {
        tasks = TaskStore.loadTasks(this);
        Set<String> existing = new HashSet<>();
        for (TaskStore.Task task : tasks) {
            existing.add(task.id);
        }
        int added = 0;
        for (String id : ids) {
            if (existing.add(id)) {
                tasks.add(new TaskStore.Task(id));
                added++;
            }
        }
        if (added > 0) {
            TaskStore.saveTasks(this, tasks);
            renderTasks();
            Toast.makeText(this, "已导入 " + added + " 个号码", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "号码均已在列表中", Toast.LENGTH_SHORT).show();
        }
    }

    private void showImportError(String message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("导入失败")
                .setMessage(message + "\n\n支持格式：TXT、CSV、XLSX、DOCX，文件最大 10MB。")
                .setPositiveButton("查看导入规则", (dialog, which) -> showImportRulesDialog())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showImportRulesDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("导入格式说明")
                .setMessage(
                        "支持格式\n"
                                + "• TXT / CSV：每行一个 ID，或用逗号、空格、分号分隔。\n"
                                + "• XLSX：自动识别“蝙蝠ID / Bat ID / ID / 账号 / 号码”表头列；未找到表头时提取表格中的纯数字。\n"
                                + "• DOCX：优先读取“蝙蝠ID：号码 / ID：号码”等标签；没有标签时提取单独出现的 4–15 位数字。\n\n"
                                + "数据处理\n"
                                + "• 自动过滤姓名、备注等非号码内容，并按列表去重。\n"
                                + "• 导入前会显示预览和识别方式，确认后才写入列表。\n"
                                + "• 单个文件最大 10MB，建议每个文件不超过 2 万行。\n\n"
                                + "不支持旧版 .xls / .doc，请先在 Office 或 WPS 中另存为 .xlsx / .docx、CSV 或 TXT。"
                )
                .setPositiveButton("知道了", null)
                .show();
    }

    private void startAutomation() {
        AutomationBus.Snapshot snapshot = AutomationBus.snapshot();
        if (!AutomationBus.IDLE.equals(snapshot.state)) {
            return;
        }
        long cooldownLeftMs = TaskStore.loadRiskCooldownUntil(this) - System.currentTimeMillis();
        if (cooldownLeftMs > 0) {
            long minutes = (cooldownLeftMs + 59999L) / 60000L;
            Toast.makeText(this, "风控冷却中：还需约 " + minutes + " 分钟才能再次开始，请勿连续尝试",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (TaskStore.loadRiskDayCount(this) >= TaskStore.RISK_DAY_LIMIT) {
            Toast.makeText(this, "今日已触发 " + TaskStore.RISK_DAY_LIMIT + " 次安全验证，已暂停到明天",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!isAccessibilityEnabled() || !AddAccessibilityService.isConnected()) {
            if (!isAccessibilityEnabled()) {
                showEnableAccessibilityDialog();
            } else {
                Toast.makeText(this, "无障碍服务正在连接，请稍等几秒；若仍不行请重新开关服务",
                        Toast.LENGTH_LONG).show();
                updateAccessibilityStatus();
            }
            return;
        }

        Intent launchBat = BatChatTarget.resolveLaunchIntent(this);
        if (launchBat == null) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("未检测到蝙蝠聊天")
                    .setMessage("手机上没有找到蝙蝠聊天。请确认已安装并登录；应用会优先识别官方包名，找不到时会按应用名称“蝙蝠聊天 / 蝙蝠”自动查找。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }

        int interval = 10;
        try {
            interval = Integer.parseInt(etInterval.getText().toString().trim());
        } catch (Exception ignored) {
        }
        int clamped = TaskStore.clampInterval(interval);
        if (clamped != interval) {
            Toast.makeText(this, "间隔需在 3–3600 秒，已自动调整", Toast.LENGTH_SHORT).show();
        }
        interval = clamped;
        etInterval.setText(String.valueOf(interval));

        String message = etMessage.getText() == null ? "" : etMessage.getText().toString().trim();
        if (message.length() > 50) {
            message = message.substring(0, 50);
            etMessage.setText(message);
        }
        TaskStore.Settings settings = new TaskStore.Settings();
        settings.interval = interval;
        settings.message = message;
        settings.dryRun = switchDryRun.isChecked();
        TaskStore.saveSettings(this, settings);

        tasks = TaskStore.loadTasks(this);
        TaskStore.normalizeStaleProcessing(tasks);
        int pending = 0;
        for (TaskStore.Task task : tasks) {
            if (TaskStore.PENDING.equals(task.status)) {
                pending++;
            }
        }
        if (pending == 0) {
            Toast.makeText(this, "没有待处理的号码，请先添加号码或重置未成功项",
                    Toast.LENGTH_LONG).show();
            return;
        }
        TaskStore.saveTasks(this, tasks);
        renderTasks();

        if (!AddAccessibilityService.startBatch(this)) {
            Toast.makeText(this, "无法开始：无障碍服务未连接或当前已有任务在运行",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            navBottom.setSelectedItemId(R.id.nav_run);
            applySnapshot(AutomationBus.snapshot(), AutomationBus.logs());
            startActivity(launchBat);
        } catch (Exception exc) {
            AddAccessibilityService.requestStop();
            Toast.makeText(this, "无法打开蝙蝠聊天：" + exc.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void onCheckUpdateClicked() {
        if (checkingUpdate || downloadingUpdate) {
            return;
        }
        if (pendingUpdateFile != null && pendingUpdateFile.isFile()) {
            installPendingUpdate();
            return;
        }
        checkingUpdate = true;
        btnCheckUpdate.setEnabled(false);
        btnCheckUpdate.setText("正在检查…");
        tvUpdateStatus.setText("正在检查更新");
        tvUpdateHint.setText("正在连接 GitHub Releases…");
        UpdateManager.checkLatest(this, (release, error) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            checkingUpdate = false;
            btnCheckUpdate.setEnabled(true);
            btnCheckUpdate.setText("检查更新");
            if (error != null) {
                tvUpdateStatus.setText("检查失败");
                tvUpdateHint.setText(error + "，请稍后重试");
                Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                return;
            }
            String current = currentVersionName();
            if (release == null || !UpdateManager.isNewerVersion(current, release.versionName)) {
                availableUpdate = null;
                tvUpdateStatus.setText("当前已是最新版本 v" + current);
                tvUpdateHint.setText("已从 GitHub Releases 检查，当前版本无需更新。");
                Toast.makeText(this, "当前已是最新版本", Toast.LENGTH_SHORT).show();
                return;
            }
            availableUpdate = release;
            tvUpdateStatus.setText("发现新版本 v" + release.versionName);
            tvUpdateHint.setText("点击“立即更新”下载并安装");
            btnCheckUpdate.setText("立即更新");
            showUpdateAvailableDialog(release);
        }));
    }

    private void showUpdateAvailableDialog(UpdateManager.ReleaseInfo release) {
        String notes = release.notes == null ? "" : release.notes.trim();
        if (notes.length() > 1200) {
            notes = notes.substring(0, 1200) + "…";
        }
        String message = "当前版本：v" + currentVersionName()
                + "\n最新版本：v" + release.versionName
                + (notes.isEmpty() ? "" : "\n\n更新内容：\n" + notes);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle("发现新版本 v" + release.versionName)
                .setMessage(message)
                .setPositiveButton("立即更新", (dialog, which) -> startUpdateDownload(release))
                .setNegativeButton("稍后", null);
        if (!release.htmlUrl.isEmpty()) {
            builder.setNeutralButton("发布页", (dialog, which) -> openReleasePage(release.htmlUrl));
        }
        builder.show();
    }

    private void openReleasePage(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception exc) {
            Toast.makeText(this, "无法打开浏览器", Toast.LENGTH_SHORT).show();
        }
    }

    private void startUpdateDownload(UpdateManager.ReleaseInfo release) {
        if (downloadingUpdate) {
            return;
        }
        downloadingUpdate = true;
        btnCheckUpdate.setEnabled(false);
        btnCheckUpdate.setText("下载中 0%");
        tvUpdateStatus.setText("正在下载 v" + release.versionName);
        tvUpdateHint.setText("请保持网络连接，下载完成后会校验更新包");
        UpdateManager.download(this, release, new UpdateManager.DownloadCallback() {
            @Override
            public void onProgress(int percent, long downloaded, long total) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !downloadingUpdate) {
                        return;
                    }
                    if (percent >= 0) {
                        btnCheckUpdate.setText("下载中 " + percent + "%");
                        if (total > 0) {
                            tvUpdateHint.setText("已下载 " + formatBytes(downloaded)
                                    + " / " + formatBytes(total));
                        }
                    } else {
                        btnCheckUpdate.setText("下载中…");
                        tvUpdateHint.setText("已下载 " + formatBytes(downloaded));
                    }
                });
            }

            @Override
            public void onComplete(File apkFile) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    downloadingUpdate = false;
                    pendingUpdateFile = apkFile;
                    btnCheckUpdate.setEnabled(true);
                    btnCheckUpdate.setText("安装更新");
                    tvUpdateStatus.setText("新版本 v" + release.versionName + " 已下载");
                    tvUpdateHint.setText("正在打开系统安装器…");
                    installPendingUpdate();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    downloadingUpdate = false;
                    btnCheckUpdate.setEnabled(true);
                    btnCheckUpdate.setText("重试下载");
                    tvUpdateStatus.setText("下载失败");
                    tvUpdateHint.setText(message + "，请检查网络后重试");
                    Toast.makeText(HomeActivity.this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void installPendingUpdate() {
        if (pendingUpdateFile == null || !pendingUpdateFile.isFile()) {
            pendingUpdateFile = null;
            return;
        }
        if (!UpdateManager.canInstallPackages(this)) {
            tvUpdateHint.setText("请先允许“安装未知应用”，返回后点击“安装更新”");
            if (!UpdateManager.openUnknownSourcesSettings(this)) {
                Toast.makeText(this, "无法打开安装权限设置，请手动在系统设置中允许",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        String verifyError = UpdateManager.verifyApk(this, pendingUpdateFile);
        if (!verifyError.isEmpty()) {
            pendingUpdateFile = null;
            tvUpdateStatus.setText("更新包不可用");
            tvUpdateHint.setText(verifyError + "，请重新检查更新");
            btnCheckUpdate.setText("检查更新");
            Toast.makeText(this, verifyError, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            startActivity(UpdateManager.buildInstallIntent(this, pendingUpdateFile));
            tvUpdateHint.setText("已打开系统安装器，请按提示完成安装");
        } catch (Exception exc) {
            tvUpdateHint.setText("无法调起系统安装器：" + exc.getMessage());
            Toast.makeText(this, "无法打开系统安装器，请检查安装未知应用权限",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void refreshPendingUpdateUi() {
        if (downloadingUpdate || pendingUpdateFile == null || !pendingUpdateFile.isFile()) {
            return;
        }
        btnCheckUpdate.setEnabled(true);
        btnCheckUpdate.setText("安装更新");
        tvUpdateStatus.setText("新版本更新包已下载");
        tvUpdateHint.setText(UpdateManager.canInstallPackages(this)
                ? "点击“安装更新”打开系统安装器"
                : "请先允许“安装未知应用”，返回后点击“安装更新”");
    }

    private String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(java.util.Locale.ROOT, "%.1f MB",
                    bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    private void applySnapshot(AutomationBus.Snapshot snapshot, List<String> logs) {
        String state = snapshot.state == null ? AutomationBus.IDLE : snapshot.state;
        boolean active = !AutomationBus.IDLE.equals(state);
        boolean activeChanged = automationActive != active;
        automationActive = active;
        if (active && selectionMode) {
            selectionMode = false;
            selectedIds.clear();
            activeChanged = true;
        }
        boolean running = AutomationBus.RUNNING.equals(state)
                || AutomationBus.PAUSING.equals(state)
                || AutomationBus.PAUSED.equals(state);

        if (AutomationBus.RUNNING.equals(state)) {
            tvRunStatusHero.setText("正在添加好友");
            tvRunStatusHero.setTextColor(0xFF0A2B7A);
            tvRunStep.setText(snapshot.step == null || snapshot.step.isEmpty()
                    ? "程序正在自动执行，请保持手机解锁"
                    : snapshot.step);
        } else if (AutomationBus.PAUSING.equals(state)) {
            tvRunStatusHero.setText("正在暂停");
            tvRunStatusHero.setTextColor(0xFF8A4B00);
            tvRunStep.setText(snapshot.step == null ? "" : snapshot.step);
        } else if (AutomationBus.PAUSED.equals(state)) {
            String step = snapshot.step == null ? "" : snapshot.step;
            boolean verificationPause = step.contains("验证") || step.contains("安全");
            tvRunStatusHero.setText(verificationPause ? "需要人工验证" : "已暂停，等待处理");
            tvRunStatusHero.setTextColor(0xFF8A4B00);
            tvRunStep.setText(step + (verificationPause
                    ? "；完成后会自动继续"
                    : "；处理完成后点击“继续”"));
        } else if (AutomationBus.STOPPING.equals(state)) {
            tvRunStatusHero.setText("正在停止");
            tvRunStatusHero.setTextColor(0xFF8A4B00);
            tvRunStep.setText("正在收尾，当前号码保留为待处理");
        } else {
            String headline = snapshot.step;
            if (TextUtils.isEmpty(headline) || "无障碍服务已开启".equals(headline)
                    || "准备就绪".equals(headline)) {
                headline = "准备开始";
            }
            tvRunStatusHero.setText(headline);
            tvRunStatusHero.setTextColor(0xFF0A2B7A);
            if ("准备开始".equals(headline)) {
                tvRunStep.setText("添加号码后，点击开始即可自动完成");
            } else if ("运行完成".equals(headline) || "已停止".equals(headline)) {
                tvRunStep.setText("可以在“任务”页查看每个号码的处理结果");
            } else if (headline != null && headline.contains("风控保护")) {
                tvRunStep.setText("安全验证触发过多，已停止并进入冷却；冷却结束后可重新开始");
            } else {
                tvRunStep.setText("请检查任务列表后重新开始");
            }
        }

        String countdown = snapshot.countdown == null ? "" : snapshot.countdown.trim();
        if (!countdown.isEmpty()) {
            tvRunCountdown.setText(countdown);
            tvRunCountdown.setVisibility(View.VISIBLE);
        } else if (AutomationBus.PAUSED.equals(state)) {
            tvRunCountdown.setText("已暂停");
            tvRunCountdown.setVisibility(View.VISIBLE);
        } else {
            tvRunCountdown.setVisibility(View.GONE);
        }

        int total = Math.max(0, snapshot.total);
        if (total == 0 && AutomationBus.IDLE.equals(state)) {
            for (TaskStore.Task task : tasks) {
                if (TaskStore.PENDING.equals(task.status)) {
                    total++;
                }
            }
        }
        int done = Math.max(0, Math.min(snapshot.done, total));
        int percent = total == 0 ? 0 : Math.round(done * 100f / total);
        progressCircular.setMax(100);
        progressCircular.setProgress(percent, false);
        tvProgressPercent.setText(percent + "%");
        tvProgressCount.setText(done + " / " + total);

        btnStart.setEnabled(!active);
        btnPause.setEnabled(running);
        btnStop.setEnabled(running);
        boolean verificationPause = AutomationBus.PAUSED.equals(state)
                && (snapshot.step != null
                && (snapshot.step.contains("验证") || snapshot.step.contains("安全")));
        if (verificationPause) {
            btnPause.setText("前往验证");
        } else {
            btnPause.setText((AutomationBus.PAUSED.equals(state)
                    || AutomationBus.PAUSING.equals(state)) ? "继续" : "暂停");
        }

        tilIds.setEnabled(!active);
        etIds.setEnabled(!active);
        btnAddIds.setEnabled(!active);
        btnImport.setEnabled(!active);
        btnManage.setEnabled(!active);
        btnSelectAll.setEnabled(!active && !tasks.isEmpty());
        btnEditSelected.setEnabled(!active && !selectedIds.isEmpty());
        btnDeleteSelected.setEnabled(!active && !selectedIds.isEmpty());
        btnResetFailed.setEnabled(!active && !tasks.isEmpty());
        btnClear.setEnabled(!active && !tasks.isEmpty());
        tilInterval.setEnabled(!active);
        etInterval.setEnabled(!active);
        tilMessage.setEnabled(!active);
        etMessage.setEnabled(!active);
        switchDryRun.setEnabled(!active);

        boolean revisionChanged = snapshot.taskRevision != lastTaskRevision;
        if (revisionChanged) {
            lastTaskRevision = snapshot.taskRevision;
            tasks = TaskStore.loadTasks(this);
        }
        if (revisionChanged || activeChanged) {
            renderTasks();
        }
        if (snapshot.lastOutcomeRevision == 0 || AutomationBus.IDLE.equals(state)) {
            updateAccessibilityStatus();
        }
    }

    private void renderTasks() {
        taskContainer.removeAllViews();
        int pending = 0;
        Set<String> currentIds = new HashSet<>();
        for (TaskStore.Task task : tasks) {
            currentIds.add(task.id);
            if (TaskStore.PENDING.equals(task.status)) {
                pending++;
            }
        }
        selectedIds.retainAll(currentIds);
        if (tasks.isEmpty()) {
            selectionMode = false;
            selectedIds.clear();
        }
        tvListSummary.setText("共 " + tasks.size() + " 个 · 待处理 " + pending + " 个");
        btnManage.setVisibility(tasks.isEmpty() ? View.GONE : View.VISIBLE);
        btnManage.setEnabled(!automationActive);
        btnManage.setText(selectionMode ? "完成" : "管理");
        tvListTip.setVisibility(tasks.isEmpty() || selectionMode ? View.GONE : View.VISIBLE);
        selectionBar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        normalActions.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        selectionActions.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        tvSelectionCount.setText("已选 " + selectedIds.size() + " 项");
        boolean allSelected = !tasks.isEmpty() && selectedIds.size() == tasks.size();
        btnSelectAll.setText(allSelected ? "取消全选" : "全选");
        btnSelectAll.setEnabled(!automationActive && !tasks.isEmpty());
        btnEditSelected.setEnabled(!automationActive && !selectedIds.isEmpty());
        btnDeleteSelected.setEnabled(!automationActive && !selectedIds.isEmpty());
        btnResetFailed.setEnabled(!automationActive && !tasks.isEmpty());
        btnClear.setEnabled(!automationActive && !tasks.isEmpty());

        if (tasks.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(22), dp(12), dp(16));

            TextView title = new TextView(this);
            title.setText("还没有号码");
            title.setTextColor(0xFF0F172A);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            empty.addView(title);

            TextView hint = new TextView(this);
            hint.setText("粘贴 ID 或导入文件；添加后可点击号码修改，\n也可以点击“管理”批量编辑或删除");
            hint.setGravity(Gravity.CENTER);
            hint.setTextColor(0xFF64748B);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hintParams.topMargin = dp(6);
            empty.addView(hint, hintParams);
            taskContainer.addView(empty);
            return;
        }

        int limit = Math.min(tasks.size(), MAX_RENDERED_TASKS);
        boolean folded = !selectionMode && tasksCollapsed && limit > COLLAPSED_TASK_COUNT;
        int shownLimit = folded ? COLLAPSED_TASK_COUNT : limit;
        for (int i = 0; i < shownLimit; i++) {
            taskContainer.addView(buildTaskRow(i + 1, tasks.get(i)));
        }
        if (tasks.size() > shownLimit) {
            TextView more = new TextView(this);
            more.setText(folded
                    ? "已折叠，仅显示前 " + COLLAPSED_TASK_COUNT + " 个（共 " + tasks.size() + " 个） · 点击展开全部"
                    : "收起列表");
            more.setTextColor(0xFF1E5BFF);
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            more.setGravity(Gravity.CENTER);
            more.setPadding(dp(8), dp(12), dp(8), dp(8));
            more.setClickable(true);
            more.setOnClickListener(v -> {
                tasksCollapsed = !tasksCollapsed;
                renderTasks();
            });
            taskContainer.addView(more);
        }
    }

    private View buildTaskRow(int index, TaskStore.Task task) {
        boolean selected = selectionMode && selectedIds.contains(task.id);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(selected
                ? R.drawable.bg_task_row_selected : R.drawable.bg_task_row);
        row.setClickable(true);
        row.setFocusable(true);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        if (selectionMode) {
            FrameLayout selector = new FrameLayout(this);
            selector.setBackgroundResource(R.drawable.bg_selection_circle);
            selector.setSelected(selected);
            selector.setContentDescription(selected ? "已选择" : "未选择");
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            selector.addView(check, new FrameLayout.LayoutParams(
                    dp(16), dp(16), Gravity.CENTER));
            top.addView(selector, new LinearLayout.LayoutParams(dp(24), dp(24)));
        } else {
            TextView indexView = new TextView(this);
            indexView.setText(String.valueOf(index));
            indexView.setTextColor(0xFF1E5BFF);
            indexView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            indexView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            indexView.setGravity(Gravity.CENTER);
            GradientDrawable indexBg = new GradientDrawable();
            indexBg.setColor(0xFFE4EDFF);
            indexBg.setShape(GradientDrawable.OVAL);
            indexView.setBackground(indexBg);
            top.addView(indexView, new LinearLayout.LayoutParams(dp(28), dp(28)));
        }

        TextView idView = new TextView(this);
        idView.setText(task.id);
        idView.setTextColor(0xFF0F172A);
        idView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        idView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams idParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        idParams.leftMargin = dp(10);
        top.addView(idView, idParams);

        TextView chip = new TextView(this);
        chip.setText(task.status);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        chip.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        int[] colors = statusColors(task.status);
        chip.setTextColor(colors[0]);
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(colors[1]);
        chipBg.setCornerRadius(dp(99));
        chip.setBackground(chipBg);
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        top.addView(chip);

        if (!selectionMode) {
            ImageView chevron = new ImageView(this);
            chevron.setImageResource(R.drawable.ic_chevron_right);
            chevron.setAlpha(0.8f);
            chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(
                    dp(18), dp(18));
            chevronParams.leftMargin = dp(2);
            top.addView(chevron, chevronParams);
        }
        row.addView(top);

        if (!TextUtils.isEmpty(task.detail)) {
            TextView detailView = new TextView(this);
            boolean failed = TaskStore.FAILED.equals(task.status);
            detailView.setText(failed ? "失败原因：" + task.detail : task.detail);
            detailView.setTextColor(failed ? 0xFFB42318 : 0xFF64748B);
            detailView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            detailParams.leftMargin = dp(selectionMode ? 34 : 38);
            detailParams.topMargin = dp(5);
            row.addView(detailView, detailParams);
        }

        if (!TextUtils.isEmpty(task.time)) {
            TextView timeView = new TextView(this);
            timeView.setText(task.time);
            timeView.setTextColor(0xFF94A3B8);
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            timeParams.leftMargin = dp(selectionMode ? 34 : 38);
            timeParams.topMargin = dp(3);
            row.addView(timeView, timeParams);
        }
        row.setOnClickListener(v -> {
            if (selectionMode) {
                toggleTaskSelection(task.id);
            } else {
                openSingleEditDialog(task);
            }
        });
        row.setOnLongClickListener(v -> {
            if (automationActive) {
                Toast.makeText(this, "任务运行中，请先暂停或停止后再修改列表",
                        Toast.LENGTH_SHORT).show();
                return true;
            }
            if (!selectionMode) {
                selectionMode = true;
                selectedIds.clear();
                selectedIds.add(task.id);
                renderTasks();
            }
            return true;
        });
        return row;
    }

    private int[] statusColors(String status) {
        if (TaskStore.SUCCESS.equals(status)) {
            return new int[]{0xFF137A4B, 0xFFDCFCE7};
        }
        if (TaskStore.ALREADY_FRIEND.equals(status)) {
            return new int[]{0xFF0F766E, 0xFFCCFBF1};
        }
        if (TaskStore.ALREADY_PENDING.equals(status)) {
            return new int[]{0xFF0A2B7A, 0xFFDDE7FF};
        }
        if (TaskStore.NOT_FOUND.equals(status)) {
            return new int[]{0xFF9A5B00, 0xFFFFF0CC};
        }
        if (TaskStore.FAILED.equals(status)) {
            return new int[]{0xFFBA1A1A, 0xFFFFE4E3};
        }
        if (TaskStore.PROCESSING.equals(status)) {
            return new int[]{0xFF1B5BFF, 0xFFDDE7FF};
        }
        return new int[]{0xFF5E6B7B, 0xFFEEF3FA};
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
