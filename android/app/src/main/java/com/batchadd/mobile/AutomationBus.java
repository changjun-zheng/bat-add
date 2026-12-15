package com.batchadd.mobile;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class AutomationBus {
    public static final String IDLE = "idle";
    public static final String RUNNING = "running";
    public static final String PAUSING = "pausing";
    public static final String PAUSED = "paused";
    public static final String STOPPING = "stopping";

    private static final int MAX_LOGS = 100;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> LOGS = new ArrayDeque<>();
    private static Snapshot current = new Snapshot();
    private static Listener listener;

    private AutomationBus() {
    }

    public static class Snapshot {
        public String state = IDLE;
        public String step = "准备就绪";
        public String countdown = "";
        public int done = 0;
        public int total = 0;
        public int taskRevision = 0;
        public int lastOutcomeRevision = 0;

        Snapshot copy() {
            Snapshot copy = new Snapshot();
            copy.state = state;
            copy.step = step;
            copy.countdown = countdown;
            copy.done = done;
            copy.total = total;
            copy.taskRevision = taskRevision;
            copy.lastOutcomeRevision = lastOutcomeRevision;
            return copy;
        }
    }

    public interface Listener {
        void onAutomationUpdate(Snapshot snapshot, List<String> logs);
    }

    public static synchronized Snapshot snapshot() {
        return current.copy();
    }

    public static synchronized List<String> logs() {
        return new ArrayList<>(LOGS);
    }

    public static void setListener(Listener newListener) {
        synchronized (AutomationBus.class) {
            listener = newListener;
        }
        if (newListener != null) {
            dispatch();
        }
    }

    public static void resetForRun(int total) {
        synchronized (AutomationBus.class) {
            LOGS.clear();
            current = new Snapshot();
            current.state = RUNNING;
            current.step = "正在准备运行环境…";
            current.total = total;
            current.taskRevision++;
        }
        dispatch();
    }

    public static void setState(String state, String step) {
        synchronized (AutomationBus.class) {
            current.state = state;
            if (step != null) {
                current.step = step;
            }
            if (!RUNNING.equals(state)) {
                current.countdown = "";
            }
        }
        dispatch();
    }

    public static void setStep(String step) {
        synchronized (AutomationBus.class) {
            if (step != null) {
                current.step = step;
            }
        }
        dispatch();
    }

    public static void setProgress(int done, int total) {
        synchronized (AutomationBus.class) {
            current.done = Math.max(0, done);
            current.total = Math.max(0, total);
            current.countdown = "";
        }
        dispatch();
    }

    public static void setCountdown(String text) {
        synchronized (AutomationBus.class) {
            current.countdown = text == null ? "" : text;
        }
        dispatch();
    }

    public static void bumpTaskRevision(boolean outcomeChanged) {
        synchronized (AutomationBus.class) {
            current.taskRevision++;
            if (outcomeChanged) {
                current.lastOutcomeRevision++;
            }
        }
        dispatch();
    }

    public static void log(String message) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        Log.i("BatchAdd", message);
        synchronized (AutomationBus.class) {
            LOGS.addLast("[" + stamp + "] " + message);
            while (LOGS.size() > MAX_LOGS) {
                LOGS.removeFirst();
            }
        }
        dispatch();
    }

    private static void dispatch() {
        final Snapshot snapshotCopy;
        final List<String> logCopy;
        synchronized (AutomationBus.class) {
            snapshotCopy = current.copy();
            logCopy = new ArrayList<>(LOGS);
        }
        MAIN_HANDLER.post(() -> {
            Listener active;
            synchronized (AutomationBus.class) {
                active = listener;
            }
            if (active != null) {
                active.onAutomationUpdate(snapshotCopy, logCopy);
            }
        });
    }
}
