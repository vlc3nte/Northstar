package com.whiff.northstar.core;

/**
 * Port of core/tracking.lua.
 * Applies center offset and optional experimental neck-pivot translation approximation.
 */
public final class Tracking {

    public static final class Pose {
        public double x;
        public double y;
        public double z;
        public double yaw;
        public double pitch;
        public double roll;

        public void copyFrom(Pose other) {
            this.x = other.x;
            this.y = other.y;
            this.z = other.z;
            this.yaw = other.yaw;
            this.pitch = other.pitch;
            this.roll = other.roll;
        }
    }

    private double zeroYaw;
    private double zeroPitch;
    private double zeroRoll;
    private boolean pivotEnabled = false;
    private double pivotRadius = 10.0; // cm, approximate neck pivot distance

    public void setCenter(double yaw, double pitch, double roll) {
        zeroYaw = yaw;
        zeroPitch = pitch;
        zeroRoll = roll;
    }

    public void computePose(double yaw, double pitch, double roll, Pose out) {
        double y = yaw - zeroYaw;
        double p = pitch - zeroPitch;
        double r = roll - zeroRoll;

        double x = 0.0;
        double py = 0.0;
        double z = 0.0;

        if (pivotEnabled) {
            double yr = Math.toRadians(y);
            double pr = Math.toRadians(p);
            x = Math.sin(yr) * pivotRadius;
            py = Math.sin(pr) * pivotRadius;
            z = (1.0 - Math.cos(yr) * Math.cos(pr)) * pivotRadius;
        }

        out.x = x;
        out.y = py;
        out.z = z;
        out.yaw = y;
        out.pitch = p;
        out.roll = r;
    }

    public Pose getPose(double yaw, double pitch, double roll) {
        Pose pose = new Pose();
        computePose(yaw, pitch, roll, pose);
        return pose;
    }

    public void setPivotEnabled(boolean enabled) {
        pivotEnabled = enabled;
    }

    public boolean isPivotEnabled() {
        return pivotEnabled;
    }

    public void setPivotRadius(double cm) {
        if (!Double.isFinite(cm)) cm = 10.0;
        pivotRadius = Math.max(1.0, Math.min(25.0, cm));
    }
}
