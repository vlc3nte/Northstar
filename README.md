# Northstar
### Android Head Tracker for DCS / OpenTrack

Northstar is a high-performance Android head tracking application designed for flight simulation. Built with responsiveness, precision, and reliability in mind, it transforms your Android device into a wireless 6-DOF head tracker for **DCS World**, **OpenTrack**, and other compatible simulators.

Designed to take advantage of modern smartphone sensors, Northstar delivers high-frequency motion tracking with minimal latency over your local Wi-Fi network.

---

## Download

Download the latest signed APK from the **[Releases](../../releases)** page.

## VirusTotal scan

https://www.virustotal.com/gui/file/b0cb68d4c78e8c97fc02e41005f17564903912fbf73ff78c3e8729e1df0210f2

(This is the bare minimum for a closed-source app, it still doesn't prove much on the inside but it is something that I can do)

---

## Features

- **High-frequency motion tracking:** Supports gyroscope sampling rates of up to approximately **400–420 Hz** on compatible devices.
- **6-DOF tracking:** Provides yaw, pitch, roll, and optional positional tracking.
- **Advanced sensor fusion:** Combines motion sensors to deliver stable and responsive head tracking.
- **Wireless UDP streaming:** Transmits tracking data directly to OpenTrack over your local network.
- **Background tracking:** Keep tracking active with the display turned off using `LOCK SENSOR`.
- **Intelligent calibration:** Includes manual gyroscope calibration and automatic drift compensation.
- **Compass Assist:** Optional magnetic heading assistance to reduce long-term yaw drift.
- **Adaptive smoothing:** Balances tracking stability and responsiveness according to head movement.
- **Custom HUD:** Minimalist dashboard with live telemetry, adaptive colors, and dynamic backgrounds.
- **Headset-friendly controls:** Recenter and calibration shortcuts using physical volume buttons.

---

## Architecture

Northstar uses a sensor processing pipeline designed to provide stable, responsive head tracking under gameplay conditions.

### Sensor Fusion

Northstar combines gyroscope and accelerometer measurements through quaternion-based orientation integration.

Its tracking pipeline basically is:

- **Gyroscope integration:** Continuous orientation tracking with calibrated angular velocity.
- **Automatic bias compensation:** Adaptive drift correction using motion and stillness detection.
- **Motion-aware calibration:** Calibration designed to tolerate minor involuntary movement while maintaining reliable reference measurements.
- **Gravity-based correction:** Accelerometer-assisted pitch and roll stabilization.
- **Optional compass assistance:** Magnetometer-based heading reference to help mitigate longterm yaw drift.

### Adaptive Tracking

Northstar uses adaptive filtering to balance responsiveness and stability.

- **Adaptive smoothing:** Dynamically adjusts filtering behavior according to head movement speed.
- **Stability control:** Reduces unwanted micro-movements without unnecessarily reducing intentional head movement.
- **Yaw stabilization:** Provides additional heading stability when compass assistance is disabled.

### Low-Latency Networking

Tracking data is transmitted to OpenTrack over UDP using a compact, compatible packet format.

The networking pipeline prioritizes the latest available tracking pose rather than accumulating outdated frames. This helps prevent latency buildup during temporary network interruptions.

### Android Integration

Northstar uses Android's native sensor framework and a dedicated processing pipeline to minimize work between sensor acquisition and network transmission.

The application is designed around responsive sensor acquisition, efficient processing, and consistent tracking output.

---

## Quick Start

### 1. OpenTrack (PC)

1. Open OpenTrack.
2. Set **Input** to `UDP over network`.
3. Set the listening port to `4242`.
4. Set **Output** to `freetrack 2.0 Enhanced`.
5. Find your PC's local IPv4 address.

Your phone and PC must be connected to the same local network.

### 2. Northstar (Android)

1. Launch Northstar.
2. Tap the circular scope to open Settings.
3. Enter your PC's IPv4 address under **Destination IP**.
4. Set the UDP port to `4242`.
5. Tap **CLOSE** to return to the dashboard.

Northstar automatically starts transmitting tracking data while active.

### 3. Mounting & Axis Configuration

- Mount your phone in portrait orientation.
- Secure it firmly to your headset.
- Verify the tracking axes using OpenTrack's input preview.
- Adjust axis mapping and response curves as necessary.

Default portrait orientation:

| Axis | Movement |
| --- | --- |
| X | Pitch |
| Y | Roll |
| Z | Yaw (inverted) |

---

## Controls & Dashboard

### Circular Scope

The central scope provides a live visualization of your head orientation.

- Heading and pitch visualization.
- Real-time roll indicator.
- Interactive access to Settings.

### Live Telemetry

The dashboard provides real-time information, including:

- YAW, PITCH, and ROLL in degrees.
- Gyroscope status.
- Compass status and diagnostic information.
- Measured gyroscope sampling frequency.

### LOCK SENSOR

Northstar supports background tracking through its dedicated sensor-lock mode.

| State | Behavior |
| --- | --- |
| LOCK SENSOR | Tracking stops when the screen turns off or the app is left inactive. |
| SENSOR LOCKED | Tracking continues with the display turned off. |

When locked, tracking can be controlled through the persistent Android notification, including **Recenter** and **Stop** actions.

### Volume Button Shortcuts

When **Volume Recenter** is enabled:

- **Quick tap:** Recenters yaw, pitch, and roll.
- **Hold for 1.5 seconds:** Starts gyroscope calibration.

Haptic feedback communicates calibration progress:

- Single pulse: Calibration started.
- Double pulse: Calibration successful.
- Triple pulse: Calibration failed or timed out.

---

## Settings Reference

| Setting | Default | Description |
| --- | --- | --- |
| Destination IP | `192.168.15.3` | PC address for UDP transmission. |
| UDP Port | `4242` | OpenTrack listening port. |
| Smoothing | `80` | Controls output smoothness and responsiveness. |
| Stability | `I forgot...` | Reduces unwanted micro-movements. |
| Volume Recenter | `true` | Enables volume button shortcuts. |
| Adaptive Colors | `true` | Dynamically adapts HUD colors to the background. |
| Tilt Correction | `true` | Helps stabilize pitch and roll. |
| Compass Assist | `false` | Enables magnetic heading assistance. |

---

## Performance

Northstar is designed to take advantage of the sensor capabilities of modern Android devices.

| Metric | Performance |
| --- | --- |
| Gyroscope sampling | Up to ~400–420 Hz |
| Default UDP transmission | 75 Hz |
| UDP protocol | OpenTrack compatible |
| Network | Local Wi-Fi |
| Tracking | 6-DOF capable |

<sub>Actual performance depends on device hardware, Android version, sensor capabilities, and network conditions.</sub>

---

## Customization

Northstar includes several personalization options:

- Dynamic HUD color adaptation.
- Randomized background selection.
- Adjustable smoothing and stability.
- Configurable compass assistance.
- Custom UDP destination and port.
- Adjustable tracking behavior.

---

## Limitations & Notes

- Volume button shortcuts require the application to be focused and the display to be active.
- Background tracking requires `SENSOR LOCKED` to remain enabled.
- UDP is connectionless, so successful transmission does not guarantee packet reception.
- Gyroscope-only yaw tracking may experience gradual drift over extended sessions.
- Compass accuracy depends on the device's magnetic sensor and surrounding magnetic interference.
- Available tracking performance varies between Android devices.

---

**Northstar**  
*I found the name cool because of the Polaris star*

(To clarify, yes it was vibecoded to an extent, Claude helped me in the original quaternion logic on the first version on Solar 2D, then Antigravity ported it to java as I have no experience with it.)
