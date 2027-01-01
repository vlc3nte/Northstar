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

        // Vote 1: integrate gyro yaw ~-15 deg (negative), settle with heading 115 deg
        double stepNeg = -Math.toRadians(15.0) / 20.0;
        for (int i = 0; i < 20; i++) {
            fusion.update(0.0, 0.0, stepNeg / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(115.0);
        }
        assertEquals(1, fusion.consumeVoteAlert());
        assertEquals(0, fusion.consumeVoteAlert());

        // Vote 2: integrate gyro yaw ~+30 deg (moving from -15 to +15, so dy = +15), settle with heading 85 deg
        double stepPos = Math.toRadians(30.0) / 40.0;
        for (int i = 0; i < 40; i++) {
            fusion.update(0.0, 0.0, stepPos / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(85.0);
        }
        assertEquals(2, fusion.consumeVoteAlert());
        assertEquals(0, fusion.consumeVoteAlert());
        assertEquals("ok", fusion.getCompassState());
    }

    @Test
    public void fusionMotionPredictionExtrapolatesYawForward() {
        Fusion f0 = new Fusion();
        f0.setTiltCorrection(false);
        f0.setSmoothing(0.0);
        f0.setStability(0.0);
        f0.setPredictionMs(0.0);

        Fusion fPred = new Fusion();
        fPred.setTiltCorrection(false);
        fPred.setSmoothing(0.0);
        fPred.setStability(0.0);
        fPred.setPredictionMs(20.0); // 20 ms prediction lookahead

        Fusion.Orientation out0 = new Fusion.Orientation();
        Fusion.Orientation outPred = new Fusion.Orientation();

        double dt = 1.0 / 400.0;
        // Turn at 1 rad/s around Z axis for 0.5 s (~28.6 deg/s)
        for (int i = 0; i < 200; i++) {
            f0.update(0.0, 0.0, 1.0, dt, out0);
            fPred.update(0.0, 0.0, 1.0, dt, outPred);
        }

        // With 20 ms lookahead at 1 rad/s (~57.3 deg/s), yaw should be ~1.14 deg further ahead (more negative since yaw is inverted)
        assertTrue(outPred.yaw < out0.yaw - 0.3);

        // When motion stops, prediction should gracefully settle back to zero lookahead
        for (int i = 0; i < 200; i++) {
            f0.update(0.0, 0.0, 0.0, dt, out0);
            fPred.update(0.0, 0.0, 0.0, dt, outPred);
        }
        assertEquals(out0.yaw, outPred.yaw, 0.2);
    }

    @Test
    public void fusionRejectsMagneticInterferenceWithHysteresis() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        fusion.setCompassAssist(true);

        // Hold still long enough for varLP to settle and stillTime >= 0.5s
        for (int i = 0; i < 40; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
        }

        // Before 30 samples are collected, interference must NOT trigger
        for (int i = 0; i < 29; i++) {
            fusion.setMag(30.0, 40.0, 0.0); // 50 uT
        }
        assertFalse(fusion.isMagInterfered(90.0, 120.0, 0.0)); // 150 uT still allowed while averaging

        // 30th sample completes the average baseline (50 uT)
        fusion.setMag(30.0, 40.0, 0.0);

        // 12% diff (magnitude 56 uT -> 12% diff) when OK should NOT trigger rejection
        assertFalse(fusion.isMagInterfered(33.6, 44.8, 0.0));

        // 18% diff (magnitude 59 uT -> 18% diff) triggers rejection
        assertTrue(fusion.isMagInterfered(35.4, 47.2, 0.0));

        // Once rejected, 12% diff (magnitude 56 uT) should STILL stay rejected (hysteresis hold above 10%)
        assertTrue(fusion.isMagInterfered(33.6, 44.8, 0.0));

        // When diff drops below 10% (magnitude 53 uT -> 6% diff), it recovers to OK
        assertFalse(fusion.isMagInterfered(31.8, 42.4, 0.0));
    }

    @Test
    public void fusionRecenterResetsAndReaveragesMagBaseline() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        fusion.setCompassAssist(true);

        // Hold still long enough for varLP to settle and stillTime >= 0.5s
        for (int i = 0; i < 40; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
        }

        // Lock initial baseline at 50 uT (30 samples)
        for (int i = 0; i < 30; i++) {
            fusion.setMag(30.0, 40.0, 0.0);
        }
        // 80 uT is strongly rejected against 50 uT baseline (60% diff)
        assertTrue(fusion.isMagInterfered(48.0, 64.0, 0.0));

        // Recenter clears the old baseline so a new headset field can be learned without interference lockout
        fusion.recenter();
        assertFalse(fusion.isMagInterfered(48.0, 64.0, 0.0));

        // Average 15 samples at 60 uT + 15 samples at 100 uT -> expected baseline = 80 uT
        for (int i = 0; i < 15; i++) {
            fusion.setMag(36.0, 48.0, 0.0); // 60 uT
        }
        for (int i = 0; i < 15; i++) {
            fusion.setMag(60.0, 80.0, 0.0); // 100 uT
        }

        // 80 uT is OK; 96 uT (20% above 80 uT) is rejected
        assertFalse(fusion.isMagInterfered(48.0, 64.0, 0.0));
        assertTrue(fusion.isMagInterfered(57.6, 76.8, 0.0));
    }

    @Test
    public void presetModelAndSummaryFormat() {
        com.whiff.northstar.core.Preset p = new com.whiff.northstar.core.Preset(
                "COCKPIT", 80.0, 60.0, 15.0, 120, true, true, true, false
        );
        assertEquals("COCKPIT", p.name);
        assertEquals("SMOOTH 80%  •  STAB 60%  •  PRED 15ms  •  120Hz", p.getSummary());

        com.whiff.northstar.core.Preset copy = p.copy();
        assertEquals("COCKPIT", copy.name);
        assertEquals(80.0, copy.smoothing, 1e-9);
        assertEquals(60.0, copy.stability, 1e-9);
        assertEquals(15.0, copy.predictionMs, 1e-9);
        assertEquals(120, copy.outputHz);
        assertTrue(copy.volumeRecenter);
        assertTrue(copy.adaptiveColors);
        assertTrue(copy.tiltCorrection);
        assertFalse(copy.compassAssist);
    }

    @Test
    public void presetNameSanitizationAndSafeguards() {
        assertEquals("TEST", com.whiff.northstar.core.PresetManager.sanitizeName("  TEST \n\r "));
        assertEquals("SHORT_NAME", com.whiff.northstar.core.PresetManager.sanitizeName("SHORT_NAME"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 30; i++) sb.append("A");
        assertEquals(24, com.whiff.northstar.core.PresetManager.sanitizeName(sb.toString()).length());
    }

    @Test
    public void fusionCompassInvertedSignLearning() {
        Fusion fusion = new Fusion();
        fusion.setTiltCorrection(false);
        fusion.setCompassAssist(true);

        // 1. Settle initial compass ring buffer and anchor while stationary (yaw = 0, heading = 100)
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(100.0);
        }
        assertEquals("learning", fusion.getCompassState());

        // 2. Turn left (negative sensor yaw dy = -15 deg), magnetic heading rises (inverted: d = +15 deg) -> vote 1 (-1)
        double stepNeg = -Math.toRadians(15.0) / 20.0;
        for (int i = 0; i < 20; i++) {
            fusion.update(0.0, 0.0, stepNeg / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(115.0); // heading increased when yaw decreased (ratio = -1)
        }
        assertEquals(1, fusion.consumeVoteAlert());

        // 3. Turn right (positive sensor yaw dy = +15 deg), magnetic heading drops (inverted: d = -15 deg) -> vote 2 (-1)
        double stepPos = Math.toRadians(30.0) / 40.0;
        for (int i = 0; i < 40; i++) {
            fusion.update(0.0, 0.0, stepPos / 0.02, 0.02, null);
        }
        for (int i = 0; i < 120; i++) {
            fusion.update(0.0, 0.0, 0.0, 0.05, null);
            fusion.setCompass(85.0); // heading decreased when yaw increased (ratio = -1)
        }
        assertEquals(2, fusion.consumeVoteAlert());
        assertEquals("ok", fusion.getCompassState());
    }
}
