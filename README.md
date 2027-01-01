\<p align="center">
  \<img src="logo.png" alt="Northstar Logo" width="420" />
\</p>

---

### Android Head Tracker for OpenTrack

Northstar is a high-performance Android head tracking application designed for flight simulation. Built with responsiveness, precision, and reliability in mind, it transforms your Android device into a wireless 3-DOF head tracker for **OpenTrack** and compatible simulators.

Designed to take advantage of modern smartphone sensors, Northstar delivers high-frequency motion tracking with minimal latency over your local Wi-Fi network.

---

## Usage of AI transparency

The entire current Java version is vibecoded, because it is a **port** from the Lua prototype on **Solar 2D**. I grew up learning Lua, and when I searched an engine to test and create this app, it was the first thing that caught my mind. All the code on the multiple private Solar 2D prototypes were made by me, except most of the Fusion code, as I suck with quaternion math and calculating multiple numbers and variables packed at once, those were made with **Claude**. The GUI which I kept in the port was made by Chat GPT, because Solar 2D natively did not feature an interface creator, but the backend was mine. After another 1 hour of research I figured out I could leave the 90hz cap mark if I got access to the HIGH_SAMPLING_RATE_SENSORS permission on Android, which makes this app able to reach the 400hz polling rate, and make the feature that enables foreground service, but those were only available on Kotlin/Java. I spent hours and hours trying to make a plugin that works, but failed miserably, then I decided to port the entire thing to Android Studio, which featured the Antigravity agent, it did the port for me as I have literally no experience with Java (learning it now so I can maintain this app without asking the AI for every quirky thing). After that the only thing changed was some of the Fusion logic and the UI animation of the calibrating text.

---

## Download

Download the latest signed APK from the **[Releases](../../releases)** page.

## VirusTotal scan

https://www.virustotal.com/gui/file/c4e6c21eb945c3b7fd78ee2711cfaff5bbdc08501ca450231a82e8f98cf58b0f

---

## Features

- **High-frequency motion tracking:** Supports gyroscope sampling rates of up to approximately **400–420 Hz** on compatible devices.
- **3-DOF tracking:** Provides yaw, pitch and roll.
- **Advanced sensor fusion:** Combines motion sensors to deliver stable and responsive head tracking.
- **Wireless UDP streaming:** Transmits tracking data directly to OpenTrack over your local network.
- **Background tracking:** Keep tracking active with the display turned off using `LOCK SENSOR`.
- **Intelligent calibration:** Includes manual gyroscope calibration and automatic drift compensation.
- **Compass Assist:** Optional magnetic heading assistance to reduce long-term yaw drift.
- **Adaptive smoothing:** Balances tracking stability and responsiveness according to head movement.
- **Motion prediction:** Predicts head movement by up to **0–30 ms**, with deceleration damping to reduce overshoot when stopping.
- **Magnetic interference rejection:** Ignores compass corrections when magnetic field strength drops or spikes by **15% or more**.
- **Custom HUD:** Minimalist dashboard with live telemetry, adaptive colors, and dynamic backgrounds.
- **Presets tab:** Save, load, overwrite, and delete custom profiles alongside the built-in **DEFAULT** preset.
- **Headset-friendly controls:** Recenter and calibration shortcuts using physical volume buttons.

---

## Architecture

## How It Works

Northstar reads your phone's motion sensors directly through Android's native sensor API and sends orientation data to OpenTrack over your local Wi-Fi network.

### Sensor Fusion

- **Gyroscope integration:** Tracks continuous head rotation using calibrated angular velocity and quaternion-based orientation, avoiding gimbal lock.
- **Automatic bias compensation:** Detects when your head is still and gradually compensates for gyroscope drift.
- **Motion-aware calibration:** Accounts for small involuntary head movements during calibration, so you don't need to sit perfectly still.
- **Gravity tilt correction:** Uses the accelerometer to keep pitch and roll aligned with real-world gravity.
- **Optional compass assistance:** Uses the magnetometer as a heading reference to help reduce long-term yaw drift.
- **Magnetic interference rejection:** Ignores compass corrections when magnetic field strength drops or spikes by 15% or more.

### Adaptive Filtering

- **Speed-based smoothing:** Keeps slow, subtle glances smooth while remaining responsive during fast head turns, such as checking your six in a dogfight.
- **Stability control:** Filters out small unwanted movements when looking at cockpit instruments without adding noticeable lag to intentional movement.
- **Motion prediction:** Predicts head movement by up to 0–30 ms, using braking damping to reduce overshoot during deceleration.
- **Yaw auto-centering:** Gradually compensates for yaw drift when compass assistance is disabled.

### Low-Latency UDP Streaming

- Sends standard 48-byte little-endian `double` packets directly to OpenTrack over UDP. No PC companion server required.
- Always prioritizes the **newest tracking pose** instead of queuing outdated packets, helping prevent latency buildup during temporary Wi-Fi interruptions.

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
- Swipe horizontally or tap the scope to slide between the **Main HUD**, **Settings**, and **Presets** screens.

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
| Stability | `60` | Reduces unwanted micro-movements. |
| Prediction | `15 ms` | Motion prediction amount. Adjustable from 0–30 ms. |
| Output Rate | `120 Hz` | UDP transmission frequency. Adjustable from 15–240 Hz. |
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
| Default UDP transmission | 120 Hz |
| UDP protocol | OpenTrack compatible |
| Network | Local Wi-Fi |
| Tracking | 3-DOF capable |

\<sub>Actual performance depends on device hardware, Android version, sensor capabilities, and network conditions.\</sub>

---

## Customization

Northstar includes several personalization options:

- Dynamic HUD color adaptation.
- Randomized background selection.
- Adjustable smoothing and stability.
- Configurable compass assistance.
- Custom UDP destination and port.
- Adjustable tracking behavior.
- Motion prediction adjustment.
- Custom presets with save, load, overwrite, and delete functionality.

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
*I found the name cool because of the Polaris star, which serves as an artificial cardinal point... and because I've been kind of obsessed with stars and clouds lately.*
