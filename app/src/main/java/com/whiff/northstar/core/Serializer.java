package com.whiff.northstar.core;

/**
 * Port of core/serializer.lua.
 * OpenTrack UDP protocol: six IEEE-754 binary64 values, little-endian (48 bytes).
 * Order: x, y, z, yaw, pitch, roll.
 */
public final class Serializer {

    public static final int PACKET_SIZE = 48;

    private Serializer() {}

    private static double sanitize(double v) {
        if (!Double.isFinite(v) || v == 0.0) {
            return 0.0;
        }
        return v;
    }

    public static void writeDoubleLE(byte[] out, int offset, double value) {
        long bits = Double.doubleToRawLongBits(sanitize(value));
        out[offset]     = (byte) (bits & 0xFFL);
        out[offset + 1] = (byte) ((bits >>> 8) & 0xFFL);
        out[offset + 2] = (byte) ((bits >>> 16) & 0xFFL);
        out[offset + 3] = (byte) ((bits >>> 24) & 0xFFL);
        out[offset + 4] = (byte) ((bits >>> 32) & 0xFFL);
        out[offset + 5] = (byte) ((bits >>> 40) & 0xFFL);
        out[offset + 6] = (byte) ((bits >>> 48) & 0xFFL);
        out[offset + 7] = (byte) ((bits >>> 56) & 0xFFL);
    }

    public static byte[] packDouble(double v) {
        byte[] out = new byte[8];
        writeDoubleLE(out, 0, v);
        return out;
    }

    public static void packPoseInto(byte[] out, double x, double y, double z,
                                    double yaw, double pitch, double roll) {
        writeDoubleLE(out, 0, x);
        writeDoubleLE(out, 8, y);
        writeDoubleLE(out, 16, z);
        writeDoubleLE(out, 24, yaw);
        writeDoubleLE(out, 32, pitch);
        writeDoubleLE(out, 40, roll);
    }

    public static byte[] packPose(double x, double y, double z,
                                  double yaw, double pitch, double roll) {
        byte[] out = new byte[PACKET_SIZE];
        packPoseInto(out, x, y, z, yaw, pitch, roll);
        return out;
    }
}
