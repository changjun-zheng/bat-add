package com.batchadd.mobile;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import java.util.Locale;

public final class AccessibilityGuide {
    private static final String OPSTR_ACCESS_RESTRICTED_SETTINGS =
            "android:access_restricted_settings";
    private static final String STEP_SERVICE_LIST =
            "滑到页面最底部，展开“已下载的应用”“已安装的服务”“下载服务”或“已安装的应用”。";
    private static final String STEP_FIND_SERVICE =
            "找到“蝙蝠加友 · 自动加好友”（v1.2.0 及以前显示为“自动添加好友服务”）。";
    private static final String STEP_ENABLE_SERVICE =
            "打开该服务开关，并在系统弹窗中确认。";
    private static final String STEP_KEEP_ALIVE =
            "建议允许后台运行和“自启动”；首次运行时若系统弹出“蝙蝠加友想要打开蝙蝠聊天”，请选择“始终允许”。";

    public static final class DeviceGuide {
        public final String brandLabel;
        public final String intro;
        public final String[] steps;
        public final String restrictedNote;

        DeviceGuide(String brandLabel, String intro, String[] steps, String restrictedNote) {
            this.brandLabel = brandLabel;
            this.intro = intro;
            this.steps = steps;
            this.restrictedNote = restrictedNote == null ? "" : restrictedNote;
        }
    }

    private AccessibilityGuide() {
    }

