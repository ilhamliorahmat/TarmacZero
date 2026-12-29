# TarmacZero

3D procedural low-poly arcade racing game built with Kotlin, Jetpack Compose, Material 3, and OpenGL ES 3.0. Zero external 3D asset files.

**Current Version:** `0.2.4.0 (Beta)`

## Features

- **Lean Base APK + Modular DLC Packs:** Ships **Highland** (`12 km`, rain, tarmacadam and gravel, 3 shortcuts) and the starter car **Tarmac Wheelers** completely offline inside the APK. Eight additional 12 km biome circuits (**Mesa**, **Harbor**, **Beach**, **Jungle**, **Desert**, **Tundra**, **Surabaya**, **Jakarta**) and additional vehicles download independently via **Settings -> Assets** with category filters (`All`, `Maps`, `Cars`, `Textures`, `Audio`), batch **Install All**, and multi-pack merging.
- **Procedural OpenGL ES 3.0 Renderer:** Custom single-context `GLSurfaceView` hosted inside Compose `AndroidView`, switching cleanly between Menu Orbit, Garage Turntable, and Race Chase modes. Chunked, distance-culled geometry generates distinct per-car silhouettes, 17 surface styles, carved water/chasm/oasis channels, driveable chord shortcuts, airborne jump ramps and piers, biome landmarks (including **Monas**, **Bundaran HI**, **Tugu Pahlawan**, and **Sura & Baya**), flora, streetlights, and 10 weather modes (`Clear`, `Light Rain`, `Monsoon`, `Night Rain`, `Snowfall`, `Dust Wind`, `Sandstorm`, `Mist`, `Sea Spray`, `Harbor Haze`).
- **120 Hz Arcade-Sim Vehicle Physics & AI Rivals:** Fixed-timestep simulation featuring torque-curved acceleration, speed-sensitive steering, momentum-preserving drift slides with counter-steer stability, visual body pitch/roll, slope alignment, parabolic airborne jump arcs with landing catch and HUD jump badges, shortcut entry/exit routing with omitted curbs at mouths, 2D outer-skin convex hull guardrail/car collisions, wrong-way detection, and 3 waypoint-following AI rivals restricted to installed vehicle packs.
- **Dual Input Controls (Bluetooth Gamepad + Touch + Sensor):** Supports Android `KeyEvent` and `MotionEvent` (`SOURCE_JOYSTICK` / `SOURCE_GAMEPAD`), split/legacy landscape touch controls, and optional gyroscope steering. When a gamepad is active on menus or pause/podium overlays, displays a controllable 2D virtual cursor that automatically hides on direct screen touch.
- **Interactive 3D Garage & Local Persistence:** Persists driver tag, credits, unlocked circuits, best lap times, best finishes, car body/accent colors, tints, and upgrades locally via Jetpack DataStore (`Preferences DataStore`). Features a drag-to-rotate live 3D car preview, **Tune Points (`TP`)** class tiers, and **Download DLC** links for uninstalled car packs.
- **Downloadable Data Pack Catalog:** Modular `schemaVersion: 2` packs (`maps`, `cars`, `textures`, `audio`, `data`) managed in **Settings -> Assets** with version checks (`minAppVersion`), Available vs Installed views, per-part multi-origin HTTPS failover, byte-level progress bars, cancellation, SHA-256 verification, zip-slip protection, collapsed Advanced Sources custom URLs, subtle update dots, and SAF local `.zip` import.
- **Compact Landscape HUD & Podium Results:** Displays position, lap counter, live lap timer, best lap, speedometer with curved arc RPM tachometer, active surface label, drift, shortcut, airborne jump badge, wrong-way indicator, live Canvas track minimap, pause overlay, and podium standings.

## How Physics, Tracks & LAN Work

TarmacZero runs a decoupled simulation, rendering, and networking pipeline built around immutable snapshots:

- **Data-Driven Catmull-Rom Spline Tracks:** `TrackGenerator` builds uniform arc-length resampled closed circuits (`12,000 m`, `roadHalfWidth = 6.0 m`) from `TrackRecipe` definitions (built-in **Highland** or validated DLC `maps.json` packs). Elevation formulas, jump ramps/gaps, chord shortcuts, and landmarks share the same spline coordinate space for rendering, physics projection, AI lookahead, and minimaps.
- **Upgrade-Driven Physics Math (`VehicleTuning`):**
  - **Engine (L1 to L5):** Scales top forward speed (`45.0 m/s` up to `60.2 m/s`, roughly `162` to `217 km/h`).
  - **Tires (L1 to L5):** Increases lateral grip (`8.4` up to `13.0`) and steering authority (`2.45` to `3.01 rad/s`).
  - **Turbo (L1 to L5):** Boosts acceleration curve (`22.0` up to `33.2 m/s^2`).
  - **Brakes (L1 to L5):** Strengthens braking deceleration (`34.0` up to `52.0 m/s^2`).
