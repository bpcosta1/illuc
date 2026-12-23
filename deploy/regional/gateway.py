"""Private adapter for the Illuc local provider contract."""

import json
import math
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, ProxyHandler, Request, build_opener

import psycopg
from psycopg.rows import dict_row


OSM_ATTRIBUTION = "© OpenStreetMap contributors"
CATEGORIES = {
    "catering": "food",
    "accommodation": "lodging",
    "tourism.sights": "sights",
    "tourism.attraction": "sights",
    "entertainment.museum": "sights",
    "commercial": "shopping",
    "public_transport": "transport",
    "leisure.park": "outdoors",
    "natural": "outdoors",
}
COSTINGS = {"walk": "pedestrian", "bicycle": "bicycle", "drive": "auto"}
MAX_UPSTREAM_BYTES = 2 * 1024 * 1024
PHOTON = os.getenv("PHOTON_URL", "http://map-photon:2322").rstrip("/")
VALHALLA = os.getenv("VALHALLA_URL", "http://map-valhalla:8002").rstrip("/")


class GatewayError(Exception):
    def __init__(self, status):
        self.status = status


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def read_json(response):
    body = response.read(MAX_UPSTREAM_BYTES + 1)
    if len(body) > MAX_UPSTREAM_BYTES:
        raise GatewayError(502)
    return json.loads(body)


def upstream(url, payload=None):
    request = Request(url)
    if payload is not None:
        request.data = json.dumps(payload).encode()
        request.add_header("Content-Type", "application/json")
    try:
        # Keep calls on the configured local endpoints, even if a proxy is set.
        with build_opener(ProxyHandler({}), NoRedirect()).open(request, timeout=2.5) as response:
            return read_json(response)
    except HTTPError as error:
        with error:
            if payload is not None and error.code == 400:
                try:
                    code = read_json(error).get("error_code")
                except (ValueError, AttributeError):
                    code = None
                if code in {154, 170, 171, 442}:
                    raise GatewayError(422) from None
        raise GatewayError(502) from None
    except (TimeoutError, URLError) as error:
        status = 504 if isinstance(getattr(error, "reason", error), TimeoutError) else 502
        raise GatewayError(status) from None


def collection(features):
    return {"type": "FeatureCollection", "features": features}


def point_feature(lon, lat, attribution, **properties):
    return {
        "type": "Feature",
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
        "properties": {**properties, "datasource": {"attribution": attribution}},
    }


def point(lon, lat):
    lon, lat = float(lon), float(lat)
    if not (-180 <= lon <= 180 and -90 <= lat <= 90):
        raise ValueError
    return lon, lat


def limit_of(params, maximum):
    limit = int(params["limit"])
    if not 1 <= limit <= maximum:
        raise ValueError
    return limit


def text_between(value, minimum, maximum):
    if not minimum <= len(value) <= maximum or any(ord(char) < 32 or ord(char) == 127 for char in value):
        raise ValueError
    return value


def photon(params, reverse):
    query = {"limit": limit_of(params, 5 if reverse else 20)}
    if reverse:
        query["lon"], query["lat"] = point(params["lon"], params["lat"])
        path = "/reverse"
    else:
        query["q"] = text_between(params["text"], 2, 160)
        if params.get("bias", "").startswith("proximity:"):
            query["lon"], query["lat"] = point(*params["bias"].removeprefix("proximity:").split(","))
        path = "/api"

    result = upstream(f"{PHOTON}{path}?{urlencode(query)}")
    features = []
    for feature in result["features"][:query["limit"]]:
        geometry = feature["geometry"]
        props = feature["properties"]
        if geometry["type"] != "Point":
            continue
        lon, lat = point(*geometry["coordinates"])
        street = " ".join(filter(None, (props.get("street"), props.get("housenumber"))))
        address = ", ".join(filter(None, dict.fromkeys((
            street, props.get("district"), props.get("city"), props.get("state"),
            props.get("postcode"), props.get("country"),
        ))))
        name = props.get("name") or street or props.get("city") or props.get("country")
        if name:
            features.append(point_feature(
                lon, lat, OSM_ATTRIBUTION, name=name,
                formatted=address or name, result_type=props.get("osm_value"),
            ))
    return collection(features)


PLACE_FIELDS = "id, name, address, category, longitude, latitude, attribution"
PLACE_FILTER = """
    category = ANY(%(categories)s)
    AND lower(name) LIKE lower(%(pattern)s)
"""
CIRCLE_FILTER = """
    ST_DWithin(geom::geography, ST_SetSRID(ST_MakePoint(%(lon)s, %(lat)s), 4326)::geography, %(radius)s)
"""
CIRCLE_ORDER = "geom::geography <-> ST_SetSRID(ST_MakePoint(%(lon)s, %(lat)s), 4326)::geography, id"
BOUNDS_FILTER = "ST_Intersects(geom, ST_MakeEnvelope(%(west)s, %(south)s, %(east)s, %(north)s, 4326))"


