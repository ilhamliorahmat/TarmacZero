# Modular Data Packs Guide

TarmacZero ships as a lean base APK containing **Highland** (`12 km`, rain, tarmacadam and gravel, 3 shortcuts) and the starter vehicle **Tarmac Wheelers**. All additional circuits and vehicles are modular, independently downloadable DLC packs (`schemaVersion: 2`, `minAppVersion: "0.2.3.0"`) stored inside app storage (`filesDir/asset_packs/<packId>/`). Every blueprint, map recipe, texture, and audio cue is strictly validated before installation and never alters core physics fairness.

## 1. Repository Layout (`asset_packs_src/`)

Each immediate subfolder under `asset_packs_src/` becomes one independent downloadable pack (`packId` uses lowercase letters, numbers, `-`, or `_`):

```text
asset_packs_src/
  map_mesa/                 (category: "maps", maps.json + pack.json)
  map_harbor/               (category: "maps", maps.json + pack.json)
  map_jungle/               (category: "maps", maps.json + pack.json)
  map_beach/                (category: "maps", maps.json + pack.json)
  map_desert/               (category: "maps", maps.json + pack.json)
  map_tundra/               (category: "maps", maps.json + pack.json)
  map_surabaya/             (category: "maps", maps.json + pack.json)
  map_jakarta/              (category: "maps", maps.json + pack.json)
  car_monda_city/           (category: "cars", cars.json + pack.json)
  car_folkscart_van/        (category: "cars", cars.json + pack.json)
  car_sheep_trail/          (category: "cars", cars.json + pack.json)
  car_baguette_street/      (category: "cars", cars.json + pack.json)
  car_maung_tactical/       (category: "cars", cars.json + pack.json)
  car_murrika_marro/        (category: "cars", cars.json + pack.json)
  car_rally/                (reserved future car blueprint pack)
  car_lamb/                 (reserved future car blueprint pack)
  car_italia/               (reserved future car blueprint pack)
  car_ghini/                (reserved future car blueprint pack)
  car_fenyr/                (reserved future car blueprint pack)
  textures/                 (optional, asphalt_tex.png, ground_tex.png)
  audio/                    (optional, .ogg / .wav / .mp3 cues)
```

Multi-pack merging automatically combines `maps.json` and `cars.json` across every enabled installed pack so players can install only the maps or cars they want.

## 2. Supported Formats and Validation

- **Map recipes (`maps.json`)**: Pure JSON (`"maps": [...]`) defining closed Catmull-Rom control points (`rawPts`), `targetLengthM` (`12000`), `roadHalfWidth` (`6.0`), `biome`, `weather`, `elevation` profile, `surfaceZones`, driveable chord `shortcuts`, parabolic airborne `jumps` (gap omission, ramp piers, landing catch, badge text), and low-poly landmark/flora `props`. All coordinates, dimensions, hex colors, and enum names are strictly validated and clamped on load.
- **Vehicle blueprints (`cars.json`)**: Pure JSON (`"cars": [...]`) defining parametric dimensions (`style`, `lengthM`, `widthM`, `chassisHeightM`, `groundClearanceM`, `cabinHeightM`, `cabinLengthRatio`, `cabinOffsetZRatio`, `hoodLengthRatio`, `wheelRadiusM`, `wheelWidthM`, `wheelbaseRatio`, `hasRearWing`, `hasRoofRack`, `hasBullBar`, `hasLightBar`). Every numeric value is checked for finiteness and safely clamped via `sanitized()` before geometry generation.
- **Textures**: `asphalt_tex` and `ground_tex` (`.png`, `.jpg`, `.jpeg`, `.webp`) tile smoothly using `GL_REPEAT`. Images larger than 1024 px are downsampled safely on upload.
- **Audio**: `.ogg`, `.wav`, or `.mp3`. `engine_loop` plays as a looping track modulated by speed and throttle; all other cues play via `SoundPool`. When no audio pack is installed, the game stays silent.
- **No external 3D mesh binaries**: All 3D geometry is generated procedurally on device.

## 3. `pack.json` Metadata

Each pack folder includes `pack.json`:

