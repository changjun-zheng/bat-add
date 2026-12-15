package com.batchadd.mobile;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HomeActivity extends AppCompatActivity {
    private static final int REQUEST_IMPORT = 1001;
    private static final int MAX_RENDERED_TASKS = 150;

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
    private MaterialButton btnAddIds;
    private MaterialButton btnImport;
    private MaterialButton btnResetFailed;
    private MaterialButton btnClear;
    private MaterialButton btnStart;
    private MaterialButton btnPause;
    private MaterialButton btnStop;

    private List<TaskStore.Task> tasks = new ArrayList<>();
    private int lastTaskRevision = -1;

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
        AutomationBus.setListener(busListener);
        if (!AutomationBus.IDLE.equals(snapshot.state)) {
            navBottom.setSelectedItemId(R.id.nav_run);
        }
        applySnapshot(snapshot, AutomationBus.logs());
    }

    @Override
    protected void onPause() {
        saveSettingsFromUi();
        AutomationBus.setListener(null);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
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
        updateVersionLabel();

        btnOpenAccessibility = findViewById(R.id.btnOpenAccessibility);
        btnOpenAccessibilityFull = findViewById(R.id.btnOpenAccessibilityFull);
        btnAddIds = findViewById(R.id.btnAddIds);
        btnImport = findViewById(R.id.btnImport);
        btnResetFailed = findViewById(R.id.btnResetFailed);
        btnClear = findViewById(R.id.btnClear);
        btnStart = findViewById(R.id.btnStart);
        btnPause = findViewById(R.id.btnPause);
        btnStop = findViewById(R.id.btnStop);
    }

    private void setupListeners() {
        navBottom.setOnItemSelectedListener(item -> {
            switchTab(item.getItemId());
            return true;
        });
        btnOpenAccessibility.setOnClickListener(v -> showEnableAccessibilityDialog());
        btnOpenAccessibilityFull.setOnClickListener(v -> showEnableAccessibilityDialog());
        btnAddIds.setOnClickListener(v -> addIdsFromInput());
        btnImport.setOnClickListener(v -> chooseImportFile());
        tvImportHint.setOnClickListener(v -> showImportRulesDialog());
        btnResetFailed.setOnClickListener(v -> resetFailedTasks());
        btnClear.setOnClickListener(v -> confirmClearTasks());
        btnStart.setOnClickListener(v -> startAutomation());
        btnPause.setOnClickListener(v -> AddAccessibilityService.togglePause());
        btnStop.setOnClickListener(v -> AddAccessibilityService.requestStop());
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
        try {
            String version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
            tvVersion.setText(getString(R.string.app_name) + "  v" + version);
        } catch (Exception ignored) {
            tvVersion.setText(R.string.app_name);
        }
    }

    private void showEnableAccessibilityDialog() {
        new AlertDialog.Builder(this)
                .setTitle("开启无障碍服务")
                .setMessage(
                        "在系统“无障碍 / 已安装的服务”列表中找到：\n\n"
                                + "蝙蝠加友 → 自动添加好友服务\n\n"
                                + "打开开关即可。\n\n"
                                + "如果系统提示“受限设置”：请先进入系统“应用信息”页，点击右上角菜单选择“允许受限设置”，再回来开启。"
                )
                .setPositiveButton("去设置", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Exception exc) {
                        Toast.makeText(this, "无法打开无障碍设置，请手动到系统设置中开启",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private boolean isAccessibilityEnabled() {
        try {
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(enabled)) {
                return false;
            }
            ComponentName component = new ComponentName(this, AddAccessibilityService.class);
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
            btnOpenAccessibilityFull.setText("去开启无障碍服务");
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
        new AlertDialog.Builder(this)
                .setTitle("清空列表")
                .setMessage("确定清空列表中的 " + tasks.size() + " 个号码及结果吗？")
                .setPositiveButton("清空", (dialog, which) -> {
                    tasks.clear();
                    TaskStore.saveTasks(this, tasks);
                    renderTasks();
                    Toast.makeText(this, "已清空号码列表", Toast.LENGTH_SHORT).show();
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

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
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
        new AlertDialog.Builder(this)
                .setTitle("导入失败")
                .setMessage(message + "\n\n支持格式：TXT、CSV、XLSX、DOCX，文件最大 10MB。")
                .setPositiveButton("查看导入规则", (dialog, which) -> showImportRulesDialog())
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showImportRulesDialog() {
        new AlertDialog.Builder(this)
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

        String batPackage = BatChatTarget.resolveInstalledPackage(this);
        Intent launchBat = batPackage == null
                ? null : getPackageManager().getLaunchIntentForPackage(batPackage);
        if (launchBat == null) {
            new AlertDialog.Builder(this)
                    .setTitle("未安装蝙蝠聊天")
                    .setMessage("手机上没有检测到受支持的蝙蝠聊天，请先安装并登录后再使用。")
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
            launchBat.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launchBat);
        } catch (Exception exc) {
            AddAccessibilityService.requestStop();
            Toast.makeText(this, "无法打开蝙蝠聊天：" + exc.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void applySnapshot(AutomationBus.Snapshot snapshot, List<String> logs) {
        String state = snapshot.state == null ? AutomationBus.IDLE : snapshot.state;
        boolean active = !AutomationBus.IDLE.equals(state);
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
                    ? "；完成后点击“继续”"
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
            } else {
                tvRunStep.setText("请查看运行记录或重新开始任务");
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
        btnPause.setText((AutomationBus.PAUSED.equals(state) || AutomationBus.PAUSING.equals(state))
                ? "继续" : "暂停");

        tilIds.setEnabled(!active);
        etIds.setEnabled(!active);
        btnAddIds.setEnabled(!active);
        btnImport.setEnabled(!active);
        btnResetFailed.setEnabled(!active);
        btnClear.setEnabled(!active);
        tilInterval.setEnabled(!active);
        etInterval.setEnabled(!active);
        tilMessage.setEnabled(!active);
        etMessage.setEnabled(!active);
        switchDryRun.setEnabled(!active);

        if (snapshot.taskRevision != lastTaskRevision) {
            lastTaskRevision = snapshot.taskRevision;
            tasks = TaskStore.loadTasks(this);
            renderTasks();
        }
        if (snapshot.lastOutcomeRevision == 0 || AutomationBus.IDLE.equals(state)) {
            updateAccessibilityStatus();
        }
    }

    private void renderTasks() {
        taskContainer.removeAllViews();
        int pending = 0;
        int finished = 0;
        for (TaskStore.Task task : tasks) {
            if (TaskStore.PENDING.equals(task.status)) {
                pending++;
            }
            if (TaskStore.isFinishedStatus(task.status)) {
                finished++;
            }
        }
        tvListSummary.setText("共 " + tasks.size() + " 个 · 待处理 " + pending + " 个");

        if (tasks.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(24), dp(12), dp(18));

            TextView title = new TextView(this);
            title.setText("还没有号码");
            title.setTextColor(0xFF111827);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            empty.addView(title);

            TextView hint = new TextView(this);
            hint.setText("在上方粘贴 ID 后点击“添加到列表”");
            hint.setTextColor(0xFF5E6B7B);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hintParams.topMargin = dp(4);
            empty.addView(hint, hintParams);
            taskContainer.addView(empty);
            return;
        }

        int limit = Math.min(tasks.size(), MAX_RENDERED_TASKS);
        for (int i = 0; i < limit; i++) {
            taskContainer.addView(buildTaskRow(i + 1, tasks.get(i)));
        }
        if (tasks.size() > limit) {
            TextView more = new TextView(this);
            more.setText("仅显示前 " + limit + " 个，共 " + tasks.size() + " 个；其余号码仍会按顺序处理");
            more.setTextColor(0xFF5E6B7B);
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            more.setGravity(Gravity.CENTER);
            more.setPadding(dp(8), dp(10), dp(8), dp(4));
            taskContainer.addView(more);
        }
    }

    private View buildTaskRow(int index, TaskStore.Task task) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rowBg = new GradientDrawable();
        rowBg.setColor(0xFFF8FAFD);
        rowBg.setCornerRadius(dp(14));
        rowBg.setStroke(dp(1), 0xFFE5EBF4);
        row.setBackground(rowBg);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView indexView = new TextView(this);
        indexView.setText(String.valueOf(index));
        indexView.setTextColor(0xFF1B5BFF);
        indexView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        indexView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        indexView.setGravity(Gravity.CENTER);
        GradientDrawable indexBg = new GradientDrawable();
        indexBg.setColor(0xFFDDE7FF);
        indexBg.setShape(GradientDrawable.OVAL);
        indexView.setBackground(indexBg);
        top.addView(indexView, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView idView = new TextView(this);
        idView.setText(task.id);
        idView.setTextColor(0xFF111827);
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
        row.addView(top);

        if (!TextUtils.isEmpty(task.detail)) {
            TextView detailView = new TextView(this);
            detailView.setText(task.detail);
            detailView.setTextColor(0xFF5E6B7B);
            detailView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            detailParams.leftMargin = dp(38);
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
            timeParams.leftMargin = dp(38);
            timeParams.topMargin = dp(3);
            row.addView(timeView, timeParams);
        }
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
