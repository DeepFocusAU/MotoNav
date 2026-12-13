"""Builds app/src/main/assets/styles/vector-topo.json, MotoNav's vector topo style.

Run: python3 tools/vector-topo/build_style.py

Data: OpenMapTiles schema vector tiles (OpenFreeMap online, or a local PMTiles pack),
Terrarium elevation tiles for hillshade, and contour tiles the app builds on the phone
from the same elevation tiles. The app swaps in the real source URLs at run time
(see VectorTopo.kt): the placeholders below are only names.

Look: light, clean and modern (Gaia-like), tuned for adventure riding:
unsealed roads and 4WD tracks stand out in brown, fuel shows from far out,
track and fire trail names show early, national parks are tinted.
"""
import json
import os

FONT = ["Noto Sans Regular"]
FONT_B = ["Noto Sans Bold"]
FONT_I = ["Noto Sans Italic"]

C = {
    "land": "#f5f3ec",
    "wood": "#d5e8c4",
    "scrub": "#e3edd2",
    "grass": "#e9f0da",
    "wetland": "#dcebe3",
    "sand": "#f1e9cf",
    "rock": "#e6e2da",
    "ice": "#f4f8fb",
    "park_fill": "#7fb069",
    "park_line": "#4f8a3c",
    "urban": "#ebe7e0",
    "water": "#9ccbef",
    "water_line": "#6aaee0",
    "water_text": "#3a78b0",
    "contour": "#a87b52",
    "contour_text": "#8a5f38",
    "motorway": "#f2a256",
    "motorway_case": "#c07a34",
    "primary": "#f9cc6b",
    "primary_case": "#c79a3c",
    "secondary": "#fde8a0",
    "secondary_case": "#c9b06e",
    "minor": "#ffffff",
    "minor_case": "#a9a397",
    "unsealed": "#c98a4b",
    "unsealed_case": "#8a5a2b",
    "track": "#8b5a2b",
    "path": "#9a7a5c",
    "rail": "#8f8f8f",
    "boundary": "#9a6fb0",
    "text": "#2e2b27",
    "text_soft": "#5a554d",
    "halo": "#ffffff",
    "building": "#dfd9cf",
    "fuel": "#e0661b",
}


def interp(*stops, base=1.4):
    """Zoom ramp: interp(z0, v0, z1, v1, ...)."""
    return ["interpolate", ["exponential", base], ["zoom"], *stops]


def cls(*names):
    return ["match", ["get", "class"], list(names), True, False]


SEALED = ["!=", ["get", "surface"], "unpaved"]
UNSEALED = ["==", ["get", "surface"], "unpaved"]
NOT_TUNNEL = ["!=", ["get", "brunnel"], "tunnel"]

layers = []


def add(layer):
    layers.append(layer)


add({"id": "background", "type": "background", "paint": {"background-color": C["land"]}})

# --- Land cover and land use -------------------------------------------------------------
add({
    "id": "landcover-wood", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("wood", "forest"),
    "paint": {"fill-color": C["wood"], "fill-opacity": interp(4, 0.5, 10, 0.9)},
})
add({
    "id": "landcover-scrub", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("grass", "farmland"),
    "paint": {"fill-color": C["grass"], "fill-opacity": 0.7},
})
add({
    "id": "landcover-wetland", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("wetland"),
    "paint": {"fill-color": C["wetland"]},
})
add({
    "id": "landcover-sand", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("sand"),
    "paint": {"fill-color": C["sand"]},
})
add({
    "id": "landcover-rock", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("rock"),
    "paint": {"fill-color": C["rock"]},
})
add({
    "id": "landcover-ice", "type": "fill", "source": "omt", "source-layer": "landcover",
    "filter": cls("ice"),
    "paint": {"fill-color": C["ice"]},
})
add({
    "id": "landuse-urban", "type": "fill", "source": "omt", "source-layer": "landuse",
    "filter": cls("residential", "suburb", "neighbourhood", "commercial", "industrial", "retail"),
    "paint": {"fill-color": C["urban"], "fill-opacity": interp(8, 0.4, 13, 0.8)},
})

