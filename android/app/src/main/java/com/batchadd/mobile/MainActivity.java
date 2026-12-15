package com.batchadd.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQUEST_IMPORT = 1001;
    private static final int MAX_RENDERED_TASKS = 150;

    private EditText etIds;
    private EditText etInterval;
    private EditText etMessage;
    private CheckBox cbDryRun;
    private TextView tvAccessibilityStatus;
    private TextView tvListSummary;
    private TextView tvRunStatus;
    private TextView tvStep;
    private TextView tvLog;
    private ProgressBar progressBar;
    private LinearLayout taskContainer;
    private Button btnOpenAccessibility;
    private Button btnAddIds;
    private Button btnImport;
    private Button btnResetFailed;
    private Button btnClear;
    private Button btnStart;
    private Button btnPause;
    private Button btnStop;

    private List<TaskStore.Task> tasks = new ArrayList<>();
    private int lastTaskRevision = -1;
    private long lastLogCount = -1;
    private String lastLogsText = "";
    private String lastUiState = "";

    private final AutomationBus.Listener busListener =
            (snapshot, logs) -> applySnapshot(snapshot, logs);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();
        setupListeners();
        loadSettingsIntoUi();

        tasks = TaskStore.loadTasks(this);
        renderTasks();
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
        applySnapshot(snapshot, AutomationBus.logs());
    }

    @Override
    protected void onPause() {
        AutomationBus.setListener(null);
        super.onPause();
    }

    private void bindViews() {
        etIds = findViewById(R.id.etIds);
        etInterval = findViewById(R.id.etInterval);
        etMessage = findViewById(R.id.etMessage);
        cbDryRun = findViewById(R.id.cbDryRun);
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus);
        tvListSummary = findViewById(R.id.tvListSummary);
        tvRunStatus = findViewById(R.id.tvRunStatus);
        tvStep = findViewById(R.id.tvStep);
        tvLog = findViewById(R.id.tvLog);
        progressBar = findViewById(R.id.progressBar);
        taskContainer = findViewById(R.id.taskContainer);
        btnOpenAccessibility = findViewById(R.id.btnOpenAccessibility);
        btnAddIds = findViewById(R.id.btnAddIds);
        btnImport = findViewById(R.id.btnImport);
        btnResetFailed = findViewById(R.id.btnResetFailed);
        btnClear = findViewById(R.id.btnClear);
        btnStart = findViewById(R.id.btnStart);
        btnPause = findViewById(R.id.btnPause);
        btnStop = findViewById(R.id.btnStop);
    }

    private void setupListeners() {
        btnOpenAccessibility.setOnClickListener(v -> showEnableAccessibilityDialog());
        btnAddIds.setOnClickListener(v -> addIdsFromInput());
        btnImport.setOnClickListener(v -> chooseImportFile());
        btnResetFailed.setOnClickListener(v -> resetFailedTasks());
        btnClear.setOnClickListener(v -> confirmClearTasks());
        btnStart.setOnClickListener(v -> startAutomation());
        btnPause.setOnClickListener(v -> AddAccessibilityService.togglePause());
        btnStop.setOnClickListener(v -> AddAccessibilityService.requestStop());
    }

    private void loadSettingsIntoUi() {
        TaskStore.Settings settings = TaskStore.loadSettings(this);
        etInterval.setText(String.valueOf(settings.interval));
        etMessage.setText(settings.message);
        cbDryRun.setChecked(settings.dryRun);
    }

    private void showEnableAccessibilityDialog() {
        new AlertDialog.Builder(this)
                .setTitle("开启无障碍服务")
                .setMessage(
                        "在系统“无障碍 / 已安装的服务”列表中找到：\n\n"
                                + "蝙蝠加友 → 自动添加好友服务\n\n"
                                + "打开开关即可。\n\n"
                                + "如果系统提示“受限设置”：请先返回桌面，长按本应用图标进入“应用信息”，点击右上角菜单选择“允许受限设置”，再回来开启。"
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
            tvAccessibilityStatus.setText("已开启");
            tvAccessibilityStatus.setTextColor(0xFF15803D);
            btnOpenAccessibility.setText("无障碍服务已开启");
        } else if (enabled) {
            tvAccessibilityStatus.setText("正在连接…");
            tvAccessibilityStatus.setTextColor(0xFFB45309);
            btnOpenAccessibility.setText("重新打开无障碍设置");
        } else {
            tvAccessibilityStatus.setText("未开启");
            tvAccessibilityStatus.setTextColor(0xFFB91C1C);
            btnOpenAccessibility.setText("去开启无障碍服务");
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
                "已添加 " + parsed.ids.size() + " 个（重复 " + parsed.duplicates
                        + " 个，无效 " + parsed.invalid.size() + " 个）",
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
                "text/plain", "text/csv", "text/comma-separated-values", "application/csv"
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
        try {
            String content = readTextFromUri(uri);
            etIds.setText(content);
            Toast.makeText(this, "已读取文件内容，请点击“添加到列表”", Toast.LENGTH_SHORT).show();
        } catch (Exception exc) {
            Toast.makeText(this, "读取文件失败：" + exc.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String readTextFromUri(Uri uri) throws Exception {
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
                if (total > 2 * 1024 * 1024) {
                    throw new IllegalStateException("文件过大（仅支持 2MB 以内文本）");
                }
                output.write(buffer, 0, read);
            }
            byte[] bytes = output.toByteArray();
            String text;
            try {
                text = StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes))
                        .toString();
            } catch (CharacterCodingException exc) {
                text = new String(bytes, Charset.forName("GB18030"));
            }
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            return text;
        }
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

        String message = etMessage.getText().toString().trim();
        if (message.length() > 50) {
            message = message.substring(0, 50);
            etMessage.setText(message);
        }
        TaskStore.Settings settings = new TaskStore.Settings();
        settings.interval = interval;
        settings.message = message;
        settings.dryRun = cbDryRun.isChecked();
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
            tvRunStatus.setText("正在运行");
            tvRunStatus.setTextColor(0xFF1D4ED8);
            String subtitle = snapshot.step == null ? "" : snapshot.step;
            if (!TextUtils.isEmpty(snapshot.countdown)) {
                subtitle = subtitle.isEmpty() ? snapshot.countdown : subtitle + " · " + snapshot.countdown;
            }
            tvStep.setText(subtitle);
        } else if (AutomationBus.PAUSING.equals(state)) {
            tvRunStatus.setText("正在暂停…");
            tvRunStatus.setTextColor(0xFFB45309);
            tvStep.setText(snapshot.step);
        } else if (AutomationBus.PAUSED.equals(state)) {
            tvRunStatus.setText("已暂停");
            tvRunStatus.setTextColor(0xFFB45309);
            tvStep.setText((snapshot.step == null ? "" : snapshot.step) + "；点击“继续”恢复运行");
        } else if (AutomationBus.STOPPING.equals(state)) {
            tvRunStatus.setText("正在停止…");
            tvRunStatus.setTextColor(0xFFB45309);
            tvStep.setText("正在收尾，当前号码保留为待处理");
        } else {
            String headline = snapshot.step;
            if (TextUtils.isEmpty(headline) || "无障碍服务已开启".equals(headline)
                    || "准备就绪".equals(headline)) {
                headline = "准备就绪";
            }
            tvRunStatus.setText(headline);
            tvRunStatus.setTextColor(0xFF0F172A);
            tvStep.setText("点击“开始自动添加”后，程序会自动跳转到蝙蝠聊天");
        }

        int total = Math.max(0, snapshot.total);
        int done = Math.max(0, Math.min(snapshot.done, total));
        progressBar.setMax(Math.max(1, total));
        progressBar.setProgress(total == 0 ? 0 : done);

        btnStart.setEnabled(!active);
        btnPause.setEnabled(running);
        btnStop.setEnabled(running);
        btnPause.setText((AutomationBus.PAUSED.equals(state) || AutomationBus.PAUSING.equals(state))
                ? "继续" : "暂停");

        etIds.setEnabled(!active);
        btnAddIds.setEnabled(!active);
        btnImport.setEnabled(!active);
        btnResetFailed.setEnabled(!active);
        btnClear.setEnabled(!active);
        etInterval.setEnabled(!active);
        etMessage.setEnabled(!active);
        cbDryRun.setEnabled(!active);
        btnOpenAccessibility.setEnabled(!active);

        if (snapshot.taskRevision != lastTaskRevision) {
            lastTaskRevision = snapshot.taskRevision;
            tasks = TaskStore.loadTasks(this);
            renderTasks();
        }

        if (snapshot.lastOutcomeRevision == 0 || AutomationBus.IDLE.equals(state)) {
            updateAccessibilityStatus();
        }

        long logSignature = logs == null ? 0 : logs.size();
        String newLogsText = logs == null || logs.isEmpty()
                ? "暂无日志"
                : joinLastLines(logs, 8);
        if (logSignature != lastLogCount || !newLogsText.equals(lastLogsText)) {
            lastLogCount = logSignature;
            lastLogsText = newLogsText;
            tvLog.setText(newLogsText);
        }
        lastUiState = state;
    }

    private String joinLastLines(List<String> logs, int count) {
        int from = Math.max(0, logs.size() - count);
        StringBuilder builder = new StringBuilder();
        for (int i = from; i < logs.size(); i++) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(logs.get(i));
        }
        return builder.toString();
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
        tvListSummary.setText("共 " + tasks.size() + " 个 · 待处理 " + pending + " 个 · 已完成 " + finished + " 个");

        if (tasks.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有号码\n在上方粘贴 ID 后点击“添加到列表”");
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(0xFF64748B);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            empty.setPadding(dp(12), dp(26), dp(12), dp(26));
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
            more.setTextColor(0xFF64748B);
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            more.setGravity(Gravity.CENTER);
            more.setPadding(dp(8), dp(12), dp(8), dp(4));
            taskContainer.addView(more);
        }
    }

    private View buildTaskRow(int index, TaskStore.Task task) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_row);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView idView = new TextView(this);
        idView.setText((index) + ".  " + task.id);
        idView.setTextColor(0xFF0F172A);
        idView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        idView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        top.addView(idView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chip = new TextView(this);
        chip.setText(task.status);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        chip.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        int[] colors = statusColors(task.status);
        chip.setTextColor(colors[0]);
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(colors[1]);
        chipBg.setCornerRadius(dp(11));
        chip.setBackground(chipBg);
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        top.addView(chip);
        row.addView(top);

        if (!TextUtils.isEmpty(task.detail)) {
            TextView detailView = new TextView(this);
            detailView.setText(task.detail);
            detailView.setTextColor(0xFF64748B);
            detailView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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
            timeParams.topMargin = dp(3);
            row.addView(timeView, timeParams);
        }
        return row;
    }

    private int[] statusColors(String status) {
        if (TaskStore.SUCCESS.equals(status)) {
            return new int[]{0xFF15803D, 0xFFDCFCE7};
        }
        if (TaskStore.ALREADY_FRIEND.equals(status)) {
            return new int[]{0xFF0F766E, 0xFFCCFBF1};
        }
        if (TaskStore.ALREADY_PENDING.equals(status)) {
            return new int[]{0xFF4338CA, 0xFFE0E7FF};
        }
        if (TaskStore.NOT_FOUND.equals(status)) {
            return new int[]{0xFFB45309, 0xFFFEF3C7};
        }
        if (TaskStore.FAILED.equals(status)) {
            return new int[]{0xFFB91C1C, 0xFFFEE2E2};
        }
        if (TaskStore.PROCESSING.equals(status)) {
            return new int[]{0xFF2563EB, 0xFFDBEAFE};
        }
        return new int[]{0xFF64748B, 0xFFF1F5F9};
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
