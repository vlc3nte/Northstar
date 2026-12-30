package com.whiff.northstar.core;

import android.util.Log;

/**
 * Port of core/fusion.lua.
 * Quaternion gyroscope integration (no cross-axis coupling),
 * optional gravity pitch/roll correction with self-check fault detection,
 * adaptive output smoothing with soft stability zone,
 * robust stillness-gated calibration, strict auto-bias learning,
 * yaw autocenter, and compass assist with continuous deadband/rate-limited ECC.
 *
 * Mapping (portrait):
 *   X = Pitch
 *   Y = Roll
 *   Z = Yaw (inverted)
 */
public final class Fusion {

    private static final String TAG = "NS_COMPASS";
    private static final double RAD_TO_DEG = 180.0 / Math.PI;
    private static final boolean DEBUG = false;

    public static final double DEFAULT_SMOOTHING = 80.0;
    public static final double DEFAULT_STABILITY = 50.0;

    public interface CalibrationCallback {
        void onDone(boolean ok, double biasX, double biasY, double biasZ);
    }

    public static final class Orientation {
        public double yaw;
        public double pitch;
        public double roll;
    }

    public static final class CompassDebug {
        public final boolean hasHeading;
        public final double heading;
        public final double stillTime;
        public final int votes;
        public final double dy;
        public final double dh;

        CompassDebug(boolean hasHeading, double heading, double stillTime,
                     int votes, double dy, double dh) {
            this.hasHeading = hasHeading;
            this.heading = heading;
            this.stillTime = stillTime;
            this.votes = votes;
            this.dy = dy;
            this.dh = dh;
        }
    }

    // ============ Tuning parameters (matching core/fusion.lua) ============
    private static final double SPEED_GAIN = 0.4;
    private static final double STAB_ZONE = 1.5;
    private static final double STAB_MIN = 0.04;

    private static final boolean AUTO_BIAS = true;
    private static final double BIAS_STILL_TIME = 1.0;
    private static final double BIAS_TAU = 5.0;
    private static final double BIAS_RMS_DPS = 1.5;
    private static final double BIAS_MEAN_DPS = 0.8;
    private static final double BIAS_MAX_DEV_DPS = 1.0;

    private static final boolean YAW_AUTOCENTER = true;
    private static final double AC_RANGE = 8.0;
    private static final double AC_STILL_TIME = 1.5;
    private static final double AC_TAU = 7.5;

    private static final double STILL_WINDOW = 0.8;
    private static final double STILL_RMS_DPS = 6.0;
    private static final double STILL_MEAN_DPS = 4.0;

    private static final double CAL_SETTLE = 0.5;
    private static final double CAL_MOTION_DPS = 12.0;
    private static final double CAL_STD_DPS = 3.0;
    private static final double CAL_TIMEOUT = 10.0;

    private static final double TILT_KP = 0.5;
    private static final double TILT_SPEED_MAX = 60.0;
    private static final double TILT_MAG_TOL = 0.12;
    private static final double TILT_FAULT_DEG = 20.0;
    private static final double TILT_FAULT_TIME = 3.0;

    private static final double MAG_STILL_TIME = 1.8;
    private static final double MAG_STABLE_DEG = 2.5;
    private static final double MAG_TAU = 22.0;
    private static final double MAG_DEADBAND_DEG = 4.0;
    private static final double MAG_ECC_MAX_DPS = 7.0;
    private static final double MAG_FAULT_DEG = 50.0;
    private static final double MAG_FAULT_TIME = 4.0;
    private static final double MAG_VOTE_YAW = 10.0;
    private static final double MAG_VOTE_HDG = 5.0;
    private static final int MAG_VOTES_REQ = 2;
    private static final int MAG_RING_SIZE = 12;
    private static final double MAG_NO_SIGNAL_SEC = 6.0;
    // ======================================================================

