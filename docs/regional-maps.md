# Self-host regional maps

This optional Compose overlay runs Photon for address lookup, PostGIS for place discovery, Valhalla for routing, and nginx for vector basemap assets. The gateway translates Illuc's [local provider contract](../backend/maps-contract.md#operator-configuration) to those services. The default installation needs only the root Compose file.

Run the commands below from a checkout of the Illuc repository. Keep the existing Compose project name if you are adding maps to an existing installation. The default regional PostGIS image targets `linux/amd64`. On other platforms, set `REGIONAL_POSTGIS_IMAGE` to a locally available equivalent PostgreSQL 17 image with PostGIS and the standard PostgreSQL entrypoint. You can also override `REGIONAL_VALHALLA_IMAGE` and `REGIONAL_ASSETS_IMAGE` to pin compatible images.

## Prepare a region

Choose a bounded region and supply the following files under an absolute directory such as `/srv/illuc-region`. The services use local files at runtime. Prepare them before starting the overlay.

| Path | Operator-provided data |
| --- | --- |
| `photon/photon.jar`, `photon/photon_data/` | A Photon 1.x release JAR and matching embedded OpenSearch index. Obtain a compatible export if available for your region, or import your own dump as described upstream. The container needs read/write access to the index. Set `REGIONAL_DATA_UID` and `REGIONAL_DATA_GID` if its owner differs from `1000:1000`. Set `REGIONAL_PHOTON_HEAP` to match the index and host memory, with a default of `2g`. [Photon setup and import](https://github.com/komoot/photon/blob/master/docs/usage.md) |
| `valhalla/valhalla.json`, `valhalla/tiles/` or graph extract | A config and graph processed from your regional OSM PBF using the Valhalla version you deploy. The config must listen on `tcp://*:8002` and enable the standard `/route` action. Use absolute container paths under `/valhalla-data` for graph tiles and any optional admin or time zone databases. The overlay mounts this directory read-only and runs the service with `REGIONAL_VALHALLA_THREADS` (default `2`). [Valhalla tile build instructions](https://github.com/valhalla/valhalla/blob/master/docs/docs/start/building.md) |
| `assets/style.json`, `assets/tiles/{z}/{x}/{y}.pbf` | MapLibre v8 style and XYZ vector tiles. Copy [the example style](../deploy/regional/style.example.json) and change its host, tile bounds, zoom range, source layers, and attribution to match your tiles. It renders a background, water, and roads from OpenMapTiles-compatible layer names. If your style uses glyphs or sprites, place them under `assets/` too and point the style to their HTTPS URLs on your own host. Provide raw pbf tiles with the bundled asset server. If you have gzipped tiles, decompress them or configure your own server to send the appropriate content encoding. [MapLibre vector style reference](https://maplibre.org/maplibre-style-spec/sources/#vector) |

To prepare Valhalla files using an installed matching version of its tools, generate the config against the container paths and build in an environment where those paths are mounted writable. For example, with your extract staged at `/valhalla-data/region.osm.pbf` inside that build environment:

```sh
mkdir -p /valhalla-data/tiles
valhalla_build_config --mjolnir-tile-dir /valhalla-data/tiles > /valhalla-data/valhalla.json
valhalla_build_tiles -c /valhalla-data/valhalla.json /valhalla-data/region.osm.pbf
```

For discovery, export named OSM and/or Overture POIs for the region and normalize them to the CSV below. Use WGS84 points (`longitude,latitude`) and choose a representative point for OSM ways or areas. Map source categories to `food`, `lodging`, `sights`, `shopping`, `transport`, or `outdoors`. Use stable IDs prefixed by dataset to avoid collisions, such as `osm:node:<id>`, `osm:way:<id>`, and `overture:<id>`. The import expects this exact UTF-8 header. Address is optional. Retain the source attribution for each row and follow the licenses of the data you import. [OSM attribution](https://www.openstreetmap.org/copyright) · [Overture Places data](https://docs.overturemaps.org/guides/places/) · [Overture licensing and attribution](https://docs.overturemaps.org/attribution/)

```csv
id,name,address,category,longitude,latitude,attribution
osm:node:fixture,Fixture cafe,,food,-9.13,38.71,© OpenStreetMap contributors
overture:fixture,Fixture lookout,,sights,-9.131,38.712,Overture Maps Foundation
```

## Enable the overlay

Add the following to the existing `.env` and set its permissions to `600`. Use two distinct strong random passwords for the regional database administrator and the gateway's read-only role. The regional database uses them when initializing its own volume. If you rotate either password on an existing volume, change the corresponding PostgreSQL role password as well.

```dotenv
REGIONAL_DATA_DIR=/srv/illuc-region
REGIONAL_DB_PASSWORD=<generated-admin-password>
REGIONAL_READER_PASSWORD=<generated-reader-password>
REGIONAL_ASSETS_PORT=8081
ILLUC_MAP_STYLE_MODE=custom
ILLUC_MAP_STYLE_URL=/maps/style.json
ILLUC_MAP_STYLE_ATTRIBUTION="© OpenStreetMap contributors"
ILLUC_MAP_GEOCODER=local
ILLUC_MAP_LOCAL_GEOCODER_URL=http://map-gateway:8090
ILLUC_MAP_PLACES=local
ILLUC_MAP_LOCAL_PLACES_URL=http://map-gateway:8090
ILLUC_MAP_ROUTER=local
ILLUC_MAP_LOCAL_ROUTER_URL=http://map-gateway:8090
ILLUC_UPDATE_CHECKS=false
```

Leave `ILLUC_GEOAPIFY_API_KEY` unset. Serve `/maps/` from the asset container along with the normal Illuc HTTPS origin. For a host nginx reverse proxy, this location preserves the path and suppresses tile request logging there:

```nginx
location /maps/ {
    access_log off;
    proxy_pass http://127.0.0.1:8081;
}
```

Use the origin clients actually reach in the style's tile, sprite, glyph, and TileJSON URLs. Ensure that origin is reachable and trusted on Android as well as web. If using a separate HTTPS origin, set its full style URL and configure cross-origin access for assets. Keep the gateway, Photon, Valhalla, and PostGIS on the private network. Only the static asset server has a new loopback port.

```sh
docker compose -f docker-compose.yaml -f deploy/regional/compose.yaml up -d --build --wait
./scripts/import-regional-places.sh /srv/illuc-region/places.csv
```

Use both Compose files for later regional `up`, `ps`, `logs`, and `down` commands. The import replaces the full regional discovery catalog in a transaction. The main Illuc database, which holds trip edits, is separate. Stop Photon before replacing its index, and restart Valhalla after replacing its graph. Keep provider logging private because requests include search text or coordinates.

## Coverage and limits

- Coverage comes from the chosen Photon index, POI catalog, routing graph, and basemap. They can have different boundaries and update dates. The overlay provides no automatic downloads, data conversion, cross-dataset deduplication, or timezone lookup. Photon returns address suggestions, and discovery details apply to IDs from the regional POI catalog.
- Places are filtered by the six supported categories and optional case-insensitive name substring. A circle spans 1–25,000 m, ordered by proximity. A bounding box can span up to five degrees on either axis and cannot cross the antimeridian. Lookup returns at most 20 results, or five for reverse geocoding.
- Valhalla serves walking, cycling, and driving for 2–12 ordered waypoints. The gateway caps the total geometry at 30,000 positions. Valhalla's graph and costing limits also apply. The adapter returns geometry, distance, and duration. Coverage gaps can yield empty search results or a 422 from routing.
- Illuc has a four-second provider deadline. The gateway limits each HTTP upstream read to 2 MiB and configures a 2.5-second socket timeout, a two-second database connection timeout, and a 1.5-second SQL statement deadline. Start with a small region and confirm its usual routes fit these limits before expanding coverage.
- The example style has no remote font or sprite references. A replacement must keep every asset URL on your infrastructure for local-only map traffic. The asset server delivers prebuilt tiles on demand. For optional Android offline downloads, see the [custom style build setting](deployment.md#maps-and-place-providers).

If the API exposes a capability but requests fail, use `docker compose -f docker-compose.yaml -f deploy/regional/compose.yaml ps` and inspect the corresponding service logs. For map asset problems, fetch `/maps/style.json` and a tile URL from the client's network. For failed lookup, verify the mounted Photon directory contains its index and check that the POI import completed. For routing, verify the graph files match the running Valhalla version and contain both endpoints.

## Integration check

Build a current Illuc image using the [source build instructions](../README.md#build-from-source). Run the default and regional checks from the repository root:

```sh
./scripts/smoke.sh illuc:local
./scripts/smoke-regional.sh illuc:local
```

The regional check needs Bash, OpenSSL, curl, jq, and coreutils. It starts an isolated Compose project with the real Illuc API, gateway, PostGIS, and nginx. It imports three CSV rows, checks lookup, discovery, details, routing and attribution, and serves one generated vector tile. Photon and Valhalla use small local HTTP fixtures, so this check requires no regional datasets or Photon and Valhalla images. Set `REGIONAL_POSTGIS_IMAGE` to use an existing compatible PostGIS image. To validate a real deployment, test an address, a known discovery point, and a route within your loaded region from a signed-in client and confirm tiles come from your configured asset origin.
