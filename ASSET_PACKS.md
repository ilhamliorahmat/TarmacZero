# Modular Asset Packs Guide

TarmacZero runs completely offline using built-in procedural 3D meshes and silent audio fallback. External CC0 packs are optional visual and audio upgrades stored inside app storage (`filesDir/asset_packs/<packId>/`). All car skins and props are purely cosmetic and never affect vehicle physics.

## 1. Where to Upload Your CC0 Files

Create subfolders under `asset_packs_src/` at the root of this repository. Each immediate subfolder becomes one downloadable pack (`packId` must use lowercase letters, numbers, `-`, or `_`).

```text
asset_packs_src/
  cars/
    pack.json               (optional metadata)
    car_skin.glb            (or car_skin.obj + optional .mtl + textures)
    wheel.glb               (or wheel.obj, optional)
  props/
    pack.json
    tree.glb                (or tree.obj)
    rock.glb                (or rock.obj)
    pylon.glb               (or pylon.obj)
    grandstand.glb          (or grandstand.obj)
  textures/
    pack.json
    asphalt_tex.png         (or .jpg / .webp, seamless tiling recommended)
    ground_tex.png          (or .jpg / .webp, seamless tiling recommended)
  audio/
    pack.json
    engine_loop.ogg         (or .wav / .mp3)
    tire_screech.ogg
    countdown_beep.ogg
    countdown_go.ogg
    collision.ogg
    lap_complete.ogg
    ui_click.ogg
```

You can also place multiple slots inside a single pack folder if preferred, or split them across several pack folders (for example `cars/`, `props/`, `textures/`, `audio/`).

## 2. Supported Formats and Slot Alignment

- **3D models**: Static `.glb` (glTF 2.0, uncompressed) or `.obj` (with basic `.mtl` diffuse color `Kd` and `map_Kd` texture). Draco/KTX2 compressed GLBs are rejected safely.
- **Mesh limits**: Up to 20,000 triangles per mesh.
- **Auto-normalization**:
  - `car_skin`: scaled to `4.20 m` horizontal length, base aligned at `Y = 0`, facing `+Z`.
  - `wheel`: scaled to `0.76 m` diameter, centered on `(0, 0, 0)`.
  - `tree`: scaled to `5.6 m` height, base aligned at `Y = 0`.
  - `rock`: scaled to `3.2 m` horizontal width, base aligned at `Y = 0`.
  - `pylon`: scaled to `6.5 m` height, base aligned at `Y = 0`.
  - `grandstand`: scaled to `24.0 m` horizontal length, base aligned at `Y = 0`.
- **Textures**: `asphalt_tex` and `ground_tex` tile smoothly using `GL_REPEAT`. Images larger than 1024 px are downsampled safely on upload.
- **Audio**: `.ogg`, `.wav`, or `.mp3`. `engine_loop` plays as a looping track modulated by speed and throttle; all other cues play via `SoundPool`. When no audio pack is installed, the game stays silent.

## 3. Optional `pack.json` Metadata

Put an optional `pack.json` inside each pack folder:

```json
{
  "name": "CC0 Track Props",
  "version": "1.0.0",
  "description": "Low-poly trees, rocks, pylons, and grandstands."
}
```

## 4. `manifest.json` Schema

The build script (`scripts/build_asset_pack.py`) automatically zips each pack, splits any pack larger than `9.0 MB` into `<packId>-part1.zip`, `<packId>-part2.zip`, computes SHA-256 hashes, and writes `manifest.json`:

```json
{
  "schemaVersion": 1,
  "updatedAt": "2026-01-01T00:00:00Z",
  "packs": [
    {
      "packId": "cars",
      "name": "Cars",
      "version": "1.0.0",
      "description": "",
      "parts": [
        {
          "filename": "cars.zip",
          "url": "https://example.com/game/assets/cars.zip",
          "sha256": "<64-char lowercase hex>",
          "sizeBytes": 123456
        }
      ]
    }
  ]
}
```

## 5. Dual-Host CI/CD (`publish-assets.yml` and `deploy-pages.yml`)

When you push files into `asset_packs_src/**`, `.github/workflows/publish-assets.yml`:

1. Packages each folder into zip parts `<= 9.0 MB`.
2. Publishes all `.zip` parts and `manifest.json` to GitHub Release tag `assets-latest`.
3. If the repository secret `FTPS_SECRET` is configured, mirrors the `.zip` parts first and `manifest.json` last to `<remote_dir>/game/assets`.

When you push promotional website changes into `docs/**`, `.github/workflows/deploy-pages.yml` deploys to GitHub Pages and, if `FTPS_SECRET` is set, uploads the staged site to `<remote_dir>` without touching `game/assets/`.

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

## 6. Using Packs In-Game

Open **Settings -> Assets**:

- **Remote download**: Paste your GitHub Release `manifest.json` HTTPS URL as Primary, and optionally your mirror `manifest.json` HTTPS URL as Mirror. Tap **Download**.
  - Only `https://` URLs and HTTPS redirects are accepted.
  - Anti-bot HTML challenge pages are detected cleanly and trigger mirror failover.
  - Every zip part is verified against SHA-256 and checked against zip-slip paths before atomic install.
- **Local import**: Tap **Import Local .zip Pack** to select any `.zip` file via Android's document picker (no storage permissions required).
- Toggle individual packs on or off, or remove them at any time.
