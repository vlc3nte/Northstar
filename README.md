# Northstar: Android Head Tracker for DCS / OpenTrack

Northstar is a minimalist, high-frequency Android head tracker ported from Solar2D to native Java for direct access to fast hardware sensors (e.g. **~400–420 Hz** gyroscope on a Motorola G15). It fuses gyroscope, accelerometer, and optional magnetometer data using quaternion integration and streams 6-DOF orientation packets to **OpenTrack** over local UDP.

---

## Features

- **High-rate sensor pipeline**: runs `Sensor.TYPE_GYROSCOPE` at `SENSOR_DELAY_FASTEST` on a dedicated background `HandlerThread` (`NorthstarSensorThread`) with nanosecond `event.timestamp` deltas and zero per-frame allocations.
- **Background / screen-off tracking (`LOCK SENSOR`)**: runs inside a foreground service (`TrackingService`) with a `PARTIAL_WAKE_LOCK` and `WIFI_MODE_FULL_LOW_LATENCY` lock so tracking keeps streaming with the display off.
- **OpenTrack UDP protocol**: sends 48-byte little-endian IEEE-754 binary64 packets (`x, y, z, yaw, pitch, roll`) at 75 Hz by default on a dedicated, coalesced UDP sender thread so Wi-Fi stalls never block the sensor loop.
- **Quaternion sensor fusion**: no gimbal lock or cross-axis coupling, adaptive smoothing with a soft stability zone, strict auto-bias learning, loose stillness yaw autocenter, gravity tilt correction with fault detection, and optional independent compass assist.
- **Headset-friendly controls**: quick-tap volume button to recenter, or **hold volume button for 1.5 s** to calibrate the gyroscope with distinct haptic feedback and an animated `CALIBRATING...` dashboard indicator.
- **Adaptive HUD**: pre-blurred random backgrounds with automatic HSV palette extraction (`Theme.java`), scaled uniformly to the original **390×844** virtual canvas.

---

## Quick Start

1. **OpenTrack (PC)**
   - Set **Input** to `UDP over network` and port **`4242`** (default).
   - Set **Output** to `freetrack 2.0 Enhanced` (for DCS / most flight sims).
   - Note your PC's local IPv4 address (e.g. `192.168.15.3`). Phone and PC must be on the same local network.
2. **Northstar (Android)**
   - Launch the app and **tap the circular scope** to open **Settings**.
   - Enter your PC's **Destination IP** and **UDP Port** (`4242`). Changes validate immediately and persist to `northstar_config.json`.
   - Tap **CLOSE** to return to the dashboard. The app streams automatically while active.
3. **Mount & verify axes**
   - Mount the phone in portrait orientation.
   - Check yaw, pitch, and roll directions in OpenTrack's input preview and adjust mapping/curves in OpenTrack as needed.
   - Axis mapping (portrait): `X = Pitch`, `Y = Roll`, `Z = Yaw (inverted)`.

---

## Controls & Dashboard

- **Circular scope**: live visualization of heading/pitch (white dot) and roll (rotating horizon bar). **Tap anywhere inside the circle** to open Settings.
- **Readouts**: live `YAW`, `PITCH`, `ROLL` in degrees (updated every `100 ms`), gyroscope state (`ACTIVE` / `WAITING`), compass state/debug metrics, and measured gyroscope rate in Hz (e.g. `(420Hz)`).
- **`LOCK SENSOR` / `SENSOR LOCKED`**:
  - **Off (`LOCK SENSOR`)**: tracking stops when the screen turns off or you leave the app.
  - **On (`SENSOR LOCKED`)**: keeps the foreground service, wake lock, Wi-Fi lock, ~400 Hz sensors, and UDP streaming alive with the screen completely off. Use the notification's **Recenter** or **Stop** buttons when needed.
- **Volume button shortcuts** (when **Volume Recenter** is enabled in Settings and the app is focused):
  - **Quick tap** (`Volume Up` or `Volume Down`): recenters yaw/pitch/roll with a short single vibration (`45 ms`).
  - **Hold for 1.5 s**: skips recentering and starts a 2 s gyro bias calibration with:
    - **1 solid pulse (`140 ms`)**: calibration started (`CALIBRATING...` smoothly animates in on the dashboard).
    - **2 short pulses (`65 ms`, `90 ms` pause, `65 ms`)**: calibration succeeded and bias saved.
    - **3 quick pulses (`40 ms`)**: calibration failed / timed out (keep the phone still and try again).

---

## Settings Reference

All settings persist in `northstar_config.json` inside app internal storage (`Context.getFilesDir()`):

