package com.whiff.northstar.core;

import android.os.SystemClock;
import android.view.Choreographer;

import java.util.ArrayList;
import java.util.List;

/**
 * Port of core/anim.lua.
 * Lightweight tweening engine driven by a single Choreographer frame callback
 * that is only registered while at least one animation is active.
 */
public final class Anim {

    @FunctionalInterface
    public interface Easing {
        float apply(float t);
    }

    @FunctionalInterface
    public interface UpdateListener {
        void onUpdate(float eased);
    }

    public static final Easing OUT_QUAD = t -> t * (2f - t);
    public static final Easing IN_OUT_QUAD = t ->
            t < 0.5f ? 2f * t * t : -1f + (4f - 2f * t) * t;
    public static final Easing OUT_CUBIC = t -> {
        float inv = t - 1f;
        return inv * inv * inv + 1f;
    };
    public static final Easing IN_CUBIC = t -> t * t * t;

    public static final class Tween {
        final long startMs;
        final long durationMs;
        final Easing ease;
        final UpdateListener update;
        final Runnable done;
        boolean cancelled;

        Tween(long durationMs, Easing ease, UpdateListener update, Runnable done) {
            this.startMs = SystemClock.uptimeMillis();
            this.durationMs = Math.max(durationMs, 1L);
            this.ease = ease != null ? ease : OUT_QUAD;
            this.update = update;
            this.done = done;
        }
    }

    private static final List<Tween> active = new ArrayList<>();
    private static boolean listening = false;
    private static Choreographer choreographer;

    private static final Choreographer.FrameCallback FRAME_CALLBACK = frameTimeNanos -> step();

    private Anim() {}

    private static Choreographer getChoreographer() {
        if (choreographer == null) {
            choreographer = Choreographer.getInstance();
        }
        return choreographer;
    }

    private static void step() {
        long now = SystemClock.uptimeMillis();
        // Snapshot done callbacks so listeners can safely start/cancel tweens.
        List<Runnable> completed = null;

        int i = 0;
        while (i < active.size()) {
            Tween tw = active.get(i);
            if (tw.cancelled) {
                active.remove(i);
            } else {
                float t = (now - tw.startMs) / (float) tw.durationMs;
                if (t > 1f) t = 1f;
                if (t < 0f) t = 0f;
                tw.update.onUpdate(tw.ease.apply(t));
                if (t >= 1f) {
                    active.remove(i);
                    if (tw.done != null) {
                        if (completed == null) completed = new ArrayList<>();
                        completed.add(tw.done);
                    }
                } else {
                    i++;
                }
            }
        }

        if (completed != null) {
            for (Runnable r : completed) {
                r.run();
            }
        }

        if (!active.isEmpty()) {
            getChoreographer().postFrameCallback(FRAME_CALLBACK);
        } else {
            listening = false;
        }
    }

    public static Tween run(long durationMs, Easing ease, UpdateListener update, Runnable done) {
        Tween tw = new Tween(durationMs, ease, update, done);
        update.onUpdate(0f);
        active.add(tw);
        if (!listening) {
            listening = true;
            getChoreographer().postFrameCallback(FRAME_CALLBACK);
        }
        return tw;
    }

    public static Tween run(long durationMs, Easing ease, UpdateListener update) {
        return run(durationMs, ease, update, null);
    }

    public static void cancel(Tween tw) {
        if (tw != null) {
            tw.cancelled = true;
        }
    }

    public static void clear() {
        for (Tween tw : active) {
            tw.cancelled = true;
        }
        active.clear();
        if (listening && choreographer != null) {
            choreographer.removeFrameCallback(FRAME_CALLBACK);
            listening = false;
        }
    }
}