# National parks, state forests and reserves: a light green wash with a soft edge.
add({
    "id": "park-fill", "type": "fill", "source": "omt", "source-layer": "park",
    "paint": {"fill-color": C["park_fill"], "fill-opacity": interp(5, 0.10, 12, 0.14)},
})
add({
    "id": "park-line", "type": "line", "source": "omt", "source-layer": "park",
    "minzoom": 8,
    "paint": {
        "line-color": C["park_line"], "line-opacity": 0.55,
        "line-width": interp(8, 0.6, 14, 2.0), "line-dasharray": [3, 1.5],
    },
})

# --- Water -------------------------------------------------------------------------------
add({
    "id": "water", "type": "fill", "source": "omt", "source-layer": "water",
    "paint": {"fill-color": C["water"]},
})
add({
    "id": "waterway-river", "type": "line", "source": "omt", "source-layer": "waterway",
    "filter": cls("river", "canal"),
    "paint": {"line-color": C["water_line"], "line-width": interp(8, 0.8, 14, 2.5)},
})
add({
    "id": "waterway-stream", "type": "line", "source": "omt", "source-layer": "waterway",
    "filter": ["match", ["get", "class"], ["river", "canal"], False, True],
    "minzoom": 11,
    "paint": {"line-color": C["water_line"], "line-width": interp(11, 0.4, 15, 1.4), "line-opacity": 0.8},
})

# --- Terrain -----------------------------------------------------------------------------
add({
    "id": "hillshade", "type": "hillshade", "source": "dem",
    "paint": {
        "hillshade-exaggeration": interp(4, 0.45, 10, 0.35, 15, 0.25, base=1),
        "hillshade-shadow-color": "#4a4236",
        "hillshade-highlight-color": "#ffffff",
        "hillshade-accent-color": "#6b5f4c",
        "hillshade-illumination-direction": 315,
    },
})
add({
    "id": "contour", "type": "line", "source": "contours", "source-layer": "contour",
    "filter": ["==", ["get", "idx"], 0],
    "paint": {
        "line-color": C["contour"],
        "line-width": interp(10, 0.4, 15, 0.8),
        # z12 tiles carry 20 m lines; below zoom 13 only every second one (40 m) shows.
        "line-opacity": ["step", ["zoom"],
                         ["case", ["==", ["get", "lvl"], 1], 0.35, 0], 13, 0.4],
    },
})
add({
    "id": "contour-index", "type": "line", "source": "contours", "source-layer": "contour",
    "filter": ["==", ["get", "idx"], 1],
    "paint": {"line-color": C["contour"], "line-width": interp(10, 0.8, 15, 1.4), "line-opacity": 0.6},
})

# --- Buildings ---------------------------------------------------------------------------
add({
    "id": "building", "type": "fill", "source": "omt", "source-layer": "building", "minzoom": 14,
    "paint": {"fill-color": C["building"], "fill-outline-color": "#cfc7ba"},
})

# --- Boundaries --------------------------------------------------------------------------
add({
    "id": "boundary-state", "type": "line", "source": "omt", "source-layer": "boundary",
    "filter": ["all", ["==", ["get", "admin_level"], 4], ["!=", ["get", "maritime"], 1]],
    "paint": {"line-color": C["boundary"], "line-width": interp(3, 0.8, 12, 2.2),
              "line-dasharray": [4, 2], "line-opacity": 0.7},
})
add({
    "id": "boundary-country", "type": "line", "source": "omt", "source-layer": "boundary",
    "filter": ["all", ["==", ["get", "admin_level"], 2], ["!=", ["get", "maritime"], 1]],
    "paint": {"line-color": C["boundary"], "line-width": interp(3, 1, 12, 3)},
})

# --- Roads -------------------------------------------------------------------------------
# Widths in px at each zoom. Casings first (all classes), then fills, so junctions join cleanly.
W = {
    "motorway": interp(5, 0.8, 10, 2.4, 14, 6, 18, 18),
    "primary": interp(5, 0.6, 10, 2.0, 14, 5, 18, 16),
    "secondary": interp(7, 0.5, 10, 1.4, 14, 4, 18, 14),
    "minor": interp(10, 0.6, 14, 3, 18, 11),
    "service": interp(13, 0.6, 16, 2, 18, 5),
    "track": interp(10, 0.8, 14, 1.8, 18, 4),
    "path": interp(13, 0.6, 16, 1.2, 18, 2),
}


def plus(ramp, extra):
    """Casing width: the fill's ramp with extra px on each stop."""
    out = ramp[:3]
    for i in range(3, len(ramp), 2):
        out += [ramp[i], ramp[i + 1] + extra]
    return out