    // Filter state
    private double smoothPct = DEFAULT_SMOOTHING;
    private double smoothing = 30.0 - DEFAULT_SMOOTHING * 0.28;
    private double stabPct = DEFAULT_STABILITY;
    private double stabMin = Math.pow(STAB_MIN, DEFAULT_STABILITY / 100.0);
    private double speed = 0.0;

    // Pose state
    private double clock = 0.0;
    private double qw = 1.0, qx = 0.0, qy = 0.0, qz = 0.0;
    private double qrw = 1.0, qrx = 0.0, qry = 0.0, qrz = 0.0;
    private double yaw = 0.0, pitch = 0.0, roll = 0.0;
    private double lastYawRaw = 0.0;
    private double yawTrim = 0.0;

    // Bias state
    private double biasX = 0.0, biasY = 0.0, biasZ = 0.0;
    private double refX = 0.0, refY = 0.0, refZ = 0.0;
    private double mvx = 0.0, mvy = 0.0, mvz = 0.0;
    private double varLP = (10.0 / RAD_TO_DEG) * (10.0 / RAD_TO_DEG);
    private double stillTime = 0.0;
    private double strictTime = 0.0;

    // Active calibration session
    private static final class CalibrationState {
        double duration;
        double total;
        double settle;
        double elapsed;
        int n;
        double sx, sy, sz;
        double sx2, sy2, sz2;
        CalibrationCallback onDone;
    }

    private CalibrationState cal = null;

    // Tilt correction state
    private double gvx = 0.0, gvy = 0.0, gvz = 0.0;
    private double gMag = 1.0;
    private double gAge = Double.POSITIVE_INFINITY;
    private boolean hasG = false;
    private double gFx = 0.0, gFy = 0.0, gFz = 0.0;
    private boolean hasRef = false;
    private boolean tiltEnabled = true;
    private boolean tiltFault = false;
    private double tiltErrLP = 0.0;
    private double tiltFaultTime = 0.0;

    // Compass assist state
    private boolean magOn = false;
    private boolean hasMagLastClock = false;
    private double magLastClock = 0.0;
    private double magSeenClock = Double.NEGATIVE_INFINITY;
    private boolean hasMagFast = false;
    private double magFast = 0.0;
    private final double[] magRing = new double[MAG_RING_SIZE];
    private int magRi = 0;
    private int magRingN = 0;
    private boolean hasAnchor = false;
    private double anchorH = 0.0;
    private double anchorY = 0.0;
    private boolean hasCenter = false;
    private double magCenter = 0.0;
    private double pendingErr = 0.0;
    private boolean magLearned = false;
    private double magSign = 1.0;
    private int magVotes = 0;
    private int voteAlert = 0;
    private boolean hasLastVoteY = false;
    private double lastVoteY = 0.0;
    private double magFaultT = 0.0;
    private boolean resetAlert = false;
    private String lastStateLog = "";
    private double lastGateStamp = Double.NEGATIVE_INFINITY;

    // Scratch arrays to avoid GC allocations at 400 Hz
    private final double[] qTmp = new double[4];
    private final double[] rTmp = new double[9];
    private final double[] aTmp = new double[3];

    private void logCompass(String msg) {
        if (!DEBUG) return;
        Log.d(TAG, String.format("t=%.2f %s", clock, msg));
    }

    private static double clampDt(double dt) {
        if (!Double.isFinite(dt) || dt < 0.0 || dt > 0.25) return 0.0;
        return dt;
    }

