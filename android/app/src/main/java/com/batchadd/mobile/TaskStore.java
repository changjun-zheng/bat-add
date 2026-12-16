package com.batchadd.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class TaskStore {
    public static final String PENDING = "待处理";
    public static final String PROCESSING = "处理中";
    public static final String SUCCESS = "已发送申请";
    public static final String ALREADY_FRIEND = "已是好友";
    public static final String ALREADY_PENDING = "已申请过";
    public static final String NOT_FOUND = "未找到";
    public static final String FAILED = "失败";
    public static final String SKIPPED = "已跳过";

    private static final String PREFS = "batchadd_mobile";
    private static final String KEY_TASKS = "tasks";
    private static final String KEY_INTERVAL = "interval";
    private static final String KEY_MESSAGE = "message";
    private static final String KEY_DRY_RUN = "dry_run";
    private static final String KEY_RISK_COOLDOWN_UNTIL = "risk_cooldown_until";
    private static final String KEY_RISK_DAY = "risk_day";
    private static final String KEY_RISK_DAY_COUNT = "risk_day_count";
    public static final int RISK_DAY_LIMIT = 3;
    private static final Pattern ID_PATTERN = Pattern.compile("^\\d{4,15}$");
    private static final Pattern SPLIT_PATTERN = Pattern.compile("[\\s,;，；、]+");

    private TaskStore() {
    }

    public static class Task {
        public String id;
        public String status;
        public String detail;
        public String time;

        public Task(String id) {
            this(id, PENDING, "", "");
        }

        public Task(String id, String status, String detail, String time) {
            this.id = id;
            this.status = status;
            this.detail = detail == null ? "" : detail;
            this.time = time == null ? "" : time;
        }
    }

    public static class Settings {
        public int interval = 10;
        public String message = "";
        public boolean dryRun = false;
    }

    public static class ParseResult {
        public final List<String> ids = new ArrayList<>();
        public final List<String> invalid = new ArrayList<>();
        public int duplicates = 0;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized List<Task> loadTasks(Context context) {
        List<Task> tasks = new ArrayList<>();
        String raw = prefs(context).getString(KEY_TASKS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            Set<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String id = obj.optString("id", "").trim();
                if (id.isEmpty() || seen.contains(id)) {
                    continue;
                }
                seen.add(id);
                String status = obj.optString("status", PENDING);
                tasks.add(new Task(
                        id,
                        status.isEmpty() ? PENDING : status,
                        obj.optString("detail", ""),
                        obj.optString("time", "")
                ));
            }
        } catch (Exception ignored) {
        }
        return tasks;
    }

    public static synchronized void saveTasks(Context context, List<Task> tasks) {
        JSONArray array = new JSONArray();
        for (Task task : tasks) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", task.id);
                obj.put("status", task.status);
                obj.put("detail", task.detail);
                obj.put("time", task.time);
                array.put(obj);
            } catch (Exception ignored) {
            }
        }
        prefs(context).edit().putString(KEY_TASKS, array.toString()).apply();
    }

    public static synchronized Settings loadSettings(Context context) {
        SharedPreferences sp = prefs(context);
        Settings settings = new Settings();
        settings.interval = clampInterval(sp.getInt(KEY_INTERVAL, 10));
        String message = sp.getString(KEY_MESSAGE, "");
        settings.message = message.length() > 50 ? message.substring(0, 50) : message;
        settings.dryRun = sp.getBoolean(KEY_DRY_RUN, false);
        return settings;
    }

    public static synchronized void saveSettings(Context context, Settings settings) {
        prefs(context).edit()
                .putInt(KEY_INTERVAL, clampInterval(settings.interval))
                .putString(KEY_MESSAGE, settings.message == null ? "" : settings.message)
                .putBoolean(KEY_DRY_RUN, settings.dryRun)
                .apply();
    }

    public static int clampInterval(int value) {
        return Math.max(3, Math.min(3600, value));
    }

    public static synchronized long loadRiskCooldownUntil(Context context) {
        return prefs(context).getLong(KEY_RISK_COOLDOWN_UNTIL, 0L);
    }

    public static synchronized void saveRiskCooldownUntil(Context context, long until) {
        prefs(context).edit().putLong(KEY_RISK_COOLDOWN_UNTIL, until).apply();
    }

    public static synchronized int loadRiskDayCount(Context context) {
        SharedPreferences sp = prefs(context);
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        if (!today.equals(sp.getString(KEY_RISK_DAY, ""))) {
            return 0;
        }
        return sp.getInt(KEY_RISK_DAY_COUNT, 0);
    }

    public static synchronized int bumpRiskDayCount(Context context) {
        SharedPreferences sp = prefs(context);
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());
        int count = today.equals(sp.getString(KEY_RISK_DAY, ""))
                ? sp.getInt(KEY_RISK_DAY_COUNT, 0) : 0;
        count++;
        sp.edit()
                .putString(KEY_RISK_DAY, today)
                .putInt(KEY_RISK_DAY_COUNT, count)
                .apply();
        return count;
    }

    public static int normalizeStaleProcessing(List<Task> tasks) {
        int changed = 0;
        for (Task task : tasks) {
            if (PROCESSING.equals(task.status)) {
                task.status = PENDING;
                task.detail = "";
                task.time = "";
                changed++;
            }
        }
        return changed;
    }

    public static boolean isFailedStatus(String status) {
        return FAILED.equals(status) || NOT_FOUND.equals(status) || SKIPPED.equals(status);
    }

    public static boolean isFinishedStatus(String status) {
        return SUCCESS.equals(status)
                || ALREADY_FRIEND.equals(status)
                || ALREADY_PENDING.equals(status)
                || NOT_FOUND.equals(status)
                || FAILED.equals(status)
                || SKIPPED.equals(status);
    }

    public static ParseResult parseIds(String text, Set<String> existing) {
        ParseResult result = new ParseResult();
        Set<String> seen = new LinkedHashSet<>();
        if (existing != null) {
            seen.addAll(existing);
        }
        if (text != null) {
            String clean = text.replace("\uFEFF", "");
            for (String token : SPLIT_PATTERN.split(clean)) {
                String value = token.trim();
                if (value.isEmpty()) {
                    continue;
                }
                if (!ID_PATTERN.matcher(value).matches()) {
                    result.invalid.add(value);
                    continue;
                }
                if (!seen.add(value)) {
                    result.duplicates++;
                    continue;
                }
                result.ids.add(value);
            }
        }
        return result;
    }

    public static boolean isValidId(String value) {
        return value != null && ID_PATTERN.matcher(value.trim()).matches();
    }

    public static List<String> splitInputTokens(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) {
            return tokens;
        }
        String clean = text.replace("\uFEFF", "");
        for (String token : SPLIT_PATTERN.split(clean)) {
            String value = token.trim();
            if (!value.isEmpty()) {
                tokens.add(value);
            }
        }
        return tokens;
    }

    public static String nowTime() {
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
    }
}
