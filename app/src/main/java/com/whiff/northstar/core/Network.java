package com.whiff.northstar.core;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Port of core/network.lua.
 * Streams 48-byte OpenTrack UDP pose packets off the main thread using a
 * single reusable buffer and coalesced latest-pose dispatch so the 400 Hz
 * sensor thread is never blocked by Wi-Fi latency.
 */
public final class Network {

    public static final int DEFAULT_PORT = 4242;
    private static final Pattern IPV4_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+\\.\\d+$");

    public static final class StartResult {
        public final boolean ok;
        public final String error;

        StartResult(boolean ok, String error) {
            this.ok = ok;
            this.error = error;
        }
    }

    private final Object stateLock = new Object();
    private final Object poseLock = new Object();

    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NorthstarUdpSender");
        t.setDaemon(true);
        return t;
    });

    private DatagramSocket socket;
    private InetAddress targetAddress;
    private int targetPort;
    private volatile boolean running = false;
    private volatile String destination = null;

    private final byte[] packetBuffer = new byte[Serializer.PACKET_SIZE];
    private final DatagramPacket reusablePacket = new DatagramPacket(packetBuffer, packetBuffer.length);
    private final Tracking.Pose pendingPose = new Tracking.Pose();
    private final AtomicBoolean sendScheduled = new AtomicBoolean(false);

    public static boolean isValidIp(String ip) {
        if (ip == null || !IPV4_PATTERN.matcher(ip).matches()) return false;
        String[] parts = ip.split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            try {
                int v = Integer.parseInt(p);
                if (v < 0 || v > 255) return false;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    public static boolean isValidPort(int port) {
        return port >= 1 && port <= 65535;
    }

    public StartResult start(String ip, int port) {
        stop();

        if (!isValidIp(ip)) {
            return new StartResult(false, "Enter a valid IPv4 address.");
        }
        if (!isValidPort(port)) {
            return new StartResult(false, "Invalid port.");
        }

        try {
            // Numeric IPv4 parsing without DNS blocking on the calling thread.
            String[] parts = ip.split("\\.");
            byte[] raw = new byte[]{
                    (byte) Integer.parseInt(parts[0]),
                    (byte) Integer.parseInt(parts[1]),
                    (byte) Integer.parseInt(parts[2]),
                    (byte) Integer.parseInt(parts[3])
            };
            InetAddress addr = InetAddress.getByAddress(raw);
            DatagramSocket sock = new DatagramSocket();
            sock.setTrafficClass(0x10); // IPTOS_LOWDELAY

            synchronized (stateLock) {
                socket = sock;
                targetAddress = addr;
                targetPort = port;
                destination = ip + ":" + port;
                running = true;
            }
            return new StartResult(true, null);
        } catch (Exception e) {
            return new StartResult(false, e.getMessage() != null ? e.getMessage() : e.toString());
        }
    }

    public void send(double x, double y, double z, double yaw, double pitch, double roll) {
        if (!running) return;
        synchronized (poseLock) {
            pendingPose.x = x;
            pendingPose.y = y;
            pendingPose.z = z;
            pendingPose.yaw = yaw;
            pendingPose.pitch = pitch;
            pendingPose.roll = roll;
        }
        if (sendScheduled.compareAndSet(false, true)) {
            try {
                sender.execute(this::flushLatest);
            } catch (RejectedExecutionException e) {
                sendScheduled.set(false);
            }
        }
    }

    public void send(Tracking.Pose pose) {
        if (pose == null) return;
        send(pose.x, pose.y, pose.z, pose.yaw, pose.pitch, pose.roll);
    }

    private void flushLatest() {
        sendScheduled.set(false);
        double x, y, z, yaw, pitch, roll;
        synchronized (poseLock) {
            x = pendingPose.x;
            y = pendingPose.y;
            z = pendingPose.z;
            yaw = pendingPose.yaw;
            pitch = pendingPose.pitch;
            roll = pendingPose.roll;
        }

        DatagramSocket sock;
        InetAddress addr;
        int port;
        synchronized (stateLock) {
            if (!running || socket == null || targetAddress == null) return;
            sock = socket;
            addr = targetAddress;
            port = targetPort;
        }

        try {
            Serializer.packPoseInto(packetBuffer, x, y, z, yaw, pitch, roll);
            reusablePacket.setData(packetBuffer, 0, packetBuffer.length);
            reusablePacket.setAddress(addr);
            reusablePacket.setPort(port);
            sock.send(reusablePacket);
        } catch (Exception ignored) {
            // UDP is best-effort; drop failed packet silently.
        }
    }

    public void stop() {
        DatagramSocket toClose;
        synchronized (stateLock) {
            running = false;
            destination = null;
            targetAddress = null;
            toClose = socket;
            socket = null;
        }
        if (toClose != null) {
            try {
                toClose.close();
            } catch (Exception ignored) {
            }
        }
    }

    public void shutdown() {
        stop();
        sender.shutdownNow();
    }

    public boolean isRunning() {
        return running;
    }

    public String getDestination() {
        return destination;
    }
}
