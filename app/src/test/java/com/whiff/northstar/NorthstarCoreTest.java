package com.whiff.northstar;

import com.whiff.northstar.core.Calibration;
import com.whiff.northstar.core.Config;
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Network;
import com.whiff.northstar.core.Serializer;
import com.whiff.northstar.core.Tracking;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NorthstarCoreTest {

    @Test
    public void serializerPacksSixLittleEndianDoubles() {
        byte[] packet = Serializer.packPose(1.5, -2.25, 0.0, 45.75, -12.5, 3.125);
        assertEquals(48, packet.length);

        ByteBuffer buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1.5, buf.getDouble(), 0.0);
        assertEquals(-2.25, buf.getDouble(), 0.0);
        assertEquals(0.0, buf.getDouble(), 0.0);
        assertEquals(45.75, buf.getDouble(), 0.0);
        assertEquals(-12.5, buf.getDouble(), 0.0);
        assertEquals(3.125, buf.getDouble(), 0.0);
    }

    @Test
    public void serializerSanitizesNonFiniteAndNegativeZero() {
        byte[] packet = Serializer.packPose(
                Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.0, 0.0, 1.0);
        ByteBuffer buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 5; i++) {
            assertEquals(0L, buf.getLong());
        }
        assertEquals(1.0, buf.getDouble(), 0.0);
    }

    @Test
    public void fusionWrap180MatchesLuaFloorModulo() {
        assertEquals(0.0, Fusion.wrap180(0.0), 1e-9);
        assertEquals(0.0, Fusion.wrap180(360.0), 1e-9);
        assertEquals(-180.0, Fusion.wrap180(180.0), 1e-9);
        assertEquals(-180.0, Fusion.wrap180(-180.0), 1e-9);
        assertEquals(-170.0, Fusion.wrap180(190.0), 1e-9);
        assertEquals(170.0, Fusion.wrap180(-190.0), 1e-9);
        assertEquals(-10.0, Fusion.wrap180(350.0), 1e-9);
    }

    @Test
    public void fusionIntegrates400HzYawAndRecenters() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        fusion.setSmoothing(0.0); // fast response
        fusion.setStability(0.0); // disable stability damping for pure integration test
        Fusion.Orientation out = new Fusion.Orientation();

        // 1 rad/s around +Z for 0.5 s at 400 Hz => ~28.6479 deg (yaw inverted)
        double dt = 1.0 / 400.0;
        for (int i = 0; i < 200; i++) {
            fusion.update(0.0, 0.0, 1.0, dt, out);
        }
        double expected = -Math.toDegrees(0.5);
        assertEquals(expected, out.yaw, 1.5);
        assertEquals(0.0, out.pitch, 0.1);
        assertEquals(0.0, out.roll, 0.1);

        fusion.recenter();
        fusion.get(out);
        assertEquals(0.0, out.yaw, 1e-9);
        assertEquals(0.0, out.pitch, 1e-9);
        assertEquals(0.0, out.roll, 1e-9);
    }

    @Test
    public void fusionCalibrationLearnsGyroBias() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        boolean[] called = {false};
        boolean[] success = {false};
        double[] bias = new double[3];

        fusion.startCalibration(0.5, (ok, bx, by, bz) -> {
            called[0] = true;
            success[0] = ok;
            bias[0] = bx;
            bias[1] = by;
            bias[2] = bz;
        });

        Fusion.Orientation out = new Fusion.Orientation();
        double dt = 0.005; // 200 Hz
        for (int i = 0; i < 300 && !called[0]; i++) {
            fusion.update(0.01, -0.02, 0.03, dt, out);
        }

        assertTrue(called[0]);
        assertTrue(success[0]);
        assertEquals(0.01, bias[0], 1e-6);
        assertEquals(-0.02, bias[1], 1e-6);
        assertEquals(0.03, bias[2], 1e-6);
    }

    @Test
    public void calibrationAccumulatorAveragesSamples() {
        Calibration cal = new Calibration();
        cal.begin(0L, 100L);
        assertTrue(cal.isCollecting());
        assertFalse(cal.add(1.0, 2.0, 3.0, 50L));
        assertTrue(cal.add(3.0, 4.0, 5.0, 100L));
        assertTrue(cal.isReady());
        assertEquals(2.0, cal.getBiasX(), 1e-9);
        assertEquals(3.0, cal.getBiasY(), 1e-9);
        assertEquals(4.0, cal.getBiasZ(), 1e-9);
        assertEquals(2, cal.sampleCount());
    }

    @Test
    public void trackingAppliesCenterAndPivot() {
        Tracking tracking = new Tracking();
        tracking.setCenter(10.0, -5.0, 2.0);
        Tracking.Pose p = tracking.getPose(20.0, 5.0, 7.0);
        assertEquals(0.0, p.x, 1e-9);
        assertEquals(10.0, p.yaw, 1e-9);
        assertEquals(10.0, p.pitch, 1e-9);
        assertEquals(5.0, p.roll, 1e-9);

        tracking.setPivotEnabled(true);
        tracking.setPivotRadius(10.0);
        Tracking.Pose pv = tracking.getPose(100.0, -5.0, 2.0); // 90 deg yaw
        assertEquals(10.0, pv.x, 1e-6);
        assertEquals(0.0, pv.y, 1e-6);
        assertEquals(10.0, pv.z, 1e-6);
    }

    @Test
    public void networkValidatesIpAndPort() {
        assertTrue(Network.isValidIp("192.168.15.3"));
        assertTrue(Network.isValidIp("10.0.0.1"));
        assertFalse(Network.isValidIp("999.0.0.1"));
        assertFalse(Network.isValidIp("192.168.1"));
        assertFalse(Network.isValidIp("abc.def.ghi.jkl"));
        assertTrue(Network.isValidPort(4242));
        assertFalse(Network.isValidPort(0));
        assertFalse(Network.isValidPort(70000));
    }

    @Test
    public void configAndFusionDefaultsMatchSpec() {
        assertEquals(80.0, Config.DEFAULT_SMOOTHING, 1e-9);
        assertEquals(50.0, Config.DEFAULT_STABILITY, 1e-9);
        assertEquals(75, Config.DEFAULT_OUTPUT_HZ);
        assertEquals(Config.MIN_OUTPUT_HZ, Config.clampOutputHz(1));
        assertEquals(Config.MAX_OUTPUT_HZ, Config.clampOutputHz(500));
        assertEquals(75, Config.clampOutputHz(75));

        Fusion fusion = new Fusion();
        assertEquals(80.0, fusion.getSmoothing(), 1e-9);
        assertEquals(50.0, fusion.getStability(), 1e-9);
    }

    @Test
    public void fusionCompassEmitsVote1AndVote2Alerts() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        fusion.setCompassAssist(true);
        assertEquals(0, fusion.consumeVoteAlert());

        // Settle initial compass ring buffer and anchor while stationary (yaw = 0, heading = 100)
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(100.0);
        }
        assertEquals(0, fusion.consumeVoteAlert());

        // Vote 1: integrate gyro yaw ~+20 deg (negative Z rad/s), settle with heading 120 deg
        double stepRad = Math.toRadians(20.0) / 20.0;
        for (int i = 0; i < 20; i++) {
            fusion.update(0.0, 0.0, -stepRad / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(120.0);
        }
        assertEquals(1, fusion.consumeVoteAlert());
        assertEquals(0, fusion.consumeVoteAlert());

        // Vote 2: integrate gyro yaw another ~+20 deg, settle with heading 140 deg
        for (int i = 0; i < 20; i++) {
            fusion.update(0.0, 0.0, -stepRad / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(140.0);
        }
        assertEquals(2, fusion.consumeVoteAlert());
        assertEquals(0, fusion.consumeVoteAlert());
        assertEquals("ok", fusion.getCompassState());
    }
}
