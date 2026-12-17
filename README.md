# MotoNav

Open source, offline-first navigation for adventure motorcycle riders in Australia. Topo maps, GPX tracks, track recording, place search and offline motorcycle turn-by-turn, and the partner app to **[MotoDash](https://github.com/DeepFocusAU/MotoDash)**, the open-source bike dash. Together they turn one Android phone into the bike's map and its dash; each also works on its own.

Status: **in daily testing** (0.14.x) on a Samsung Galaxy Note 10 (320 x 676 dp at large display zoom) and a Galaxy S23 FE. Plan: [docs/PLAN.md](docs/PLAN.md).

## Features

**Map**
- Base layers: MotoNav Topo (own vector style with hillshade and contours), OSM Topo (OpenTopoMap, the default), Geoscience Australia topo, NSW, QLD and Tasmanian topo, and OpenStreetMap.
- Offline: every tile you view is kept, topo layers that allow it download around you and along your route or followed track (5 km either side), and you can download an area. Works with no signal.
- Clean main screen with flat round buttons (62 dp): compass with heading readout and settings at top right; zoom, Map/Nav and my-location stacked bottom right; My tracks, search and measure bottom left. Map credits sit in one small line at the bottom.
- Following you, your position sits centred and 20% up from the bottom of the map, so you see more road ahead. North-up or heading-up.
- Dark map and 15 fps cap in low-power mode.

**Tracks and routes**
- Import GPX from Files, Gmail, Drive or a browser (duplicates are detected); show or hide, rename, delete and follow tracks; record your own.
- Place search (Photon, Australia; only the search text is sent), a place card with Go, route options and stops.
- Offline routing with Valhalla (motorcycle costing) and turn-by-turn in Nav mode, with optional voice prompts and off-route distance.
- Waypoints and a measure tool.
- Simulator: SIM/LIVE toggle rides a GPX track at speed, with ride and map download progress.

**With MotoDash (partner app)**
- MotoNav runs full screen above the dash's tacho strip and keeps its buttons clear of it. It also works fully on its own.
- Swipe down on the strip to hide it; the round **DASH** button (speedometer, left of my-location) brings it back.
- Sends the next turn to the dash's Main page, and follows the dash's low-power mode.
- Keeps the dash's screen brightness (night dimming included) when the strip is hidden, so the full-screen map doesn't jump brighter.

## Screenshots

| Map | Turn-by-turn | Map layers |
|---|---|---|
| ![Map](docs/screenshots/map.png) | ![Turn-by-turn navigation](docs/screenshots/nav.png) | ![Map layers in Settings](docs/screenshots/settings.png) |

**With [MotoDash](https://github.com/DeepFocusAU/MotoDash):** the full dash on the left, and MotoNav running full-screen above MotoDash's tacho strip on the right.

![MotoDash and MotoNav side by side (simulated)](docs/screenshots/motodash-and-motonav.png)

*On a Samsung Galaxy Note 10 (320 x 676 dp). Dash figures are from the simulator.*

## Install on your phone

Download the latest signed APK from the [Releases page](https://github.com/DeepFocusAU/motonav/releases), copy it to your Android phone, and open it to install (you'll need to allow "install unknown apps" for your browser or file manager). Phones only, 64-bit ARM, Android 8+.

Offline routing needs the Valhalla `tiles.tar` for Australia on the phone; map tiles download as you view them or over an area you pick in the app.

Prefer to build it yourself? See [Build locally](#build-locally).

## Build locally

Android Studio (Ladybug or newer) or `./gradlew assembleDebug` with JDK 17 and the Android SDK (API 35). minSdk 26.

## Data attribution

- © Commonwealth of Australia (Geoscience Australia), CC BY 4.0
- © State of New South Wales (Spatial Services), CC BY 4.0
- © State of Queensland, CC BY 4.0
- © State of Tasmania (theLIST)
- © OpenStreetMap contributors (ODbL)
- © OpenTopoMap (CC-BY-SA)
- Place search: [Photon](https://photon.komoot.io) by komoot; routing: [Valhalla](https://github.com/valhalla/valhalla)

### MotoNav Topo (vector map)

- Map data © OpenStreetMap contributors (ODbL), OpenMapTiles schema, tiles from [OpenFreeMap](https://openfreemap.org)
- Hillshade and contours from [Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) on AWS Open Data (Mapzen; SRTM, Geoscience Australia and others)
- Fonts: Noto Sans (SIL Open Font License), glyphs from protomaps/basemaps-assets
- Style and icons: this repo (`tools/vector-topo/`)

## Licence

MotoNav is free software under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).
You may use, study, share and modify it; if you distribute a modified version, it must also be
open source under the GPLv3.

Map data and tiles are © their respective providers under their own terms (see Data attribution).
