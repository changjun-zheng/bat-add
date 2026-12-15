package com.batchadd.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class BatChatTarget {
    public static final String[] PREFERRED_PACKAGES = {
            "www.batchat.feifu",
            "com.woyue.batchat"
    };
    private static volatile List<Target> discoveredTargets = Collections.emptyList();
    private static volatile Set<String> discoveredPackages = Collections.emptySet();

    private BatChatTarget() {
    }

    public static final class Target {
        public final String packageName;
        public final String activityName;
        public final String label;
        public final int score;

        Target(String packageName, String activityName, String label, int score) {
            this.packageName = packageName == null ? "" : packageName;
            this.activityName = activityName == null ? "" : activityName;
            this.label = label == null ? "" : label;
            this.score = score;
        }

        public String displayName() {
            return label.isEmpty() ? packageName : label;
        }
    }

    public static boolean isBatChatPackage(CharSequence packageName) {
        if (packageName == null) {
            return false;
        }
        String pkg = packageName.toString().trim();
        if (pkg.isEmpty()) {
            return false;
        }
        if (Arrays.asList(PREFERRED_PACKAGES).contains(pkg)
                || pkg.toLowerCase(Locale.ROOT).contains("batchat")) {
            return true;
        }
        return discoveredPackages.contains(pkg);
    }

    public static void refresh(Context context) {
        List<Target> found = new ArrayList<>();
        PackageManager packageManager = context.getPackageManager();
        String selfPackage = context.getPackageName();
        for (int i = 0; i < PREFERRED_PACKAGES.length; i++) {
            String pkg = PREFERRED_PACKAGES[i];
            if (selfPackage.equals(pkg)) {
                continue;
            }
            Intent launchIntent = packageManager.getLaunchIntentForPackage(pkg);
            if (launchIntent == null) {
                continue;
            }
            String activity = "";
            if (launchIntent != null && launchIntent.getComponent() != null) {
                activity = launchIntent.getComponent().getClassName();
            }
            String label = pkg;
            try {
                label = String.valueOf(packageManager.getApplicationLabel(
                        packageManager.getApplicationInfo(pkg, 0)));
            } catch (Exception ignored) {
            }
            found.add(new Target(pkg, activity, label,
                    2000 - (i * 100) + score(pkg, label)));
        }
        try {
            Intent launcher = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> activities = packageManager.queryIntentActivities(launcher, 0);
            if (activities != null) {
                for (ResolveInfo info : activities) {
                    if (info == null || info.activityInfo == null
                            || info.activityInfo.packageName == null) {
                        continue;
                    }
                    String pkg = info.activityInfo.packageName;
                    if (selfPackage.equals(pkg) || containsPackage(found, pkg)) {
                        continue;
                    }
                    String activity = info.activityInfo.name == null
                            ? "" : info.activityInfo.name;
                    String label = "";
                    if (info.activityInfo.applicationInfo != null) {
                        try {
                            CharSequence appLabel = packageManager.getApplicationLabel(
                                    info.activityInfo.applicationInfo);
                            label = appLabel == null ? "" : appLabel.toString();
                        } catch (Exception ignored) {
                        }
                    }
                    int matchScore = score(pkg, label);
                    if (matchScore > 0) {
                        found.add(new Target(pkg, activity, label, matchScore));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        Collections.sort(found, new Comparator<Target>() {
            @Override
            public int compare(Target left, Target right) {
                int byScore = Integer.compare(right.score, left.score);
                if (byScore != 0) {
                    return byScore;
                }
                int byPackage = left.packageName.compareToIgnoreCase(right.packageName);
                if (byPackage != 0) {
                    return byPackage;
                }
                return left.activityName.compareToIgnoreCase(right.activityName);
            }
        });
        List<Target> unique = new ArrayList<>();
        Set<String> packages = new LinkedHashSet<>();
        for (Target target : found) {
            if (packages.add(target.packageName)) {
                unique.add(target);
            }
        }
        discoveredTargets = Collections.unmodifiableList(unique);
        discoveredPackages = Collections.unmodifiableSet(packages);
    }

    public static Target findInstalled(Context context) {
        refresh(context);
        return discoveredTargets.isEmpty() ? null : discoveredTargets.get(0);
    }

    public static Intent resolveLaunchIntent(Context context) {
        Target target = findInstalled(context);
        if (target == null) {
            return null;
        }
        Intent intent = null;
        if (!target.activityName.isEmpty()) {
            intent = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(target.packageName, target.activityName);
        }
        if (intent == null || intent.resolveActivity(context.getPackageManager()) == null) {
            intent = context.getPackageManager().getLaunchIntentForPackage(target.packageName);
        }
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }

    public static String resolveInstalledPackage(Context context) {
        Target target = findInstalled(context);
        return target == null ? null : target.packageName;
    }

    static int score(String packageName, String appLabel) {
        String pkg = packageName == null
                ? "" : packageName.trim().toLowerCase(Locale.ROOT);
        String label = appLabel == null
                ? "" : appLabel.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        int score = 0;
        if ("www.batchat.feifu".equals(pkg)) {
            score = Math.max(score, 950);
        } else if ("com.woyue.batchat".equals(pkg)) {
            score = Math.max(score, 900);
        } else if (pkg.contains("batchat")) {
            score = Math.max(score, 760);
        }
        if ("蝙蝠聊天".equals(label)) {
            score = Math.max(score, 920);
        } else if ("蝙蝠".equals(label)) {
            score = Math.max(score, 860);
        } else if (label.contains("蝙蝠聊天")) {
            score = Math.max(score, 820);
        } else if (label.contains("蝙蝠")) {
            score = Math.max(score, 520);
        } else if (label.contains("batchat")) {
            score = Math.max(score, 700);
        }
        return score;
    }

    private static boolean containsPackage(List<Target> targets, String packageName) {
        for (Target target : targets) {
            if (target.packageName.equals(packageName)) {
                return true;
            }
        }
        return false;
    }
}
