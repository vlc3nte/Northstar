package com.whiff.northstar.core;

/**
 * Port of core/calibration.lua.
 * Accumulates gyroscope bias samples over a fixed duration.
 */
public final class Calibration {

    private double biasX;
    private double biasY;
    private double biasZ;

    private double sumX;
    private double sumY;
    private double sumZ;

    private int samples;
    private boolean collecting;
    private long startedAtMs;
    private long durationMs = 1800L;
    private boolean ready;

    public void begin(long nowMs, long milliseconds) {
        sumX = 0.0;
        sumY = 0.0;
        sumZ = 0.0;
        samples = 0;
        startedAtMs = nowMs;
        durationMs = milliseconds > 0L ? milliseconds : 1800L;
        collecting = true;
        ready = false;
    }

    public void begin(long nowMs) {
        begin(nowMs, 1800L);
    }

    public boolean add(double gx, double gy, double gz, long nowMs) {
        if (!collecting) return false;
        sumX += gx;
        sumY += gy;
        sumZ += gz;
        samples++;

        if (nowMs - startedAtMs >= durationMs) {
            if (samples > 0) {
                biasX = sumX / samples;
                biasY = sumY / samples;
                biasZ = sumZ / samples;
            }
            collecting = false;
            ready = samples > 0;
            return true;
        }
        return false;
    }

    public double getBiasX() {
        return biasX;
    }

    public double getBiasY() {
        return biasY;
    }

    public double getBiasZ() {
        return biasZ;
    }

    public boolean isCollecting() {
        return collecting;
    }

    public boolean isReady() {
        return ready;
    }

    public int sampleCount() {
        return samples;
    }

    public void reset() {
        biasX = 0.0;
        biasY = 0.0;
        biasZ = 0.0;
        sumX = 0.0;
        sumY = 0.0;
        sumZ = 0.0;
        collecting = false;
        ready = false;
        samples = 0;
    }
}