def road_pair(rid, classes, minzoom, width, fill, case, extra_filter=None, dash=None, case_dash=None):
    f = ["all", cls(*classes), NOT_TUNNEL] + ([extra_filter] if extra_filter else [])
    casing = {
        "id": f"road-{rid}-case", "type": "line", "source": "omt", "source-layer": "transportation",
        "minzoom": minzoom, "filter": f,
        "layout": {"line-cap": "round", "line-join": "round"},
        "paint": {"line-color": case, "line-width": plus(width, 1.6)},
    }
    if case_dash:
        casing["layout"]["line-cap"] = "butt"
        casing["paint"]["line-dasharray"] = case_dash
    line = {
        "id": f"road-{rid}", "type": "line", "source": "omt", "source-layer": "transportation",
        "minzoom": minzoom, "filter": f,
        "layout": {"line-cap": "round", "line-join": "round"},
        "paint": {"line-color": fill, "line-width": width},
    }
    if dash:
        line["layout"]["line-cap"] = "butt"
        line["paint"]["line-dasharray"] = dash
    return casing, line


pairs = [
    road_pair("path", ["path"], 13, W["path"], C["path"], "rgba(255,255,255,0.6)", dash=[2, 1.5]),
    road_pair("service", ["service"], 13, W["service"], C["minor"], C["minor_case"], SEALED),
    road_pair("service-unsealed", ["service"], 13, W["service"], "#f3e3cf", C["unsealed_case"], UNSEALED),
    # 4WD tracks and fire trails: solid brown dashes on a pale halo so they read over hillshade.
    road_pair("track", ["track"], 10, W["track"], C["track"], "rgba(255,255,255,0.75)", dash=[2.2, 1.2]),
    road_pair("minor", ["minor"], 10, W["minor"], C["minor"], C["minor_case"], SEALED),
    # Unsealed roads: a warm tan fill inside a dashed brown edge, the Gaia-style "dirt road" look.
    road_pair("minor-unsealed", ["minor", "tertiary"], 10, W["minor"], "#f3e3cf", C["unsealed_case"], UNSEALED,
              case_dash=[3, 1.5]),
    road_pair("tertiary", ["tertiary"], 9, W["minor"], C["minor"], C["minor_case"], SEALED),
    road_pair("secondary", ["secondary"], 7, W["secondary"], C["secondary"], C["secondary_case"]),
    road_pair("primary", ["primary", "trunk"], 5, W["primary"], C["primary"], C["primary_case"]),
    road_pair("motorway", ["motorway"], 5, W["motorway"], C["motorway"], C["motorway_case"]),
]
for casing, _ in pairs:
    add(casing)
for _, line in pairs:
    add(line)

# Unsealed tertiary and secondary roads keep their colour but get a brown dashed edge on top.
add({
    "id": "road-unsealed-major-edge", "type": "line", "source": "omt", "source-layer": "transportation",
    "minzoom": 9,
    "filter": ["all", cls("secondary", "primary", "trunk"), UNSEALED],
    "paint": {"line-color": C["unsealed_case"], "line-width": 1, "line-dasharray": [3, 2], "line-gap-width": W["secondary"]},
})

add({
    "id": "rail", "type": "line", "source": "omt", "source-layer": "transportation",
    "minzoom": 9, "filter": ["all", cls("rail"), ["!=", ["get", "subclass"], "tram"]],
    "paint": {"line-color": C["rail"], "line-width": interp(9, 0.8, 15, 1.8)},
})
add({
    "id": "rail-ties", "type": "line", "source": "omt", "source-layer": "transportation",
    "minzoom": 13, "filter": cls("rail"),
    "paint": {"line-color": C["rail"], "line-width": interp(13, 3, 16, 6), "line-dasharray": [0.2, 4]},
})
add({
    "id": "ferry", "type": "line", "source": "omt", "source-layer": "transportation",
    "filter": cls("ferry"),
    "paint": {"line-color": "#5c8fc4", "line-width": 1.2, "line-dasharray": [3, 2]},
})

# --- Labels ------------------------------------------------------------------------------
NAME = ["coalesce", ["get", "name:en"], ["get", "name"]]

