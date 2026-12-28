# TarmacZero

3D procedural low-poly arcade racing game built with Kotlin, Jetpack Compose, Material 3, and OpenGL ES 3.0. Zero external 3D asset files.

**Current Version:** `0.2.1.0 (Beta)`

## Features

- **Procedural OpenGL ES 3.0 Renderer:** Custom single-context `GLSurfaceView` hosted inside Compose `AndroidView`, switching cleanly between Menu Orbit, Garage Turntable, and Race Chase modes. Chunked, distance-culled geometry (cars, rotating steered wheels, rear wing, surface-coded road ribbons, curbs, guardrails, start/finish gantry, trees, light pylons, and terrain skirts) is generated in Kotlin `FloatArray` buffers with flat vertex normals, hemisphere ambient lighting, directional sun diffuse, brake-light emissive glow, horizon fog, and lightweight weather particles.
- **Intro Circuits & 12 to 20 km Endurance Tours:** Keep **Sunline Sweeper** and **Ridge Switchback** as 3-lap intro circuits, and unlock 4 massive mixed-surface endurance loops: **Outback Canyon Run** (`12.5 km`, Dirt + Tarmacadam, dust wind), **Harbor Coast Highway** (`14.0 km`, Tarmacadam + Asphalt, light rain), **Glacier Pass Expedition** (`16.0 km`, Snow + Tarmacadam, snowfall), and **Grand Horizon Tour** (`20.0 km`, All Surfaces, twilight mist). Each track features its own locked biome and signature weather, plus a dedicated **Free Play** mode for unlocked tracks with selectable 1 to 3 lap runs.
- **120 Hz Arcade-Sim Vehicle Physics & AI Rivals:** Fixed-timestep simulation featuring torque-curved acceleration, speed-sensitive steering, Asphalt Nitro-style momentum-preserving drift slides with counter-steer stability and crisp exit straightening, visual body pitch/roll, slope alignment, 3D-skin convex hull guardrail/car collisions, wrong-way detection, and 3 waypoint-following AI rivals with corner anticipation and subtle rubber-banding.
- **Dual Input Controls (Bluetooth Gamepad + Touch Fallback):** Supports Android `KeyEvent` and `MotionEvent` (`SOURCE_JOYSTICK` / `SOURCE_GAMEPAD`): Left Stick or D-pad for steering, R2/RT (`AXIS_RTRIGGER` / `AXIS_GAS` / `R1` / `R2`) for throttle, L2/LT (`AXIS_LTRIGGER` / `AXIS_BRAKE` / `L1` / `L2`) for brake/reverse, A/Cross for handbrake/drift, and Start/Select for pause. When a gamepad is active on menus or pause/podium overlays, displays a controllable 2D virtual cursor (`L-Stick` / `D-pad` move, `A` select or drag, `B` back, `R-Stick` scroll or spin the 3D garage car) that automatically hides on direct screen touch. Automatically displays clean landscape Compose touch controls (`Left`, `Right`, `Drift`, `Brk`, `Gas`) when no gamepad is actively driving.
- **Interactive 3D Garage & Local Persistence:** Persists driver tag, credits, unlocked circuits, best lap times, best finishes, car body/accent colors, and upgrades locally via Jetpack DataStore (`Preferences DataStore`). Features a drag-to-rotate live 3D car preview, 8 body paints, 6 stripe accents, and performance upgrades (levels 1 to 5) for **Engine**, **Tires**, **Turbo**, and **Brakes** wired directly into physics tuning.
- **Local Wi-Fi / Hotspot LAN Multiplayer (2 to 4 Players):** Zero-config discovery via Android `NsdManager` (`_racepoc._udp.`) with `MulticastLock`, plus a manual IPv4 and port fallback in the Join screen. Host shows local IPv4, chooses the circuit, optionally fills empty slots with host-simulated AI, displays connected players with synced car colors, and launches synchronized 3-2-1-GO countdown starts.
- **Compact Landscape HUD & Podium Results:** Displays position, lap counter, live lap timer, best lap, speedometer with RPM bar, drift and wrong-way indicators, live Canvas track minimap with colored car dots, pause overlay, and podium finish standings with credit awards.

## How Physics, Tracks & LAN Work

TarmacZero runs a decoupled simulation, rendering, and networking pipeline built around immutable snapshots:

- **Closed Catmull-Rom Spline Tracks:** Each circuit is generated once and cached by `TrackGenerator` from closed control points with elevation coordinates. The same spline powers road/curb/guardrail mesh generation, closest-point boundary projection, slope pitch calculations, AI waypoint lookahead, and normalized minimap coordinates.
- **Upgrade-Driven Physics Math (`VehicleTuning`):**
  - **Engine (L1 to L5):** Scales top forward speed (`45.0 m/s` up to `60.2 m/s`, roughly `162` to `217 km/h`).
  - **Tires (L1 to L5):** Increases lateral grip (`8.4` up to `13.0`) and steering authority (`2.45` to `3.01 rad/s`).
  - **Turbo (L1 to L5):** Boosts acceleration curve (`22.0` up to `33.2 m/s^2`).
  - **Brakes (L1 to L5):** Strengthens braking deceleration (`34.0` up to `52.0 m/s^2`).
