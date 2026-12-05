# MotoNav plan

The v1 plan (Gaia feature mapping, stack, data licensing, roadmap) lives here:
https://claude.ai/artifact/Uo8CwtbZBs2rKoJFYLpNKH

## Summary

- Kotlin + Jetpack Compose, MapLibre Native Android.
- Offline map packs as PMTiles: NSW topo raster (from NSW Spatial Services sheets), Vic topo built from Vicmap open vector data (CC BY 4.0), OSM base (ODbL).
- Offline routing: Valhalla (motorcycle costing) via valhalla-mobile, turn-by-turn UI via Ferrostar. BRouter as fallback.
- Profiles: Tar, Gravel, Adventure. Follow-a-GPX-track mode in the MVP.

## Week 1 to 2 spikes

1. Topo map on the phone (this commit, online tiles).
2. Offline Valhalla motorcycle route on the phone (NSW routing tiles built in CI).
3. NSW topo as an offline PMTiles pack; measure size.