add({
    "id": "contour-label", "type": "symbol", "source": "contours", "source-layer": "contour",
    "minzoom": 12, "filter": ["==", ["get", "idx"], 1],
    "layout": {
        "symbol-placement": "line", "symbol-spacing": 350,
        "text-field": ["concat", ["to-string", ["get", "ele"]], " m"],
        "text-font": FONT, "text-size": 10, "text-max-angle": 25, "text-padding": 10,
    },
    "paint": {"text-color": C["contour_text"], "text-halo-color": "rgba(255,255,255,0.85)", "text-halo-width": 1.5},
})
add({
    "id": "waterway-label", "type": "symbol", "source": "omt", "source-layer": "waterway",
    "minzoom": 12,
    "layout": {"symbol-placement": "line", "text-field": NAME, "text-font": FONT_I,
               "text-size": 11, "symbol-spacing": 400, "text-max-angle": 30},
    "paint": {"text-color": C["water_text"], "text-halo-color": C["halo"], "text-halo-width": 1.2},
})
add({
    "id": "water-label", "type": "symbol", "source": "omt", "source-layer": "water_name",
    "layout": {"text-field": NAME, "text-font": FONT_I, "text-size": interp(6, 11, 12, 14)},
    "paint": {"text-color": C["water_text"], "text-halo-color": C["halo"], "text-halo-width": 1.2},
})
add({
    "id": "park-label", "type": "symbol", "source": "omt", "source-layer": "park",
    "minzoom": 9, "filter": ["==", ["geometry-type"], "Point"],
    "layout": {"text-field": NAME, "text-font": FONT_I, "text-size": 11, "text-max-width": 8,
               "text-padding": 20},
    "paint": {"text-color": "#3d6e2e", "text-halo-color": C["halo"], "text-halo-width": 1.4},
})
# Track and fire trail names show from zoom 12 so you can match them to signs.
add({
    "id": "road-label-track", "type": "symbol", "source": "omt", "source-layer": "transportation_name",
    "minzoom": 12, "filter": cls("track", "path"),
    "layout": {"symbol-placement": "line", "text-field": NAME, "text-font": FONT_B,
               "text-size": interp(12, 10, 16, 13), "symbol-spacing": 300, "text-max-angle": 30},
    "paint": {"text-color": C["track"], "text-halo-color": C["halo"], "text-halo-width": 1.6},
})
add({
    "id": "road-label", "type": "symbol", "source": "omt", "source-layer": "transportation_name",
    "minzoom": 11, "filter": ["match", ["get", "class"], ["track", "path", "rail", "ferry"], False, True],
    "layout": {"symbol-placement": "line", "text-field": NAME, "text-font": FONT,
               "text-size": interp(11, 10, 16, 13), "symbol-spacing": 350, "text-max-angle": 30},
    "paint": {"text-color": C["text_soft"], "text-halo-color": C["halo"], "text-halo-width": 1.6},
})
add({
    "id": "road-shield", "type": "symbol", "source": "omt", "source-layer": "transportation_name",
    "minzoom": 7, "filter": ["all", ["has", "ref"], cls("motorway", "trunk", "primary", "secondary")],
    "layout": {"symbol-placement": "line", "text-field": ["get", "ref"], "text-font": FONT_B,
               "text-size": 10, "symbol-spacing": 500, "text-rotation-alignment": "viewport",
               "icon-image": "shield", "icon-text-fit": "both", "icon-text-fit-padding": [1, 3, 1, 3],
               "icon-rotation-alignment": "viewport"},
    "paint": {"text-color": "#ffffff"},
})