- **Host-Relayed Star UDP Protocol (`PacketCodec` & `LanSessionManager`):**
  - All socket I/O runs off the main and GL threads on `Dispatchers.IO` (`DatagramSocket`, default UDP port `47777`, `SO_REUSEADDR`).
  - Compact big-endian `ByteBuffer` packets carry a `TZ01` magic header, protocol version `1`, and type byte (`JOIN`, `JOIN_ACK`, `LOBBY_STATE`, `START`, `STATE`, `LEAVE`).
  - Incoming datagrams reject invalid magic/version, truncated payloads, non-finite floats (`isFinite()`), out-of-range coordinates/speeds, and stale packets via wraparound-safe `sequenceNum` checks.
  - Clients transmit local `STATE` packets at ~25 Hz (`40 ms`) to the host; the host relays all active peer and host-AI states to every connected client. Remote cars use linear position lerp and shortest-angle yaw lerp, with peers marked disconnected after `3000 ms` without packets.
  - Leaving a lobby or destroying the activity unregisters NSD services, stops discovery, releases the `MulticastLock`, and closes sockets so immediate re-hosting works cleanly.

## Version Naming System

TarmacZero uses a 4-segment `Version.Iteration.Build.Patch (Stage)` scheme:

| Segment | Meaning | When to Increment |
| :--- | :--- | :--- |
| **`Version`** | Major platform milestone | Fundamental system-wide architectural rewrites |
| **`Iteration`** | Major feature milestone | Major new features or cross-platform milestones |
| **`Build`** | Revamp milestone | Major visual, UX, or gameplay revamps |
| **`Patch`** | Maintenance patch | Minor updates, functions, bug fixes, and documentation refinements |

During active early development, builds use the **`0.2.x.x (Beta)`** track. Release builds read `versionName` from `app/build.gradle.kts`.

### Recent Milestones