    public static DeviceGuide forDevice(Context context) {
        String maker = (safe(Build.MANUFACTURER) + " " + safe(Build.BRAND)
                + " " + safe(Build.MODEL)).toLowerCase(Locale.ROOT);
        boolean needsUnlock = needsRestrictedSettingsUnlock(context);
        String restricted = restrictedNote(needsUnlock);

        if (containsAny(maker, "xiaomi", "redmi", "poco", "miui", "hyperos")) {
            return new DeviceGuide(
                    "小米 / Redmi（MIUI / HyperOS）",
                    "已识别你的手机为小米系系统，按下面步骤开启即可。",
                    buildSteps("设置 → 更多设置 → 无障碍", needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "oppo", "oneplus", "realme", "coloros", "oplus")) {
            return new DeviceGuide(
                    "OPPO / 一加 / realme（ColorOS / realme UI）",
                    "已识别你的手机为 ColorOS / realme UI 系统，按下面步骤开启即可。",
                    buildSteps(colorosPath(), needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "honor", "magicos")) {
            return new DeviceGuide(
                    "荣耀（MagicOS）",
                    "已识别你的手机为荣耀 MagicOS，按下面步骤开启即可。",
                    buildSteps("设置 → 辅助功能 → 无障碍（旧版可能叫“智能辅助 → 无障碍”）", needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "huawei", "harmonyos", "emui")) {
            return new DeviceGuide(
                    "华为（HarmonyOS / EMUI）",
                    "已识别你的手机为华为 HarmonyOS / EMUI，按下面步骤开启即可。",
                    buildSteps("设置 → 辅助功能 → 无障碍（很旧的 EMUI 可能叫“智能辅助 → 无障碍”）", needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "vivo", "iqoo", "originos", "funtouch")) {
            return new DeviceGuide(
                    "vivo / iQOO（OriginOS）",
                    "已识别你的手机为 vivo 系系统，按下面步骤开启即可。",
                    buildSteps("设置 → 快捷与辅助 → 无障碍（旧版系统找“设置 → 更多设置 → 无障碍”）", needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "samsung", "one ui")) {
            return new DeviceGuide(
                    "三星（One UI）",
                    "已识别你的手机为三星 One UI，按下面步骤开启即可。",
                    buildSteps("设置 → 辅助功能", needsUnlock),
                    restricted
            );
        }
        if (containsAny(maker, "meizu", "flyme")) {
            return new DeviceGuide(
                    "魅族（Flyme）",
                    "已识别你的手机为魅族 Flyme，按下面步骤开启即可。",
                    buildSteps("设置 → 辅助功能 → 无障碍", needsUnlock),
                    restricted
            );
        }
        return new DeviceGuide(
                "Android",
                "不同品牌的入口名称可能略有不同，通常在“无障碍”页面中。",
                buildSteps("设置 → 无障碍（部分系统叫“辅助功能”）", needsUnlock),
                restricted
        );
    }

    private static String colorosPath() {
        int sdk = Build.VERSION.SDK_INT;
        if (sdk >= 35) {
            return "设置 → 辅助功能 → 无障碍";
        }
        if (sdk == 34) {
            return "设置 → 辅助功能 → 无障碍（若没有，再到“其他设置 → 无障碍”）";
        }
        if (sdk == 33) {
            return "设置 → 其他设置 → 无障碍";
        }
        if (sdk >= 31) {
            return "设置 → 系统设置 → 无障碍";
        }
        return "设置 → 其他设置 / 系统设置 → 无障碍";
    }

    private static String restrictedNote(boolean needsUnlock) {
        if (needsUnlock) {
            return "系统检测到本应用尚未允许“受限设置”。请先完成第 1 步；"
                    + "如果应用信息页没有“允许受限设置”，先到无障碍页点一次本服务触发系统提示，"
                    + "再返回应用信息页操作。";
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return "如果无障碍列表里看不到本应用：打开应用信息，查看右上角是否有"
                    + "“允许受限设置”。部分系统需要先在无障碍页点一次本服务，"
                    + "触发受限提示后才会出现这个菜单。";
        }
        return "";
    }

    public static boolean needsRestrictedSettingsUnlock(Context context) {
        if (Build.VERSION.SDK_INT < 33) {
            return false;
        }
        try {
            PackageManager packageManager = context.getPackageManager();
            InstallSourceInfo info = packageManager.getInstallSourceInfo(
                    context.getPackageName());
            String installer = info == null
                    ? "" : safe(info.getInstallingPackageName());
            String initiator = info == null
                    ? "" : safe(info.getInitiatingPackageName());
            if (installer.isEmpty()) {
                return false;
            }
            if (isTrustedStorePackage(installer) || isTrustedStorePackage(initiator)) {
                return false;
            }
            AppOpsManager appOps = (AppOpsManager) context.getSystemService(
                    Context.APP_OPS_SERVICE);
            if (appOps == null) {
                return true;
            }
            int mode = appOps.unsafeCheckOpNoThrow(
                    OPSTR_ACCESS_RESTRICTED_SETTINGS,
                    Process.myUid(),
                    context.getPackageName()
            );
            return mode != AppOpsManager.MODE_ALLOWED;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isTrustedStorePackage(String packageName) {
        String lower = packageName == null
                ? "" : packageName.trim().toLowerCase(Locale.ROOT);
        return "com.android.vending".equals(lower)
                || "com.xiaomi.market".equals(lower)
                || "com.heytap.market".equals(lower)
                || "com.huawei.appmarket".equals(lower)
                || "com.bbk.appstore".equals(lower)
                || "com.sec.android.app.samsungapps".equals(lower)
                || "com.meizu.mstore".equals(lower);
    }

    private static String[] buildSteps(String pathHint, boolean needsUnlock) {
        String[] base = {
                "打开系统无障碍页面：点击下方“打开无障碍设置”，或手动进入 " + pathHint + "。",
                STEP_SERVICE_LIST,
                STEP_FIND_SERVICE,
                STEP_ENABLE_SERVICE,
                STEP_KEEP_ALIVE
        };
        if (!needsUnlock) {
            return base;
        }
        String[] result = new String[base.length + 1];
        result[0] = "先允许“受限设置”：点击“第 1 步：打开应用信息”，"
                + "在应用信息页右上角菜单选择“允许受限设置”。";
        result[1] = "返回本页，点击“第 2 步：打开无障碍设置”，或手动进入 " + pathHint + "。";
        System.arraycopy(base, 1, result, 2, base.length - 1);
        return result;
    }

    public static boolean openAccessibilitySettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return true;
        } catch (Exception ignored) {
        }
        try {
            Intent intent = new Intent(Settings.ACTION_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean openAppDetails(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException ignored) {
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static ComponentName serviceComponent(Context context) {
        return new ComponentName(context, AddAccessibilityService.class);
    }

    private static boolean containsAny(String text, String... keys) {
        for (String key : keys) {
            if (text.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