# Fuel: the one POI that matters from far out on a long ride.
add({
    "id": "poi-fuel", "type": "symbol", "source": "omt", "source-layer": "poi",
    "minzoom": 9, "filter": cls("fuel"),
    "layout": {
        "icon-image": "fuel", "icon-size": interp(9, 0.7, 13, 1.0, base=1), "icon-allow-overlap": True,
        "text-field": ["step", ["zoom"], "", 13, NAME], "text-font": FONT_B, "text-size": 11,
        "text-offset": [0, 1.3], "text-anchor": "top", "text-optional": True, "text-max-width": 8,
    },
    "paint": {"text-color": C["fuel"], "text-halo-color": C["halo"], "text-halo-width": 1.5},
})
add({
    "id": "poi-outdoor", "type": "symbol", "source": "omt", "source-layer": "poi",
    "minzoom": 12,
    "filter": ["any", cls("campsite", "shelter", "drinking_water", "toilets", "picnic_site"),
               ["==", ["get", "subclass"], "viewpoint"], ["==", ["get", "subclass"], "alpine_hut"]],
    "layout": {
        "icon-image": ["match", ["get", "class"],
                       "campsite", "camp", "shelter", "hut", "drinking_water", "water", "toilets", "toilet",
                       "picnic_site", "picnic",
                       ["match", ["get", "subclass"], "viewpoint", "viewpoint", "alpine_hut", "hut", "dot"]],
        "text-field": ["step", ["zoom"], "", 14, NAME], "text-font": FONT, "text-size": 10,
        "text-offset": [0, 1.2], "text-anchor": "top", "text-optional": True, "text-max-width": 8,
    },
    "paint": {"text-color": "#3d6e2e", "text-halo-color": C["halo"], "text-halo-width": 1.4},
})
add({
    "id": "peak", "type": "symbol", "source": "omt", "source-layer": "mountain_peak",
    "minzoom": 10, "filter": ["==", ["get", "class"], "peak"],
    "layout": {
        "icon-image": "peak",
        "text-field": ["step", ["zoom"], ["to-string", ["get", "ele"]], 11,
                       ["concat", ["coalesce", ["get", "name"], ""], "\n", ["to-string", ["get", "ele"]], " m"]],
        "text-font": FONT, "text-size": 10, "text-offset": [0, 0.9], "text-anchor": "top",
        "text-optional": True,
    },
    "paint": {"text-color": "#6b4a2b", "text-halo-color": C["halo"], "text-halo-width": 1.4},
})
add({
    "id": "place-small", "type": "symbol", "source": "omt", "source-layer": "place",
    "minzoom": 10, "filter": cls("village", "hamlet", "suburb", "locality", "isolated_dwelling"),
    "layout": {"text-field": NAME, "text-font": FONT, "text-size": interp(10, 10, 14, 13),
               "text-max-width": 8},
    "paint": {"text-color": C["text_soft"], "text-halo-color": C["halo"], "text-halo-width": 1.5},
})
add({
    "id": "place-town", "type": "symbol", "source": "omt", "source-layer": "place",
    "minzoom": 7, "filter": cls("town"),
    "layout": {"text-field": NAME, "text-font": FONT_B, "text-size": interp(7, 11, 13, 16),
               "text-max-width": 8},
    "paint": {"text-color": C["text"], "text-halo-color": C["halo"], "text-halo-width": 1.6},
})
add({
    "id": "place-city", "type": "symbol", "source": "omt", "source-layer": "place",
    "filter": cls("city"),
    "layout": {"text-field": NAME, "text-font": FONT_B, "text-size": interp(4, 12, 12, 19),
               "text-max-width": 8},
    "paint": {"text-color": C["text"], "text-halo-color": C["halo"], "text-halo-width": 1.8},
})
add({
    "id": "place-state", "type": "symbol", "source": "omt", "source-layer": "place",
    "maxzoom": 7, "filter": cls("state"),
    "layout": {"text-field": NAME, "text-font": FONT_B, "text-size": 12, "text-transform": "uppercase",
               "text-letter-spacing": 0.15},
    "paint": {"text-color": "#8a7a9a", "text-halo-color": C["halo"], "text-halo-width": 1.2},
})

style = {
    "version": 8,
    "name": "MotoNav Topo",
    "glyphs": "asset://glyphs/{fontstack}/{range}.pbf",
    "sprite": "asset://sprites/topo",
    "sources": {
        "omt": {"type": "vector", "url": "@OMT_URL@",
                "attribution": "© OpenStreetMap contributors · OpenMapTiles · OpenFreeMap"},
        "dem": {"type": "raster-dem", "tiles": ["@DEM_URL@"], "encoding": "terrarium",
                "tileSize": 256, "maxzoom": 12,
                "attribution": "Terrain: Mapzen Terrain Tiles (SRTM, GA)"},
        "contours": {"type": "vector", "tiles": ["@CONTOUR_URL@"], "minzoom": 10, "maxzoom": 12},
    },
    "layers": layers,
}

here = os.path.dirname(os.path.abspath(__file__))
out = os.path.join(here, "..", "..", "app", "src", "main", "assets", "styles", "vector-topo.json")
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, "w") as f:
    json.dump(style, f, indent=1)
print(f"{len(layers)} layers -> {os.path.normpath(out)}")