def places(params, detail):
    if detail:
        values = {"id": text_between(params["id"], 1, 2048)}
        sql = f"SELECT {PLACE_FIELDS} FROM regional_places WHERE id = %(id)s"
    else:
        name = text_between(params.get("name", ""), 0, 160)
        name = name.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        values = {
            "limit": limit_of(params, 20),
            "categories": list({CATEGORIES[category] for category in params["categories"].split(",")}),
            "pattern": f"%{name}%",
        }
        shape, _, numbers = params["filter"].partition(":")
        if shape == "circle":
            lon, lat, radius = numbers.split(",")
            lon, lat = point(lon, lat)
            radius = float(radius)
            if not 1 <= radius <= 25_000:
                raise ValueError
            values.update(lon=lon, lat=lat, radius=radius)
            spatial_filter, ordering = CIRCLE_FILTER, CIRCLE_ORDER
        elif shape == "rect":
            west, south, east, north = numbers.split(",")
            west, south = point(west, south)
            east, north = point(east, north)
            if not (0 < east - west <= 5 and 0 < north - south <= 5):
                raise ValueError
            values.update(west=west, south=south, east=east, north=north)
            spatial_filter, ordering = BOUNDS_FILTER, "lower(name), id"
        else:
            raise ValueError
        sql = f"""SELECT {PLACE_FIELDS} FROM regional_places
                  WHERE {spatial_filter} AND {PLACE_FILTER}
                  ORDER BY {ordering} LIMIT %(limit)s"""

    with psycopg.connect(connect_timeout=2, options="-c statement_timeout=1500", row_factory=dict_row) as conn:
        rows = conn.execute(sql, values).fetchall()
    if detail and not rows:
        raise GatewayError(404)
    return collection([
        point_feature(
            row["longitude"], row["latitude"], row["attribution"],
            name=row["name"], formatted=row["address"], place_id=row["id"], categories=[row["category"]],
        )
        for row in rows
    ])


def decode_polyline6(encoded, max_positions):
    coordinates, cursor = [], 0
    lat_lon = [0, 0]
    while cursor < len(encoded) and len(coordinates) < max_positions:
        for index in range(2):
            shift, value = 0, 0
            while True:
                if cursor == len(encoded) or shift > 30:
                    raise ValueError
                char = ord(encoded[cursor]) - 63
                if not 0 <= char <= 63:
                    raise ValueError
                cursor += 1
                value |= (char & 31) << shift
                if char < 32:
                    break
                shift += 5
            lat_lon[index] += (value >> 1) ^ -(value & 1)
        coordinates.append(point(lat_lon[1] / 1e6, lat_lon[0] / 1e6))
    if cursor != len(encoded) or len(coordinates) < 2:
        raise ValueError
    return coordinates


def route(params):
    entries = params["waypoints"].split("|")
    if not 2 <= len(entries) <= 12:
        raise ValueError
    locations = []
    for entry in entries:
        lat, lon = entry.split(",")
        lon, lat = point(lon, lat)
        locations.append({"lat": lat, "lon": lon, "type": "break"})

    result = upstream(f"{VALHALLA}/route", {
        "costing": COSTINGS[params["mode"]],
        "units": "kilometers",
        "shape_format": "polyline6",
        "directions_type": "none",
        "locations": locations,
    })
    trip = result["trip"]
    if trip["units"] != "kilometers" or len(trip["legs"]) != len(locations) - 1:
        raise ValueError

    def measures(summary):
        distance, time = summary["length"] * 1000, summary["time"]
        if any(not math.isfinite(value) or value < 0 for value in (distance, time)):
            raise ValueError
        return {"distance": distance, "time": time}

    lines, legs, remaining = [], [], 30_000
    for leg in trip["legs"]:
        line = decode_polyline6(leg["shape"], remaining)
        remaining -= len(line)
        lines.append(line)
        legs.append(measures(leg["summary"]))
    return collection([{
        "type": "Feature",
        "geometry": {"type": "MultiLineString", "coordinates": lines},
        "properties": {**measures(trip["summary"]), "legs": legs, "datasource": {"attribution": OSM_ATTRIBUTION}},
    }])


class RequestHandler(BaseHTTPRequestHandler):
    timeout = 5

    def do_GET(self):
        try:
            url = urlsplit(self.path)
            params = {name: values[0] for name, values in parse_qs(url.query, max_num_fields=16).items()}
            match url.path:
                case "/v1/geocode/search" | "/v1/geocode/autocomplete" | "/v1/geocode/reverse":
                    data = photon(params, reverse=url.path.endswith("/reverse"))
                case "/v2/places" | "/v2/place-details":
                    data = places(params, detail=url.path.endswith("/place-details"))
                case "/v1/routing":
                    data = route(params)
                case _:
                    raise GatewayError(404)
            status = 200
        except GatewayError as error:
            data, status = {"error": "Regional map request failed"}, error.status
        except (ValueError, KeyError, TypeError, AttributeError, IndexError, psycopg.Error):
            # Illuc validates public inputs before forwarding them. Errors here
            # indicate an invalid gateway request or an unavailable provider.
            data, status = {"error": "Regional map provider error"}, 502

        body = json.dumps(data).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *_):
        # The request URL contains search text or coordinates.
        pass


if __name__ == "__main__":
    with ThreadingHTTPServer(("", 8090), RequestHandler) as server:
        server.serve_forever()
