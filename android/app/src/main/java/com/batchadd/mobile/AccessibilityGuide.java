package com.batchadd.mobile;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.util.Locale;

public final class AccessibilityGuide {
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

    public static DeviceGuide forDevice() {
        String maker = (safe(Build.MANUFACTURER) + " " + safe(Build.BRAND)
                + " " + safe(Build.MODEL)).toLowerCase(Locale.ROOT);
        String restricted = Build.VERSION.SDK_INT >= 33
                ? "如果系统提示“受限设置”，请打开应用信息，点击右上角菜单，选择“允许受限设置”后再回来开启服务。"
                : "";

        if (containsAny(maker, "xiaomi", "redmi", "poco", "miui", "hyperos")) {
            return new DeviceGuide(
                    "小米 / Redmi（MIUI / HyperOS）",
                    "已识别你的手机为小米系系统，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，进入系统无障碍页面。",
                            "进入“已安装的服务”或“已下载的应用”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    Build.VERSION.SDK_INT >= 33
                            ? "如果系统提示“受限设置”：打开应用信息 → 右上角菜单 → 允许受限设置 → 返回无障碍页面开启服务。"
                            : "如果找不到“蝙蝠加友”，请确认已允许本应用显示在无障碍服务列表中。"
            );
        }
        if (containsAny(maker, "oppo", "oneplus", "realme", "coloros")) {
            return new DeviceGuide(
                    "OPPO / 一加 / realme（ColorOS）",
                    "已识别你的手机为 ColorOS 系统，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，或进入 设置 → 其他设置 / 系统设置 → 无障碍。",
                            "进入“已安装的服务”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    restricted
            );
        }
        if (containsAny(maker, "huawei", "honor", "harmonyos", "emui")) {
            return new DeviceGuide(
                    "华为 / 荣耀（HarmonyOS / EMUI / MagicOS）",
                    "已识别你的手机为华为或荣耀系统，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，或进入 设置 → 辅助功能 → 无障碍。",
                            "进入“已安装的服务”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    restricted
            );
        }
        if (containsAny(maker, "vivo", "iqoo", "originos", "funtouch")) {
            return new DeviceGuide(
                    "vivo / iQOO（OriginOS）",
                    "已识别你的手机为 vivo 系系统，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，或进入 设置 → 快捷与辅助 → 无障碍。",
                            "进入“已安装的服务”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    restricted
            );
        }
        if (maker.contains("samsung")) {
            return new DeviceGuide(
                    "三星（One UI）",
                    "已识别你的手机为三星 One UI，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，或进入 设置 → 辅助功能。",
                            "进入“已安装的应用”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    restricted
            );
        }
        if (containsAny(maker, "meizu", "flyme")) {
            return new DeviceGuide(
                    "魅族（Flyme）",
                    "已识别你的手机为魅族 Flyme，按下面步骤开启即可。",
                    new String[]{
                            "点击“打开无障碍设置”，或进入 设置 → 辅助功能 → 无障碍。",
                            "进入“已安装的服务”。",
                            "找到“蝙蝠加友”。",
                            "打开“自动添加好友服务”，并确认系统提示。"
                    },
                    restricted
            );
        }
        return new DeviceGuide(
                "Android",
                "不同品牌的入口名称可能略有不同，通常在“无障碍”页面中。",
                new String[]{
                        "点击“打开无障碍设置”。",
                        "进入“已安装的应用”或“已安装的服务”。",
                        "找到“蝙蝠加友”。",
                        "打开“自动添加好友服务”，并确认系统提示。"
                },
                restricted
        );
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
