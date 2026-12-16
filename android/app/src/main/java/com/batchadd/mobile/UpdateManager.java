package com.batchadd.mobile;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class UpdateManager {
    public static final String REPOSITORY = "changjun-zheng/bat-add";
    private static final String RELEASES_API =
            "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    private static final String USER_AGENT = "BatAdd-Android";
    private static final int MAX_JSON_BYTES = 512 * 1024;
    private static final long MAX_APK_BYTES = 100L * 1024L * 1024L;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private UpdateManager() {
    }

    public static final class ReleaseInfo {
        public final String tagName;
        public final String versionName;
        public final String notes;
        public final String htmlUrl;
        public final String apkUrl;
        public final String apkName;
        public final String apkSha256;

        ReleaseInfo(String tagName, String versionName, String notes, String htmlUrl,
                    String apkUrl, String apkName, String apkSha256) {
            this.tagName = tagName;
            this.versionName = versionName;
            this.notes = notes;
            this.htmlUrl = htmlUrl;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.apkSha256 = apkSha256;
        }
    }

    public interface CheckCallback {
        void onResult(ReleaseInfo release, String error);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long downloaded, long total);

        void onComplete(File apkFile);

        void onError(String message);
    }

    public static String currentVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info.versionName == null ? "0.0.0" : info.versionName;
        } catch (Exception ignored) {
            return "0.0.0";
        }
    }

    public static void checkLatest(final Context context, final CheckCallback callback) {
        final Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = openConnection(RELEASES_API, "application/vnd.github+json");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("GitHub 返回错误（" + code + "）");
                }
                String jsonText = readText(connection.getInputStream(), MAX_JSON_BYTES);
                ReleaseInfo info = parseRelease(new JSONObject(jsonText));
                if (info.apkUrl.isEmpty()) {
                    throw new IllegalStateException("最新版本没有可下载的 APK");
                }
                callback.onResult(info, null);
            } catch (Exception exc) {
                callback.onResult(null, friendlyError(exc));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    public static void download(final Context context, final ReleaseInfo release,
                                final DownloadCallback callback) {
        final Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            File temp = null;
            try {
                File dir = new File(appContext.getFilesDir(), "updates");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("无法创建更新缓存目录");
                }
                String safeVersion = release.versionName.replaceAll("[^0-9A-Za-z._-]", "_");
                File destination = new File(dir, "BatchAdd-" + safeVersion + ".apk");
                temp = new File(dir, destination.getName() + ".part");

                connection = openConnection(release.apkUrl, "application/vnd.android.package-archive");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("下载失败（HTTP " + code + "）");
                }
                long total = connection.getContentLengthLong();
                if (total > MAX_APK_BYTES) {
                    throw new IllegalStateException("更新包大小异常，已取消下载");
                }
                long downloaded = 0;
                int lastPercent = -1;
                byte[] buffer = new byte[16 * 1024];
                try (InputStream input = connection.getInputStream();
                     FileOutputStream output = new FileOutputStream(temp)) {
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        downloaded += read;
                        if (downloaded > MAX_APK_BYTES) {
                            throw new IllegalStateException("更新包超过大小限制，已取消下载");
                        }
                        output.write(buffer, 0, read);
                        int percent = total > 0
                                ? (int) Math.min(100, downloaded * 100L / total)
                                : -1;
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            callback.onProgress(percent, downloaded, total);
                        }
                    }
                }
                if (total > 0 && downloaded != total) {
                    throw new IllegalStateException("下载不完整，请重试");
                }
                if (!release.apkSha256.isEmpty()) {
                    String actual = sha256(temp);
                    if (!release.apkSha256.equalsIgnoreCase(actual)) {
                        throw new IllegalStateException("更新包 SHA-256 校验失败");
                    }
                }
                Files.move(temp.toPath(), destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
                temp = null;
                String verifyError = verifyApk(appContext, destination);
                if (!verifyError.isEmpty()) {
                    throw new IllegalStateException(verifyError);
                }
                callback.onProgress(100, downloaded, downloaded);
                callback.onComplete(destination);
            } catch (Exception exc) {
                callback.onError(friendlyError(exc));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    public static boolean isNewerVersion(String current, String latest) {
        int[] left = versionParts(current);
        int[] right = versionParts(latest);
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int a = i < left.length ? left[i] : 0;
            int b = i < right.length ? right[i] : 0;
            if (a != b) {
                return b > a;
            }
        }
        return false;
    }

    public static boolean canInstallPackages(Context context) {
        try {
            return context.getPackageManager().canRequestPackageInstalls();
        } catch (Exception ignored) {
            return true;
        }
    }

    public static boolean openUnknownSourcesSettings(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            intent.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return AccessibilityGuide.openAppDetails(activity);
        }
    }

    public static Intent buildInstallIntent(Context context, File apkFile) {
        Uri uri = FileProvider.getUriForFile(
                context,
                context.getPackageName() + ".fileprovider",
                apkFile
        );
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.setClipData(ClipData.newRawUri("update", uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    public static String verifyApk(Context context, File apkFile) {
        if (apkFile == null || !apkFile.isFile() || apkFile.length() == 0) {
            return "更新包不存在或为空";
        }
        try {
            PackageManager packageManager = context.getPackageManager();
            PackageInfo archive = packageManager.getPackageArchiveInfo(
                    apkFile.getAbsolutePath(), 0);
            if (archive == null) {
                return "无法读取更新包信息";
            }
            if (!context.getPackageName().equals(archive.packageName)) {
                return "更新包应用身份不匹配";
            }
            PackageInfo current = packageManager.getPackageInfo(context.getPackageName(), 0);
            if (PackageInfoCompat.getLongVersionCode(archive)
                    <= PackageInfoCompat.getLongVersionCode(current)) {
                return "更新包版本不高于当前版本";
            }
            String archiveSign = signatureDigest(packageManager, apkFile.getAbsolutePath());
            String currentSign = signatureDigest(packageManager, context.getPackageName());
            if (!archiveSign.isEmpty() && !currentSign.isEmpty() && !archiveSign.equals(currentSign)) {
                return "更新包签名与当前安装不一致（旧版为测试签名）：请先卸载旧版“蝙蝠加友”，再重新安装新版（会清空本地任务）";
            }
        } catch (Exception exc) {
            return "更新包校验失败：" + friendlyError(exc);
        }
        return "";
    }

    private static String signatureDigest(PackageManager packageManager, String pathOrPackage) {
        try {
            android.content.pm.PackageInfo info = pathOrPackage.contains("/")
                    ? packageManager.getPackageArchiveInfo(pathOrPackage,
                            android.content.pm.PackageManager.GET_SIGNATURES)
                    : packageManager.getPackageInfo(pathOrPackage,
                            android.content.pm.PackageManager.GET_SIGNATURES);
            android.content.pm.Signature[] signatures = info == null ? null : info.signatures;
            if (signatures == null || signatures.length == 0) {
                return "";
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest(signatures[0].toByteArray()));
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte value : bytes) {
            out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return out.toString();
    }

    public static void shutdown() {
        EXECUTOR.shutdownNow();
    }

    static ReleaseInfo parseRelease(JSONObject json) {
        String tag = json.optString("tag_name", "").trim();
        String version = tag.startsWith("v") || tag.startsWith("V")
                ? tag.substring(1) : tag;
        String notes = json.optString("body", "");
        String htmlUrl = json.optString("html_url", "");
        String apkUrl = "";
        String apkName = "";
        String sha256 = "";
        JSONArray assets = json.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null) {
                    continue;
                }
                String name = asset.optString("name", "");
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".apk")) {
                    continue;
                }
                String url = asset.optString("browser_download_url", "");
                if (url.isEmpty()) {
                    continue;
                }
                if (apkUrl.isEmpty() || lower.startsWith("batchadd-")) {
                    apkUrl = url;
                    apkName = name;
                    String digest = asset.optString("digest", "");
                    if (digest.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
                        sha256 = digest.substring("sha256:".length()).trim();
                    } else {
                        sha256 = "";
                    }
                }
            }
        }
        return new ReleaseInfo(tag, version, notes, htmlUrl, apkUrl, apkName, sha256);
    }

    private static int[] versionParts(String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) {
            clean = clean.substring(1);
        }
        String[] pieces = clean.split("\\.");
        int[] parts = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            String digits = pieces[i].replaceAll("[^0-9].*$", "");
            try {
                parts[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (Exception ignored) {
                parts[i] = 0;
            }
        }
        return parts;
    }

    private static HttpURLConnection openConnection(String url, String accept) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", accept);
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        return connection;
    }

    private static String readText(InputStream input, int maxBytes) throws Exception {
        try (InputStream stream = input;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IllegalStateException("响应内容过大");
                }
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        StringBuilder out = new StringBuilder();
        for (byte value : digest.digest()) {
            out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return out.toString();
    }

    private static String friendlyError(Exception exc) {
        String message = exc == null ? "" : exc.getMessage();
        if (message != null && !message.trim().isEmpty()) {
            if (message.contains("Unable to resolve host")
                    || message.contains("Failed to connect")
                    || message.contains("timeout")
                    || message.contains("timed out")
                    || message.contains("Connection reset")) {
                return "网络连接失败，请检查网络后重试";
            }
            return message;
        }
        return "操作失败，请稍后重试";
    }
}
