# Shared UI assets

- `InterVariable.ttf` is the Inter variable font distributed by the Inter project at https://github.com/rsms/inter, under the SIL Open Font License 1.1. `OFL.txt` is the license text from that project.
- `map-liberty-dark.json` is derived from the canonical OpenFreeMap styles project at https://github.com/hyperknot/openfreemap-styles. Its dark base comes from the Dark style; selected point of interest and airport symbol layers are retained from Liberty and recolored for dark contrast. Its OpenFreeMap tile, sprite, and glyph resources are served from `tiles.openfreemap.org`.
- The OpenFreeMap styles repository is MIT licensed. The Dark style code is BSD-3-Clause and its design is CC BY 4.0. The Liberty style JSON is BSD licensed; its own license notice identifies the inherited OSM Liberty design as CC BY 3.0 and the OpenMapTiles design/data styling as CC BY 4.0. The upstream notices are retained in `LICENSE-openfreemap-styles.md`, `LICENSE-dark.md`, and `LICENSE-liberty.md`.
- The map displays OpenMapTiles and OpenStreetMap data. Its visible map credits include OpenFreeMap, OpenMapTiles, and OpenStreetMap contributors. The map also links directly to the applicable Dark and Liberty style license notices so style-design attribution remains reachable from the map.
- `map-index-light.json` adapts the bundled `map-liberty-dark.json` to a light greyscale palette. It reduces road labels and point of interest icons at low zoom. The same upstream credits and licences apply.
- The WebP images in `../photos/drawable-nodpi/` were generated for the Illuc Index design using OpenAI image generation. Both clients use them as decorative illustrations. They are not verified photos of individual venues.
- The web Maps & directions previews in `web/src/assets/maps/` are local renders of central Porto using OpenFreeMap tiles, OpenMapTiles and OpenStreetMap data. They use variations of the Index style described above. The sample place coordinates refer to the same viewport. Live trip maps apply the chosen palette and locally drawn POI symbols to the bundled Index style.
- The Midtown catalog in `map-landmarks.json` contains original Illuc icon paths, illustrative stepped silhouettes and manually selected landmark coordinates and building bounds. Detailed relief uses the attributed OpenMapTiles building footprints and height data.

## Directions app icons

The local copies in `web/src/assets/directions/` identify providers in Maps & directions. The artwork and marks belong to their respective owners.

- [Google Maps](https://apps.apple.com/us/app/google-maps/id585027354) from the App Store listing
- [Apple Maps](https://apps.apple.com/us/app/maps/id915056765) from the App Store listing
- [Waze](https://apps.apple.com/us/app/waze-navigation-live-traffic/id323229106) from the App Store listing
- [OpenStreetMap](https://www.openstreetmap.org/) from the [website logo](https://www.openstreetmap.org/assets/osm_logo_256-ed028f90468224a272961c380ecee0cfb73b8048b34f4b4b204b7f0d1097875d.png)