- **Host-Relayed Star UDP Protocol (`PacketCodec` & `LanSessionManager`):**
  - All socket I/O runs off the main and GL threads on `Dispatchers.IO` (`DatagramSocket`, default UDP port `47777`, `SO_REUSEADDR`).
  - Compact big-endian `ByteBuffer` packets carry a `TZ01` magic header, protocol version `1`, and type byte (`JOIN`, `JOIN_ACK`, `LOBBY_STATE`, `START`, `STATE`, `LEAVE`).
  - Incoming datagrams reject invalid magic/version, truncated payloads, non-finite floats (`isFinite()`), out-of-range coordinates/speeds, and stale packets via wraparound-safe `sequenceNum` checks.
  - Clients transmit local `STATE` packets at ~25 Hz (`40 ms`) to the host; the host relays all active peer and host-AI states to every connected client.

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

- **`0.2.4.0 (Beta)`:** Unified terrain, conformal roads, shortcuts, props, vehicle physics, and chase camera onto a single sculpted `WorldSurface` heightfield. Reworked all 9 circuit outlines into distinct sweeping silhouettes with tangent-matched cubic Bezier shortcuts, added 4-wheel tire contact grounding with soft conformed oval contact shadows, enforced unified O(1) road and shortcut prop clearance on every career track, fixed off-shortcut trapping beyond 12 m and below-terrain camera voids, and eliminated overlapping/wrapping HUD status pills.
- **`0.2.3.2 (Beta)`:** Replaced flat ground quads with seamless chunked 3D heightfield terrain covering every biome's elevation with road/shortcut seating, raised hills ~1.55x steeper, grounded roadside props/trees/boulders with buried bases and building skirts, bounded the Beach ocean strictly east of the shoreline, sharpened Harbor ground contrast, replaced boxy mist quads with soft wind-streaked alpha-faded ribbons, added a subtle corner-only camera-lens weather overlay leaving the central 60% clear, and removed overlapping off-track HUD text.
- **`0.2.3.1 (Beta)`:** Brightened global lighting and Jakarta night visuals with dynamic streetlight pools, headlight beam, emissive lamps/windows, procedural road/ground/facade textures, multi-part trees and skyscrapers, denser biome scenery belts, removed guardrails with distance-based off-track speed penalty (`2%` per meter, capped at `60%`), smoothed shortcut elevation with a `5%` speed penalty, and shuffled strict same-class AI car matching.
- **`0.2.3.0 (Beta)`:** Replaced legacy circuits with a full data-driven 9-biome `12 km` circuit architecture (`Highland` built-in with starter car **Tarmac Wheelers**; 8 biome map packs and additional vehicles distributed as independent modular DLC packs under `asset_packs_src/`). Added 17 road surfaces, 10 weather modes, driveable chord shortcuts with omitted mouth curbs, parabolic airborne jump arcs with ramp piers and HUD jump badges, parameterized city/coastal/desert/jungle/tundra landmarks, multi-pack merging, category filter pills, and batch **Install All** support in **Settings -> Assets**.
- **`0.2.2.0 (Beta)`:** Moved to 100% procedural 3D geometry by removing all `.glb`/`.obj` model files and loaders in favor of parametric low-poly vehicle blueprints (`ProceduralCarBlueprint`, `ProceduralCarBuilder`). Upgraded the in-app downloader to `schemaVersion: 2` data packs with Available vs Installed catalog browsing, per-part multi-origin HTTPS failover, byte-level progress bars, cancellation, collapsed Advanced Sources, and subtle update indicator dots.
- **`0.2.1.0 (Beta)`:** Introduced mixed-surface endurance loops, chunked distance-culled OpenGL ES 3.0 rendering with camera-anchored ground and horizon rings, lightweight weather particle effects, a dedicated **Free Play** screen, and momentum-preserving drift handling.
- **`0.2.0.1 (Beta)`:** Switched promo-site APK downloads to same-origin `./tarmaczero.apk` with GitHub Releases fallback, added pre-packed CI-injected GitHub Releases fallback (`assets-latest/manifest.json`), and upgraded guardrail and car-to-car collision to 2D outer-skin convex hulls.
- **`0.2.0.0 (Beta)`:** Added the **Garage Dealership & Modification** update featuring **Tune Points (`TP`)**, class-matched AI rivals, original brand emblems, per-car level `0` to `5` performance upgrades with `25%` refund downgrade confirmations, and Visual color tinting.
- **`0.1.1.0 (Beta)`:** Complete **Sunlit Apex Telemetry** UI revamp across all screens and overlays with chamfered/slanted motorsport primitives, broadcast timing tower, curved 18-segment arc RPM tachometer, and Career elevation sparklines.
- **`0.1.0.4 (Beta)`:** Added controllable 2D gamepad cursor navigation for all non-racing screens and pause/podium overlays.
- **`0.1.0.3 (Beta)`:** Moved simulation stepping directly into `GlRaceRenderer.onDrawFrame()` via a VSync-locked `advanceFrame()` 120 Hz fixed sub-step accumulator.
- **`0.1.0.2 (Beta)`:** Fixed countdown and post-finish reversing, upgraded race clocks to `Double` seconds, and added sub-frame GL pose interpolation.
- **`0.1.0.1 (Beta)`:** Fixed adaptive launcher icon rendering across Android launchers.
- **`0.1.0.0 (Beta)`:** Initial open-source proof of concept for **TarmacZero** (`sensorLandscape`, procedural OpenGL ES 3.0 renderer, LAN multiplayer, DataStore persistence, and CI release workflow).