| Setting | Default | Description |
| --- | --- | --- |
| `ip` | `192.168.15.3` | Target PC IPv4 address for OpenTrack UDP packets. |
| `port` | `4242` | Target UDP port (`1–65535`). |
| `smoothing` | `80` | Output smoothing percentage (`0–100%`). Lower = snappier, higher = smoother. |
| `stability` | `40` | Soft stability zone (`0–100%`). Slows tiny micro-movements while keeping fast turns responsive. |
| `volumeRecenter` | `true` | Enables volume button quick-tap recenter & 1.5 s hold calibration. |
| `adaptiveColors` | `true` | Extracts HUD accent/muted/line colors from the active background image. |
| `tiltCorrection` | `true` | Uses the accelerometer gravity vector to stabilize pitch/roll drift. |
| `compassAssist` | `false` | Enables raw magnetic heading (independent of gyro fusion) to correct yaw drift. |
| `biasX/Y/Z` | `0` | Saved calibrated gyroscope bias offsets (rad/s). |

---

## How the Systems Work

### 1. Sensor Pipeline (`service/TrackingService.java`)
- **`TYPE_GYROSCOPE`** runs at `SENSOR_DELAY_FASTEST` on `NorthstarSensorThread` (`THREAD_PRIORITY_MORE_FAVORABLE`) with nanosecond timestamps. Requires `HIGH_SAMPLING_RATE_SENSORS` in `AndroidManifest.xml` for rates above 200 Hz.
- **`TYPE_ACCELEROMETER`** runs at `SENSOR_DELAY_GAME` (~50 Hz) to supply the gravity vector for tilt correction and magnetic heading.
- **`TYPE_MAGNETIC_FIELD`** runs at `SENSOR_DELAY_GAME` **only while Compass Assist is ON**. Heading is computed directly via `SensorManager.getRotationMatrix` + `getOrientation` (without Android's gyro-fused rotation vector) so the compass stays an independent yaw reference.
- Delta time (`dt`) is computed from monotonic `event.timestamp` nanoseconds (`(ts - lastGyroNs) * 1e-9`) and clamped to `[0, 0.25] s`.

### 2. Quaternion Fusion (`core/Fusion.java`)
- **Integration**: integrates calibrated angular rate `(gx - biasX, gy - biasY, gz - biasZ)` directly into quaternion `(qw, qx, qy, qz)` and normalizes.
- **Two-tier stillness detector**:
  - **Loose stillness** (`stillRmsDps = 6.0`, `stillMeanDps = 4.0`, `stillWindow = 0.8 s`): gates yaw autocenter and compass sampling.
  - **Strict stillness** (`biasRmsDps = 1.5`, `biasMeanDps = 0.8`, `biasStillTime = 1.0 s`): gates automatic bias drift learning (`biasTau = 5.0 s`), clamped within `±1.0 °/s` of the last manually calibrated reference bias so slow head turns are never absorbed as drift.
- **Calibration**: waits `0.5 s` settle time, then collects `2.0 s` of samples while total motion stays under `12.0 °/s` and per-axis std stays under `3.0 °/s` (tuned to tolerate subtle human breathing while rejecting real movement; times out at `10.0 s`).
- **Gravity tilt correction**: captures a reference gravity vector on warmup, then applies proportional roll/pitch correction (`TILT_KP = 0.5`) gated by linear acceleration (`|gMag - 1| < 0.12`) and angular speed (`< 60 °/s`). If a sustained mismatch (`> 20°` for `> 3 s`) occurs, it enters `fault` state and disables itself until recentered.
- **Compass assist**: maintains a ring buffer (`12` samples) to require a stable heading (`< 2.5°` span) while still (`> 1.8 s`). First learns the sign (`+1` or `-1`) by voting across distinct head pauses (`>= 10°` yaw change, `>= 5°` heading change, `2` votes). Once learned, applies continuous rate-limited error correction (`tau = 22 s`, max `7 °/s`, deadband `4.0°`). Sustained errors (`> 50°` for `> 4 s`) reset learning and trigger a haptic alert.
- **Yaw autocenter** (when compass is off): gently pulls small residual yaw (`< 8°`) back toward `0°` after `1.5 s` of stillness (`tau = 7.5 s`).
- **Adaptive smoothing + Stability**:
  - `smoothing = 30.0 - smoothPct * 0.28`, boosted by `SPEED_GAIN * speed` during fast turns.
  - `STABILITY` attenuates the filter rate inside the soft zone (`STAB_ZONE = 1.5°`, `STAB_MIN = 0.04`).

### 3. OpenTrack UDP Networking (`core/Serializer.java`, `core/Network.java`)
- Packet format: 6 little-endian IEEE-754 `double`s (48 bytes total): `[x, y, z, yaw, pitch, roll]`. Non-finite values and `-0.0` are sanitized to `0.0`.
- `Network` sends from a single daemon executor (`NorthstarUdpSender`) using a reusable 48-byte buffer and coalesced latest-pose delivery (`AtomicBoolean`). If Wi-Fi stalls, intermediate frames are skipped instead of queuing up latency.
- Default send cap is `SEND_HZ = 75` in `TrackingService.java` (set to `0` to send one packet per gyro reading).

### 4. Adaptive Theme & UI (`core/Theme.java`, `core/Anim.java`, `ui/*`)
- All UI elements scale uniformly using `unit = Math.min(widthPixels / 390f, heightPixels / 844f)` to match the original Solar2D virtual canvas.
- At launch, a random pre-blurred PNG from `app/src/main/assets/backgrounds/` is loaded, 15 grid points (`3×5`) are averaged directly from the `Bitmap`, and HSV colors are generated (falling back to the default teal palette if the image is too gray or dark).
- Any view registered via `theme.bind(...)` updates live when adaptive colors are toggled.

---

## Project Structure

```text
app/src/main/java/com/whiff/northstar/
├── MainActivity.java            # UI host, lifecycle binding, volume-button shortcuts
├── service/
│   └── TrackingService.java     # Foreground service, ~400 Hz sensors, WakeLock/WifiLock, haptics
├── core/
│   ├── Anim.java                # Choreographer-driven tween engine
│   ├── Calibration.java         # Standalone bias accumulator
│   ├── Config.java              # JSON config persistence (northstar_config.json)
│   ├── Fusion.java              # Quaternion integration, tilt, compass, smoothing, calibration
│   ├── Network.java             # Non-blocking coalesced UDP sender
│   ├── Serializer.java          # 48-byte little-endian IEEE-754 OpenTrack packer
│   ├── Theme.java               # Adaptive HSV color palette & listener binding
│   └── Tracking.java            # Center offset & optional neck-pivot translation
├── assets/
│   └── Backgrounds.java         # Random background loader & 3×5 RGB sampler
└── ui/
    ├── DashboardView.java       # Scope, roll bar, telemetry readouts, CALIBRATING..., LOCK SENSOR
    ├── SettingsOverlay.java     # IP/port, sliders, toggles, calibration, status line
    ├── NorthstarButton.java     # Translucent glass button with press animations
    └── NorthstarSlider.java     # Custom sleek slider
```

---

## Customizing & Tweaking

- **Add/remove backgrounds**: place pre-blurred PNG/JPG files in `app/src/main/assets/backgrounds/` and update `Backgrounds.LIST` in `assets/Backgrounds.java`.
- **Change UDP send rate**: edit `SEND_HZ` in `service/TrackingService.java` (e.g. `75`, `100`, `120`, or `0` for unlimited).
- **Tune fusion behavior**: adjust constants at the top of `core/Fusion.java`:
  - `SPEED_GAIN`, `STAB_ZONE`, `STAB_MIN` : responsiveness vs. micro-jitter stability.
  - `AUTO_BIAS`, `BIAS_RMS_DPS`, `BIAS_MEAN_DPS`, `BIAS_MAX_DEV_DPS` : auto-bias aggressiveness.
  - `CAL_SETTLE`, `CAL_MOTION_DPS`, `CAL_STD_DPS`, `CAL_TIMEOUT` : manual calibration tolerance.
  - `TILT_KP`, `TILT_SPEED_MAX`, `TILT_MAG_TOL`, `TILT_FAULT_DEG` : gravity correction.
  - `MAG_*` : compass stability, voting thresholds, deadband, and ECC speed.
- **Change complementary hue for adaptive theme**: change `HUE_SHIFT` in `core/Theme.java` (`0f` = same hue as background, `180f` = complementary).
- **Change volume-hold calibration delay**: edit `VOLUME_HOLD_CALIBRATE_MS` (`1500L`) in `MainActivity.java`.
- **Experimental neck-pivot translation**: `core/Tracking.java` already includes `setPivotEnabled(true)` and `setPivotRadius(cm)` if you want to approximate X/Y/Z translation from head rotation.

---

## Building & Testing

```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run unit tests (Serializer, Fusion, Calibration, Tracking, Network validation)
./gradlew :app:testDebugUnitTest
```

## Limitations & Notes

- Volume-button shortcuts only fire while the app window is focused (screen on). With the screen off under `SENSOR LOCKED`, recenter from OpenTrack/DCS or the notification's **Recenter** action.
- UDP is connectionless; a local send does not guarantee OpenTrack received the packet.
- Gyroscope-only yaw can drift slightly over long sessions. Use **Volume quick-tap**, **Compass Assist**, or **1.5 s hold calibration** as needed.
