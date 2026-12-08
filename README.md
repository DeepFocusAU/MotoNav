# MotoNav

Open source, offline-first navigation for adventure motorcycle riders in New South Wales and Victoria, Australia. Topo maps, track recording, GPX, and offline turn-by-turn on tar, gravel and trail routing profiles.

Status: **week 1 spike**. Primary target is a Samsung Galaxy Note 10 in portrait; the layout adapts to other phones.

Plan: see [docs/PLAN.md](docs/PLAN.md).

## What the spike does now

- Full-screen MapLibre map, portrait, screen kept on.
- Layer switcher: NSW topo (NSW Spatial Services), OpenTopoMap (covers Vic for now), OSM.
- Shows your GPS position with a large "centre on me" button.

These layers are online tile services for testing only. Offline map packs come next.

## Install on your phone

1. Open the latest run under **Actions → Android build** in this repo.
2. Download the `motonav-debug-apk` artifact and unzip it.
3. Copy the `.apk` to the phone and open it (allow "Install unknown apps" for your file manager).

## Build locally

Android Studio (Ladybug or newer) or `./gradlew assembleDebug` with JDK 17 and the Android SDK (API 35).

## Data attribution

- © State of New South Wales (Spatial Services)
- © OpenStreetMap contributors
- © OpenTopoMap (CC-BY-SA)

### MotoNav Topo (vector map)

- Map data © OpenStreetMap contributors (ODbL), OpenMapTiles schema, tiles from [OpenFreeMap](https://openfreemap.org)
- Hillshade and contours from [Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) on AWS Open Data (Mapzen; SRTM, Geoscience Australia and others)
- Fonts: Noto Sans (SIL Open Font License), glyphs from protomaps/basemaps-assets
- Style and icons: this repo (`tools/vector-topo/`)

## Licence

To be decided (GPLv3 or Apache 2.0).
