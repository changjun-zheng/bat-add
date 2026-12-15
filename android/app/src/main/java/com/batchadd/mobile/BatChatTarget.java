package com.batchadd.mobile;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class BatChatTarget {
    public static final String[] PREFERRED_PACKAGES = {
            "www.batchat.feifu",
            "com.woyue.batchat"
    };
    private static final Set<String> PACKAGE_SET =
            new LinkedHashSet<>(Arrays.asList(PREFERRED_PACKAGES));
    private static volatile Set<String> discoveredPackages = Collections.emptySet();

    private BatChatTarget() {
    }

    public static boolean isBatChatPackage(CharSequence packageName) {
        if (packageName == null) {
            return false;
        }
        String pkg = packageName.toString();
        if (PACKAGE_SET.contains(pkg)
                || pkg.toLowerCase(Locale.ROOT).contains("batchat")) {
            return true;
        }
        return discoveredPackages.contains(pkg);
    }

    public static void refresh(Context context) {
        Set<String> found = new LinkedHashSet<>();
        PackageManager packageManager = context.getPackageManager();
        String selfPackage = context.getPackageName();
        for (String pkg : PREFERRED_PACKAGES) {
            if (!selfPackage.equals(pkg)
                    && packageManager.getLaunchIntentForPackage(pkg) != null) {
                found.add(pkg);
            }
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
                    if (selfPackage.equals(pkg) || found.contains(pkg)) {
                        continue;
                    }
                    String label = "";
                    if (info.activityInfo.applicationInfo != null) {
                        try {
                            CharSequence appLabel = packageManager.getApplicationLabel(
                                    info.activityInfo.applicationInfo);
                            label = appLabel == null ? "" : appLabel.toString();
                        } catch (Exception ignored) {
                        }
                    }
                    String lowerPkg = pkg.toLowerCase(Locale.ROOT);
                    String lowerLabel = label.toLowerCase(Locale.ROOT);
                    boolean packageMatch = lowerPkg.contains("batchat")
                            || lowerPkg.equals("www.batchat.feifu");
                    boolean labelMatch = "蝙蝠".equals(label)
                            || label.contains("蝙蝠聊天")
                            || lowerLabel.contains("batchat");
                    if (packageMatch || labelMatch) {
                        found.add(pkg);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        discoveredPackages = Collections.unmodifiableSet(found);
    }

    public static String resolveInstalledPackage(Context context) {
        refresh(context);
        for (String pkg : PREFERRED_PACKAGES) {
            if (discoveredPackages.contains(pkg)) {
                return pkg;
            }
        }
        for (String pkg : discoveredPackages) {
            return pkg;
        }
        return null;
    }
}