    private static double clamp(double v, double lo, double hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    public static double wrap180(double a) {
        double r = (a + 180.0) % 360.0;
        if (r < 0.0) r += 360.0;
        return r - 180.0;
    }

    private void qmul(double aw, double ax, double ay, double az,
                      double bw, double bx, double by, double bz, double[] out) {
        out[0] = aw * bw - ax * bx - ay * by - az * bz;
        out[1] = aw * bx + ax * bw + ay * bz - az * by;
        out[2] = aw * by - ax * bz + ay * bw + az * bx;
        out[3] = aw * bz + ax * by - ay * bx + az * bw;
    }

    private void rotMatrix(double w, double x, double y, double z, double[] m) {
        m[0] = 1.0 - 2.0 * (y * y + z * z);
        m[1] = 2.0 * (x * y - w * z);
        m[2] = 2.0 * (x * z + w * y);
        m[3] = 2.0 * (x * y + w * z);
        m[4] = 1.0 - 2.0 * (x * x + z * z);
        m[5] = 2.0 * (y * z - w * x);
        m[6] = 2.0 * (x * z - w * y);
        m[7] = 2.0 * (y * z + w * x);
        m[8] = 1.0 - 2.0 * (x * x + y * y);
    }

    private void integrate(double wx, double wy, double wz, double dt) {
        double ang = Math.sqrt(wx * wx + wy * wy + wz * wz) * dt;
        if (ang < 1e-9) return;

        double half = ang * 0.5;
        double c = Math.cos(half);
        double k = Math.sin(half) * dt / ang;

        qmul(qw, qx, qy, qz, c, wx * k, wy * k, wz * k, qTmp);
        double n = 1.0 / Math.sqrt(
                qTmp[0] * qTmp[0] + qTmp[1] * qTmp[1] + qTmp[2] * qTmp[2] + qTmp[3] * qTmp[3]);
        qw = qTmp[0] * n;
        qx = qTmp[1] * n;
        qy = qTmp[2] * n;
        qz = qTmp[3] * n;
    }

    private void quatToAngles(double w, double x, double y, double z, double[] out) {
        rotMatrix(w, x, y, z, rTmp);
        double r12 = rTmp[1];
        double r22 = rTmp[4];
        double r31 = rTmp[6];
        double r32 = rTmp[7];
        double r33 = rTmp[8];

        if (r32 > 1.0) r32 = 1.0;
        else if (r32 < -1.0) r32 = -1.0;

        double psi = Math.atan2(-r12, r22);
        double theta = Math.asin(r32);
        double phi = Math.atan2(-r31, r33);

        out[0] = -psi * RAD_TO_DEG;
        out[1] = theta * RAD_TO_DEG;
        out[2] = -phi * RAD_TO_DEG;
    }

    private void captureRef() {
        rotMatrix(qw, qx, qy, qz, rTmp);
        gFx = rTmp[0] * gvx + rTmp[1] * gvy + rTmp[2] * gvz;
        gFy = rTmp[3] * gvx + rTmp[4] * gvy + rTmp[5] * gvz;
        gFz = rTmp[6] * gvx + rTmp[7] * gvy + rTmp[8] * gvz;
        hasRef = true;
        tiltErrLP = 0.0;
        tiltFaultTime = 0.0;
    }

    public synchronized void setGravity(double gx, double gy, double gz) {
        if (!Double.isFinite(gx) || !Double.isFinite(gy) || !Double.isFinite(gz)) return;
        double m = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (m < 1e-6) return;

        gvx = gx / m;
        gvy = gy / m;
        gvz = gz / m;
        if (m > 3.0) m = m / 9.80665;
        gMag = m;
        gAge = 0.0;
        hasG = true;
    }

    public synchronized void setTiltCorrection(boolean on) {
        if (on && !tiltEnabled) {
            hasRef = false;
            tiltFault = false;
            tiltFaultTime = 0.0;
            tiltErrLP = 0.0;
        }
        tiltEnabled = on;
    }

    public synchronized String getTiltState() {
        if (!tiltEnabled) return "off";
        if (tiltFault) return "fault";
        if (!hasRef) return "warmup";
        return "ok";
    }

    private void clearCompassAnchor() {
        hasAnchor = false;
        hasCenter = false;
        pendingErr = 0.0;
        logCompass("anchor cleared");
    }

    private void resetCompassLearning(boolean notify) {
        clearCompassAnchor();
        magLearned = false;
        magSign = 1.0;
        magVotes = 0;
        voteAlert = 0;
        hasLastVoteY = false;
        magFaultT = 0.0;
        if (notify) {
            resetAlert = true;
        }
        logCompass("learning reset");
    }

    public synchronized boolean consumeResetAlert() {
        if (resetAlert) {
            resetAlert = false;
            return true;
        }
        return false;
    }

    /**
     * Returns the registered compass vote count (1 or 2) since the last poll,
     * or 0 if no new vote has been recorded.
     */
    public synchronized int consumeVoteAlert() {
        if (voteAlert != 0) {
            int v = voteAlert;
            voteAlert = 0;
            return v;
        }
        return 0;
    }

    public synchronized void setCompassAssist(boolean on) {
        if (on && !magOn) {
            resetCompassLearning(false);
            hasMagFast = false;
            hasMagLastClock = false;
            magSeenClock = Double.NEGATIVE_INFINITY;
            logCompass("assist ON");
        } else if (!on && magOn) {
            logCompass("assist OFF");
        }
        magOn = on;
    }

    public synchronized String getCompassState() {
        String st = "ok";
        double age = clock - magSeenClock;
        if (!magOn) {
            st = "off";
        } else if (age > MAG_NO_SIGNAL_SEC) {
            st = "no signal";
        } else if (!magLearned) {
            st = "learning";
        }

        if (!st.equals(lastStateLog)) {
            lastStateLog = st;
            logCompass(String.format("state -> %s (age=%.2fs seen=%.2f fast=%s votes=%d)",
                    st, age, magSeenClock, hasMagFast ? String.valueOf(magFast) : "nil", magVotes));
        }
        return st;
    }

    public synchronized CompassDebug getCompassDebug() {
        double dy = hasAnchor ? wrap180(lastYawRaw - anchorY) : 0.0;
        double dh = (hasAnchor && hasMagFast) ? wrap180(magFast - anchorH) : 0.0;
        return new CompassDebug(hasMagFast, magFast, stillTime, magVotes, dy, dh);
    }

    public synchronized void setCompass(double h) {
        if (!magOn) return;
        if (!Double.isFinite(h) || h < 0.0 || h > 360.0) {
            logCompass("setCompass invalid h=" + h);
            return;
        }

        double ds = hasMagLastClock ? Math.max(0.001, clock - magLastClock) : 0.04;
        magLastClock = clock;
        hasMagLastClock = true;
        magSeenClock = clock;

        if (!hasMagFast) {
            magFast = h;
            hasMagFast = true;
            for (int i = 0; i < MAG_RING_SIZE; i++) {
                magRing[i] = h;
            }
            magRi = 0;
            magRingN = 0;
            logCompass(String.format("first h=%.1f", h));
        }
        magFast = wrap180(magFast + wrap180(h - magFast) * (1.0 - Math.exp(-ds / 0.25)));

        double oldest = magRing[magRi];
        boolean full = magRingN >= MAG_RING_SIZE;
        double ringSpan = full ? Math.abs(wrap180(magFast - oldest)) : 999.0;
        magRing[magRi] = magFast;
        magRi = (magRi + 1) % MAG_RING_SIZE;
        if (magRingN < MAG_RING_SIZE) magRingN++;

        boolean stable = full && (ringSpan < MAG_STABLE_DEG);

        if (stillTime < MAG_STILL_TIME || !stable) {
            pendingErr = 0.0;
            if (DEBUG && (clock - lastGateStamp) >= 1.5) {
                lastGateStamp = clock;
                logCompass(String.format("wait still=%.2f/%.1f full=%s span=%.2f/<%.1f h=%.1f fast=%.1f",
                        stillTime, MAG_STILL_TIME, full, ringSpan, MAG_STABLE_DEG, h, magFast));
            }
            return;
        }

        double y = lastYawRaw;

        if (!hasAnchor) {
            anchorH = h;
            anchorY = y;
            hasAnchor = true;
            if (magLearned) {
                magCenter = wrap180(h - magSign * y);
                hasCenter = true;
            }
            logCompass(String.format("ANCHOR SET anchorH=%.1f anchorY=%.1f still=%.2f span=%.2f",
                    anchorH, anchorY, stillTime, ringSpan));
            return;
        }

        if (!magLearned) {
            double d = wrap180(h - anchorH);
            double dy = wrap180(y - anchorY);
            double ratio = (Math.abs(dy) > 1e-6) ? (d / dy) : 0.0;
            double ar = Math.abs(ratio);
            double distLastVote = hasLastVoteY ? Math.abs(wrap180(y - lastVoteY)) : 999.0;

            boolean passYaw = Math.abs(dy) >= MAG_VOTE_YAW;
            boolean passHdg = Math.abs(d) >= MAG_VOTE_HDG;
            boolean passRatio = (ar >= 0.35 && ar <= 3.0);
            boolean passDist = (distLastVote > 10.0);

            if (passYaw && passHdg && passRatio && passDist) {
                int deltaVote = (ratio > 0.0) ? 1 : -1;
                magVotes += deltaVote;
                int absVotes = Math.abs(magVotes);
                if (absVotes == 1 || absVotes == 2) {
                    voteAlert = absVotes;
                }
                lastVoteY = y;
                hasLastVoteY = true;
                logCompass(String.format("VOTE %+d -> votes=%d/%d dy=%.1f dh=%.1f ratio=%.2f y=%.1f",
                        deltaVote, magVotes, MAG_VOTES_REQ, dy, d, ratio, y));
                if (Math.abs(magVotes) >= MAG_VOTES_REQ) {
                    magLearned = true;
                    magSign = (magVotes > 0) ? 1.0 : -1.0;
                    magCenter = wrap180(anchorH - magSign * anchorY);
                    hasCenter = true;
                    magFaultT = 0.0;
                    logCompass(String.format("LEARNED! sign=%.0f center=%.1f votes=%d",
                            magSign, magCenter, magVotes));
                }
            }
            return;
        }

        if (!hasCenter) {
            magCenter = wrap180(anchorH - magSign * anchorY);
            hasCenter = true;
        }

        double e = wrap180(magSign * wrap180(h - magCenter) - y);

        if (Math.abs(e) > MAG_FAULT_DEG) {
            magFaultT += ds;
            pendingErr = 0.0;
            logCompass(String.format("FAULT err=%.1f faultT=%.2f/%.1f", e, magFaultT, MAG_FAULT_TIME));
            if (magFaultT > MAG_FAULT_TIME) {
                resetCompassLearning(true);
            }
            return;
        }

        magFaultT = Math.max(0.0, magFaultT - ds);

        if (Math.abs(e) < MAG_DEADBAND_DEG) {
            pendingErr = 0.0;
        } else {
            pendingErr = e;
        }
    }

    public synchronized void setSmoothing(double pct) {
        if (!Double.isFinite(pct)) pct = DEFAULT_SMOOTHING;
        pct = clamp(pct, 0.0, 100.0);
        smoothPct = pct;
        smoothing = 30.0 - pct * 0.28;
    }

    public synchronized double getSmoothing() {
        return smoothPct;
    }

    public synchronized void setStability(double pct) {
        if (!Double.isFinite(pct)) pct = 0.0;
        pct = clamp(pct, 0.0, 100.0);
        stabPct = pct;
        stabMin = Math.pow(STAB_MIN, pct / 100.0);
    }

    public synchronized double getStability() {
        return stabPct;
    }

    public synchronized void setBias(double x, double y, double z) {
        biasX = Double.isFinite(x) ? x : 0.0;
        biasY = Double.isFinite(y) ? y : 0.0;
        biasZ = Double.isFinite(z) ? z : 0.0;
        refX = biasX;
        refY = biasY;
        refZ = biasZ;
    }

    public synchronized double getBiasX() { return biasX; }
    public synchronized double getBiasY() { return biasY; }
    public synchronized double getBiasZ() { return biasZ; }

    private void restartCollection() {
        if (cal == null) return;
        cal.settle = CAL_SETTLE;
        cal.elapsed = 0.0;
        cal.n = 0;
        cal.sx = 0.0; cal.sy = 0.0; cal.sz = 0.0;
        cal.sx2 = 0.0; cal.sy2 = 0.0; cal.sz2 = 0.0;
    }

    public synchronized void startCalibration(double seconds, CalibrationCallback onDone) {
        cal = new CalibrationState();
        cal.duration = seconds > 0.0 ? seconds : 2.0;
        cal.total = 0.0;
        cal.onDone = onDone;
        restartCollection();
    }

    public synchronized boolean isCalibrating() {
        return cal != null;
    }

    private static double stdOf(double sum, double sum2, int n) {
        double mean = sum / n;
        double var = sum2 / n - mean * mean;
        if (var < 0.0) var = 0.0;
        return Math.sqrt(var);
    }

    private void runCalibration(double gx, double gy, double gz, double dt) {
        cal.total += dt;

        if (cal.total > CAL_TIMEOUT) {
            CalibrationCallback done = cal.onDone;
            double bx = biasX, by = biasY, bz = biasZ;
            cal = null;
            if (done != null) done.onDone(false, bx, by, bz);
            return;
        }

        double mx = gx - biasX;
        double my = gy - biasY;
        double mz = gz - biasZ;
        double dps = Math.sqrt(mx * mx + my * my + mz * mz) * RAD_TO_DEG;
        if (dps > CAL_MOTION_DPS) {
            restartCollection();
            return;
        }

        if (cal.settle > 0.0) {
            cal.settle -= dt;
            return;
        }

        cal.sx += gx;
        cal.sy += gy;
        cal.sz += gz;
        cal.sx2 += gx * gx;
        cal.sy2 += gy * gy;
        cal.sz2 += gz * gz;
        cal.n++;
        cal.elapsed += dt;

        if (cal.elapsed >= cal.duration && cal.n > 0) {
            int n = cal.n;
            double worst = Math.max(
                    stdOf(cal.sx, cal.sx2, n),
                    Math.max(stdOf(cal.sy, cal.sy2, n), stdOf(cal.sz, cal.sz2, n))
            ) * RAD_TO_DEG;

            if (worst > CAL_STD_DPS) {
                restartCollection();
                return;
            }

            biasX = cal.sx / n;
            biasY = cal.sy / n;
            biasZ = cal.sz / n;
            refX = biasX;
            refY = biasY;
            refZ = biasZ;
            CalibrationCallback done = cal.onDone;
            double bx = biasX, by = biasY, bz = biasZ;
            cal = null;
            reset();
            if (done != null) done.onDone(true, bx, by, bz);
        }
    }

    public synchronized void update(double gx, double gy, double gz, double dt, Orientation out) {
        dt = clampDt(dt);
        if (dt == 0.0) {
            if (out != null) {
                out.yaw = yaw;
                out.pitch = pitch;
                out.roll = roll;
            }
            return;
        }

        if (!Double.isFinite(gx)) gx = 0.0;
        if (!Double.isFinite(gy)) gy = 0.0;
        if (!Double.isFinite(gz)) gz = 0.0;

        clock += dt;
        gAge += dt;

        if (cal != null) {
            runCalibration(gx, gy, gz, dt);
            if (out != null) {
                out.yaw = yaw;
                out.pitch = pitch;
                out.roll = roll;
            }
            return;
        }

        double rx = gx - biasX;
        double ry = gy - biasY;
        double rz = gz - biasZ;
        double dps = Math.sqrt(rx * rx + ry * ry + rz * rz) * RAD_TO_DEG;

        double kw = 1.0 - Math.exp(-dt / STILL_WINDOW);
        mvx += (rx - mvx) * kw;
        mvy += (ry - mvy) * kw;
        mvz += (rz - mvz) * kw;
        double ddx = rx - mvx;
        double ddy = ry - mvy;
        double ddz = rz - mvz;
        varLP += ((ddx * ddx + ddy * ddy + ddz * ddz) - varLP) * kw;

        double rms = Math.sqrt(varLP) * RAD_TO_DEG;
        double meanDps = Math.sqrt(mvx * mvx + mvy * mvy + mvz * mvz) * RAD_TO_DEG;

        if (rms < STILL_RMS_DPS && meanDps < STILL_MEAN_DPS) {
            stillTime += dt;
        } else {
            stillTime = 0.0;
        }

        if (rms < BIAS_RMS_DPS && meanDps < BIAS_MEAN_DPS) {
            strictTime += dt;
        } else {
            strictTime = 0.0;
        }

        if (AUTO_BIAS && strictTime >= BIAS_STILL_TIME) {
            double k = 1.0 - Math.exp(-dt / BIAS_TAU);
            double dev = BIAS_MAX_DEV_DPS / RAD_TO_DEG;
            biasX = clamp(biasX + mvx * k, refX - dev, refX + dev);
            biasY = clamp(biasY + mvy * k, refY - dev, refY + dev);
            biasZ = clamp(biasZ + mvz * k, refZ - dev, refZ + dev);
        }

        speed += (dps - speed) * (1.0 - Math.exp(-dt / 0.03));

        double cx = 0.0, cy = 0.0, cz = 0.0;
        if (tiltEnabled && !tiltFault && hasG && gAge < 0.3) {
            if (!hasRef) {
                captureRef();
            } else if (Math.abs(gMag - 1.0) < TILT_MAG_TOL) {
                double gain = TILT_KP * Math.max(0.0, 1.0 - speed / TILT_SPEED_MAX);
                if (gain > 0.0) {
                    rotMatrix(qw, qx, qy, qz, rTmp);
                    double vx = rTmp[0] * gFx + rTmp[3] * gFy + rTmp[6] * gFz;
                    double vy = rTmp[1] * gFx + rTmp[4] * gFy + rTmp[7] * gFz;
                    double vz = rTmp[2] * gFx + rTmp[5] * gFy + rTmp[8] * gFz;

                    double ex = gvy * vz - gvz * vy;
                    double ey = gvz * vx - gvx * vz;
                    double ez = gvx * vy - gvy * vx;

                    double sinE = Math.sqrt(ex * ex + ey * ey + ez * ez);
                    double errDeg = Math.asin(Math.min(1.0, sinE)) * RAD_TO_DEG;
                    tiltErrLP += (errDeg - tiltErrLP) * (1.0 - Math.exp(-dt));
                    if (tiltErrLP > TILT_FAULT_DEG) {
                        tiltFaultTime += dt;
                    } else {
                        tiltFaultTime = Math.max(0.0, tiltFaultTime - dt);
                    }
                    if (tiltFaultTime > TILT_FAULT_TIME) {
                        tiltFault = true;
                    } else {
                        cx = ex * gain;
                        cy = ey * gain;
                        cz = ez * gain;
                    }
                }
            }
        }

        integrate(rx + cx, ry + cy, rz + cz, dt);

        qmul(qrw, -qrx, -qry, -qrz, qw, qx, qy, qz, qTmp);
        quatToAngles(qTmp[0], qTmp[1], qTmp[2], qTmp[3], aTmp);
        double rawYaw = wrap180(aTmp[0] + yawTrim);
        double rawPitch = aTmp[1];
        double rawRoll = aTmp[2];

        boolean compassActive = magOn && magLearned && hasCenter;
        if (compassActive && Math.abs(pendingErr) >= MAG_DEADBAND_DEG) {
            double step = pendingErr * (1.0 - Math.exp(-dt / MAG_TAU));
            double maxStep = MAG_ECC_MAX_DPS * dt;
            if (step > maxStep) step = maxStep;
            else if (step < -maxStep) step = -maxStep;
            yawTrim = wrap180(yawTrim + step);
            rawYaw = wrap180(rawYaw + step);
            pendingErr -= step;
            if (Math.abs(pendingErr) < (MAG_DEADBAND_DEG * 0.5)) {
                pendingErr = 0.0;
            }
        } else if (YAW_AUTOCENTER && !compassActive
                && stillTime >= AC_STILL_TIME && Math.abs(rawYaw) < AC_RANGE) {
            double d = rawYaw * (1.0 - Math.exp(-dt / AC_TAU));
            yawTrim = wrap180(yawTrim - d);
            rawYaw = wrap180(rawYaw - d);
        }
        lastYawRaw = rawYaw;

        double eyaw = wrap180(rawYaw - yaw);
        double epitch = rawPitch - pitch;
        double eroll = wrap180(rawRoll - roll);

        double rate = smoothing + SPEED_GAIN * speed;
        if (stabMin < 1.0) {
            double e2 = eyaw * eyaw + epitch * epitch + eroll * eroll;
            double z2 = STAB_ZONE * STAB_ZONE;
            rate *= (stabMin + (1.0 - stabMin) * e2 / (z2 + e2));
        }

        double a = 1.0 - Math.exp(-rate * dt);

        yaw = wrap180(yaw + eyaw * a);
        pitch = pitch + epitch * a;
        roll = wrap180(roll + eroll * a);

        if (out != null) {
            out.yaw = yaw;
            out.pitch = pitch;
            out.roll = roll;
        }
    }

    public synchronized void get(Orientation out) {
        out.yaw = yaw;
        out.pitch = pitch;
        out.roll = roll;
    }

    public synchronized void setOrientation(double y, double p, double r) {
        double psi = -y / RAD_TO_DEG;
        double theta = p / RAD_TO_DEG;
        double phi = -r / RAD_TO_DEG;

        double[] wxyz = new double[4];
        qmul(Math.cos(psi / 2.0), 0.0, 0.0, Math.sin(psi / 2.0),
                Math.cos(theta / 2.0), Math.sin(theta / 2.0), 0.0, 0.0, wxyz);
        double[] rw = new double[4];
        qmul(wxyz[0], wxyz[1], wxyz[2], wxyz[3],
                Math.cos(phi / 2.0), 0.0, Math.sin(phi / 2.0), 0.0, rw);
        double[] res = new double[4];
        qmul(qrw, qrx, qry, qrz, rw[0], rw[1], rw[2], rw[3], res);

        qw = res[0]; qx = res[1]; qy = res[2]; qz = res[3];
        yawTrim = 0.0;
        lastYawRaw = y;
        clearCompassAnchor();
        yaw = y;
        pitch = p;
        roll = r;
    }

    public synchronized void recenter() {
        qrw = qw; qrx = qx; qry = qy; qrz = qz;
        yawTrim = 0.0;
        lastYawRaw = 0.0;
        clearCompassAnchor();
        yaw = 0.0;
        pitch = 0.0;
        roll = 0.0;

        if (tiltFault) {
            tiltFault = false;
            tiltFaultTime = 0.0;
            tiltErrLP = 0.0;
            hasRef = false;
        }
    }

    public synchronized void reset() {
        qw = 1.0; qx = 0.0; qy = 0.0; qz = 0.0;
        qrw = 1.0; qrx = 0.0; qry = 0.0; qrz = 0.0;
        yawTrim = 0.0;
        lastYawRaw = 0.0;
        clearCompassAnchor();
        yaw = 0.0;
        pitch = 0.0;
        roll = 0.0;
        speed = 0.0;
        mvx = 0.0; mvy = 0.0; mvz = 0.0;
        varLP = (10.0 / RAD_TO_DEG) * (10.0 / RAD_TO_DEG);
        stillTime = 0.0;
        strictTime = 0.0;
        hasRef = false;
        tiltFaultTime = 0.0;
        tiltErrLP = 0.0;
    }
}