## Architecture

- **UI:** Jetpack Compose, Material 3, `StateFlow` / `collectAsStateWithLifecycle`, bundled local Google Fonts (`Chakra Petch`, `Inter`, `JetBrains Mono`), custom Canvas track minimap (`MainMenuScreen`, `CareerScreen`, `FreePlayScreen`, `GarageScreen`, `LanLobbyScreen`, `RaceHudOverlay`, `PauseMenuOverlay`, `PodiumScreenOverlay`)
- **Game Engine & Simulation:** `GameEngine` (VSync-locked `advanceFrame()` with 120 Hz fixed sub-step accumulator and ~15 Hz HUD throttling), `VehiclePhysics`, `CarAiController`, `TrackGenerator`, `TrackModels`, `TrackRecipe`, `InputManager`
- **3D Rendering:** OpenGL ES 3.0 (`ShaderProgram`, `GlMesh`, `MeshBuilder`, `ProceduralGeometryFactory`, `WorldLandmarkBuilder`, `WeatherEffectRenderer`, `GlRaceRenderer`)
- **Modular DLC:** `AssetPackManager`, `AssetSecurity`, `AssetModels` (multi-pack merging, strict `maps.json` & `cars.json` parsing/clamping)
- **LAN Networking:** `PacketCodec`, `NsdDiscoveryManager`, `LanSessionManager` (host-relayed star UDP on `Dispatchers.IO`)
- **Persistence:** Jetpack Preferences DataStore (`PlayerProgressRepository`)

## Matrix Raceforge Studio & Proprietary Format

This repository uses a multi-module Android architecture:

- **`:engine-core`**: Shared pure-Kotlin core implementing the proprietary **`.mrf`** (single asset) and **`.mrf.pak`** (multi-asset archive) binary codecs, CRC32 and SHA-256 verification, deterministic CPU-only third-party 3D importers (`.glb`, `.gltf`, `.obj`/`.mtl`, `.stl`), mesh analyzer/validator, vertex-cluster LOD builder, watertight world sculptor, and recipe converter.
- **`:builder` (Matrix Raceforge)**: Standalone companion Android studio app using the same dark charcoal and flame orange theme for building watertight 3D worlds, grounded vehicle rigs, props, CPU-synthesized/imported textures, scanning third-party 3D assets on CPU, and exporting validated `.mrf` and `.mrf.pak` packages.
- **`:app` (TarmacZero)**: Main racing game runtime consuming `.mrf` and `.mrf.pak` assets natively through `:engine-core`.

## Build & Test

Run core and game unit tests:

```bash
./gradlew :engine-core:testDebugUnitTest :app:testDebugUnitTest --tests "com.example.TarmacZeroCoreTest" --tests "com.example.EngineModeGateTest"
```

Build debug APKs:

```bash
./gradlew :app:assembleDebug :builder:assembleDebug
```

