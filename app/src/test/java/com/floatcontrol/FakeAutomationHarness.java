package com.floatcontrol;

import android.content.SharedPreferences;

import com.floatcontrol.automation.AutomationTimer;
import com.floatcontrol.automation.GamerController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic fake Scheduler, TimeSource, GestureExecutor, and InMemorySharedPreferences
 * for pure-JVM unit tests.
 */
final class FakeAutomationHarness {

    static final class ScheduledTask {
        final Runnable runnable;
        final long executeAtMs;

        ScheduledTask(Runnable runnable, long executeAtMs) {
            this.runnable = runnable;
            this.executeAtMs = executeAtMs;
        }
    }

    static final class FakeScheduler implements GamerController.Scheduler, AutomationTimer.TimeSource {
        long nowMs = 1_000L;
        final List<ScheduledTask> tasks = new ArrayList<>();

        @Override
        public long elapsedRealtime() {
            return nowMs;
        }

        @Override
        public void post(Runnable runnable) {
            postDelayed(runnable, 0L);
        }

        @Override
        public void postDelayed(Runnable runnable, long delayMs) {
            tasks.add(new ScheduledTask(runnable, nowMs + Math.max(0L, delayMs)));
        }

        @Override
        public void removeCallbacks(Runnable runnable) {
            Iterator<ScheduledTask> it = tasks.iterator();
            while (it.hasNext()) {
                if (it.next().runnable == runnable) {
                    it.remove();
                }
            }
        }

        int pendingCount() {
            return tasks.size();
        }

        void advanceBy(long deltaMs) {
            long targetTime = nowMs + deltaMs;
            while (true) {
                ScheduledTask next = null;
                int nextIdx = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    ScheduledTask t = tasks.get(i);
                    if (t.executeAtMs <= targetTime && (next == null || t.executeAtMs < next.executeAtMs)) {
                        next = t;
                        nextIdx = i;
                    }
                }
                if (next == null) {
                    break;
                }
                tasks.remove(nextIdx);
                nowMs = next.executeAtMs;
                next.runnable.run();
            }
            nowMs = targetTime;
        }
    }

    static final class RecordedGesture {
        final String kind;
        final float x1;
        final float y1;
        final float x2;
        final float y2;
        final long durationMs;
        final GamerController.GestureCallback callback;

        RecordedGesture(
                String kind,
                float x1,
                float y1,
                float x2,
                float y2,
                long durationMs,
                GamerController.GestureCallback callback
        ) {
            this.kind = kind;
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.durationMs = durationMs;
            this.callback = callback;
        }
    }

    static final class FakeGestureExecutor implements GamerController.GestureExecutor {
        boolean acceptSwipe = true;
        boolean acceptTap = true;
        final List<RecordedGesture> dispatched = new ArrayList<>();

        @Override
        public boolean dispatchSwipe(
                float startX,
                float startY,
                float endX,
                float endY,
                long durationMs,
                GamerController.GestureCallback callback
        ) {
            dispatched.add(new RecordedGesture("SWIPE", startX, startY, endX, endY, durationMs, callback));
            return acceptSwipe;
        }

        @Override
        public boolean dispatchTap(
                float x,
                float y,
                long durationMs,
                GamerController.GestureCallback callback
        ) {
            dispatched.add(new RecordedGesture("TAP", x, y, x, y, durationMs, callback));
            return acceptTap;
        }
    }

    static final class InMemorySharedPreferences implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(map);
        }

        @Override
        public String getString(String key, String defValue) {
            Object val = map.get(key);
            return val instanceof String ? (String) val : defValue;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Set<String> getStringSet(String key, Set<String> defValues) {
            Object val = map.get(key);
            return val instanceof Set ? new HashSet<>((Set<String>) val) : defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object val = map.get(key);
            return val instanceof Integer ? (Integer) val : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object val = map.get(key);
            return val instanceof Long ? (Long) val : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object val = map.get(key);
            return val instanceof Float ? (Float) val : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object val = map.get(key);
            return val instanceof Boolean ? (Boolean) val : defValue;
        }

        @Override
        public boolean contains(String key) {
            return map.containsKey(key);
        }

        @Override
        public Editor edit() {
            return new Editor() {
                private final Map<String, Object> pending = new HashMap<>();
                private boolean clear;

                @Override
                public Editor putString(String key, String value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putStringSet(String key, Set<String> values) {
                    pending.put(key, values);
                    return this;
                }

                @Override
                public Editor putInt(String key, int value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putLong(String key, long value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putFloat(String key, float value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor putBoolean(String key, boolean value) {
                    pending.put(key, value);
                    return this;
                }

                @Override
                public Editor remove(String key) {
                    pending.put(key, null);
                    return this;
                }

                @Override
                public Editor clear() {
                    clear = true;
                    return this;
                }

                @Override
                public boolean commit() {
                    apply();
                    return true;
                }

                @Override
                public void apply() {
                    if (clear) {
                        map.clear();
                    }
                    for (Map.Entry<String, Object> e : pending.entrySet()) {
                        if (e.getValue() == null) {
                            map.remove(e.getKey());
                        } else {
                            map.put(e.getKey(), e.getValue());
                        }
                    }
                }
            };
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        }
    }
}