```json
{
  "packId": "map_harbor",
  "name": "Harbor Circuit",
  "version": "1.0.0",
  "category": "maps",
  "minAppVersion": "0.2.3.0",
  "description": "12 km flat container port loop with split-quay Sea Jump and harbor mist."
}
```

Supported `category` values: `maps`, `cars`, `textures`, `audio`, and `data`.

## 4. `manifest.json` Schema (v2)

The build script (`scripts/build_asset_pack.py`) zips each pack folder, splits any pack larger than `9.0 MB` into `<packId>-part1.zip`, `<packId>-part2.zip`, computes SHA-256 hashes, propagates `category` and `minAppVersion`, and writes `manifest.json`:

```json
{
  "schemaVersion": 2,
  "updatedAt": "2026-01-01T00:00:00Z",
  "packs": [
    {
      "packId": "map_harbor",
      "name": "Harbor Circuit",
      "version": "1.0.0",
      "category": "maps",
      "minAppVersion": "0.2.3.0",
      "description": "12 km flat container port loop with split-quay Sea Jump and harbor mist.",
      "parts": [
        {
          "filename": "map_harbor.zip",
          "url": "https://example.com/game/assets/map_harbor.zip",
          "sha256": "<64-char lowercase hex>",
          "sizeBytes": 2048
        }
      ]
    }
  ]
}
```

## 5. Dual-Host CI/CD (`publish-assets.yml` and `deploy-pages.yml`)

When files are pushed into `asset_packs_src/**`, `.github/workflows/publish-assets.yml`:

1. Packages each folder into zip parts `<= 9.0 MB`.
2. Publishes all `.zip` parts and `manifest.json` to GitHub Release tag `assets-latest`.
3. If the repository secret `FTPS_SECRET` is configured, mirrors the `.zip` parts first and `manifest.json` last to `<remote_dir>/game/assets`.

When promotional website changes are pushed into `docs/**`, `.github/workflows/deploy-pages.yml` deploys to GitHub Pages and, if `FTPS_SECRET` is set, uploads the staged site to `<remote_dir>` without touching `game/assets/`.

### `FTPS_SECRET` JSON Format (GitHub Actions Secret Only)

Store credentials only in **GitHub Repository Settings -> Secrets and variables -> Actions -> `FTPS_SECRET`**. Never commit credentials into the repository or APK.

```json
{
  "host": "<your-ftp-host>",
  "port": 21,
  "user": "<your-ftp-user>",
  "password": "<your-ftp-password>",
  "remote_dir": "/<your-domain>/htdocs",
  "public_base_url": "https://<your-domain>/game/assets",
  "use_tls": true
}
```

## 6. Using Data Packs In-Game

Open **Settings -> Assets**:

- **Category Filters & Batch Install**: Filter catalog and installed packs by **All**, **Maps**, **Cars**, **Textures**, or **Audio**. When viewing a category with pending compatible updates, tap **Install All** to download them in one batch.
- **Direct Deep Links**: Career, Free Play, Garage, and LAN Lobby display **Download DLC** links on uninstalled maps and cars that open Settings -> Assets pre-filtered to **Maps** or **Cars**.
- **Catalog check**: A quiet non-blocking check runs on startup when a catalog URL is configured, showing a subtle update dot on the `Settings` button and `Assets` tab when newer compatible packs are available. Tap **Check Updates** to refresh manually.
- **Per-part failover & cancellation**: Downloads stream with byte-level progress and a **Cancel** control. If a part fails on its primary URL (network error, non-200 status, HTML challenge page, or hash mismatch), the downloader automatically retries alternate HTTPS origin base URLs derived from your mirror and built-in fallback manifest URLs.
- **Security guarantees**:
  - Only `https://` URLs and HTTPS redirects are accepted.
  - Anti-bot HTML challenge pages are detected cleanly and trigger failover.
  - Every zip part is verified against SHA-256 and checked against zip-slip paths before atomic swap installation.
- **Advanced Sources (collapsed by default)**: Expand to override Primary or Mirror `manifest.json` HTTPS URLs if you host your own catalog.
- **Local import**: Tap **Import Local .zip Pack** to select any `.zip` file via Android's document picker (no storage permissions required).