- **`0.2.1.0 (Beta)`:** Added 4 huge non-self-intersecting endurance loops (**Outback Canyon Run** `12.5 km`, **Harbor Coast Highway** `14.0 km`, **Glacier Pass Expedition** `16.0 km`, **Grand Horizon Tour** `20.0 km`) with mixed surface visuals (`Asphalt`, `Tarmacadam`, `Dirt`, `Snow` ready for future surface physics), locked per-map biomes (`Coastal` and `Glacier` added), chunked distance-culled OpenGL ES 3.0 rendering with camera-anchored ground and horizon rings, lightweight per-map weather particle effects (`Mist`, `Light Rain`, `Snowfall`, `Dust Wind`), a dedicated **Free Play** screen for unlocked tracks (1 to 3 laps), and Asphalt Nitro-style momentum-preserving drift handling.
- **`0.2.0.1 (Beta)`:** Switched promo-site APK downloads to same-origin `./tarmaczero.apk` with `download="tarmaczero.apk"` and automatic GitHub Releases fallback, added pre-packed CI-injected GitHub Releases fallback (`assets-latest/manifest.json`) for anti-bot-resilient asset pack downloads, resized the default procedural **Tarmac Wheelers** car to match the `4.20 m` `.glb` fleet proportions (`0.33 m` wheels, `1.56 m` track), and upgraded guardrail and car-to-car collision to 2D outer-skin convex hulls extracted directly from each car's 3D model vertices (with curb riding flush to the visible guardrail and post-bump guardrail clamping).
- **`0.2.0.0 (Beta)`:** Added the **Garage Dealership & Modification** update featuring **Tune Points (`TP`)** with wrench icon and dynamic class tiers (`E` to `B`, with `A` to `SS+` coming soon), class-matched AI rivals, reduced race prizes, original brand emblems, per-car level `0` to `5` performance upgrades with truncated `25%` refund downgrade confirmations, Visual color tinting tab, and modular `cars` asset pack support for split body-and-wheel `.glb` vehicles.
- **`0.1.1.0 (Beta)`:** Complete **Sunlit Apex Telemetry** UI revamp across all screens and overlays. Added chamfered and slanted motorsport shape primitives (`RaceComponents`), an asymmetric Main Menu blade with diagonal `FlameOrange` slash, a broadcast race timing tower and curved 18-segment arc RPM tachometer with shift-light redline, tactile press glow/scale on steering chevrons and sculpted pedals, slimmer floating Garage rails with real `VehicleTuning` next-level delta previews, Career poster tiles with real `TrackGenerator` elevation sparklines and unlock progress bars, LAN Lobby active circuit highlight fix + jargon cleanup + `P1` to `P4` Starting Grid slot cards, and Pause/Podium overlays with a checkered finish header stripe.
- **`0.1.0.4 (Beta)`:** Added controllable 2D gamepad cursor navigation (`GamepadCursorController`, `GamepadCursorOverlay`) for all non-racing screens (`MAIN_MENU`, `CAREER`, `GARAGE`, `LAN_LOBBY`) and race overlays (`PAUSED`, `FINISHED`). Supports Left Stick / D-pad pointer movement with smooth non-linear acceleration, `A` tap/drag via guarded synthetic `MotionEvent` injection, `B` back navigation, Right Stick smooth scrolling (and 3D Garage rotation), automatic hide on direct touchscreen tap, scoped `graphicsLayer` rendering with zero root recomposition overhead, and JVM unit tests covering cursor gating, velocity clamping, and viewport bounds.
- **`0.1.0.3 (Beta)`:** Eliminated persistent high-speed animation stutter by moving simulation stepping out of the async `delay(8L)` coroutine loop directly into `GlRaceRenderer.onDrawFrame()` via a VSync-locked `advanceFrame()` 120 Hz fixed sub-step accumulator (max 6 substeps, exact remainder `alpha` interpolation). Switched the race chase camera to heading-locked smooth yaw/height/distance framing, wrapped `wheelSpin` modulo `2*PI` with shortest-angle interpolation, and scoped HUD `StateFlow` collection to `RaceScreenOverlay` at ~15 Hz so the Compose root hosting `GLSurfaceView` no longer recomposes during races.
- **`0.1.0.2 (Beta)`:** Fixed countdown and post-finish reversing by hard-locking grid velocity during countdown and clamping post-finish braking strictly at `>= 0`. Fixed frozen bot finish times and 60 Hz millisecond truncation drift by switching race/lap/countdown clocks to `Double` seconds, keeping the race clock running until all active cars finish, and sorting podium standings by ascending `finishTimeMs`. Eliminated high-speed snapping/stuttering with sub-frame GL pose interpolation (`prevPose -> currPose`), `dt`-independent exponential chase camera smoothing, `delay(8L)` simulation pacing, and linear spline elevation interpolation (`groundHeightInterpolated`).
- **`0.1.0.1 (Beta)`:** Fixed adaptive launcher icon rendering across Android launchers by replacing the `<layer-list>` JPEG wrapper with a pre-composed `432x432` PNG foreground (`ic_launcher_fg_art.png`) padded to the safe zone on `#121A1D`, and removed the opaque `<monochrome>` layer that caused blank squares on Android 13+ Themed Icons.
- **`0.1.0.0 (Beta)`:** Initial open-source proof of concept for **TarmacZero** (`sensorLandscape`, custom burning-wheel-on-tarmac adaptive launcher icon). Added procedural OpenGL ES 3.0 renderer (`ShaderProgram`, `ProceduralGeometryFactory`, `GlRaceRenderer`), 2 closed-spline elevation circuits (**Sunline Sweeper** and **Ridge Switchback**), 60 Hz arcade-sim physics with drift slip and boundary collisions, 3 rubber-banding AI rivals, dual Bluetooth gamepad + automatic Compose touch controls, interactive 3D Garage with DataStore persistence and level 1 to 5 upgrades, 2 to 4 player Wi-Fi/hotspot LAN multiplayer (`_racepoc._udp.` NSD + manual IPv4 + 25 Hz binary UDP host-relayed sync), JVM core unit tests (`TarmacZeroCoreTest`), GitHub Actions signed release APK workflow, and repo-root `README.md`.

## Architecture

- **UI:** Jetpack Compose, Material 3, `StateFlow` / `collectAsStateWithLifecycle`, bundled local Google Fonts (`Chakra Petch`, `Inter`, `JetBrains Mono`), custom Canvas track minimap (`MainMenuScreen`, `CareerScreen`, `GarageScreen`, `LanLobbyScreen`, `RaceHudOverlay`, `PauseMenuOverlay`, `PodiumScreenOverlay`)
- **Game Engine & Simulation:** `GameEngine` (VSync-locked `advanceFrame()` with 120 Hz fixed sub-step accumulator and ~15 Hz HUD throttling), `VehiclePhysics`, `CarAiController`, `TrackGenerator`, `TrackModels`, `InputManager`
- **3D Rendering:** OpenGL ES 3.0 (`ShaderProgram`, `GlMesh`, `MeshBuilder`, `ProceduralGeometryFactory`, `GlRaceRenderer`)
- **LAN Networking:** `PacketCodec`, `NsdDiscoveryManager`, `LanSessionManager` (host-relayed star UDP on `Dispatchers.IO`)
- **Persistence:** Jetpack Preferences DataStore (`PlayerProgressRepository`)

## Build & Test

Run local unit tests:

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.TarmacZeroCoreTest"
```

Build debug APK:

```bash
./gradlew :app:assembleDebug
```
