"""Small HTTP fixtures matching the Photon and Valhalla responses used by Illuc."""

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit


class ProviderFixture(BaseHTTPRequestHandler):
    def reply(self, body, status=200):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(json.dumps(body).encode())

    def do_GET(self):
        url = urlsplit(self.path)
        query = parse_qs(url.query)
        if url.path == "/api" and query != {"q": ["Lookout"], "limit": ["24"], "lon": ["-9.13"], "lat": ["38.71"]}:
            return self.reply({}, 400)
        if url.path == "/reverse" and query != {"lon": ["-9.13"], "lat": ["38.71"], "limit": ["1"]}:
            return self.reply({}, 400)
        if url.path not in {"/api", "/reverse"}:
            return self.reply({}, 404)
        self.reply({
            "type": "FeatureCollection",
            "features": [{
                "type": "Feature",
                "properties": {"name": "Fixture Lookout", "city": "Lisbon", "osm_value": "viewpoint"},
                "geometry": {"type": "Point", "coordinates": [-9.13, 38.71]},
            }],
        })

    def do_POST(self):
        request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        locations = [
            {"lat": 38.71, "lon": -9.13, "type": "break"},
            {"lat": 38.71, "lon": -9.129, "type": "break"},
        ]
        if self.path != "/route" or request["costing"] != "pedestrian" or request["locations"] != locations:
            return self.reply({"error_code": 442}, 400)
        if request["units"] != "kilometers" or request["shape_format"] != "polyline6":
            return self.reply({}, 400)
        summary = {"length": 0.1, "time": 75}
        self.reply({"trip": {
            "units": "kilometers",
            "summary": summary,
            "legs": [{"summary": summary, "shape": "_ntyhA~_glP?o}@"}],
        }})

    def log_message(self, *_):
        pass


if __name__ == "__main__":
    with ThreadingHTTPServer(("", 8091), ProviderFixture) as server:
        server.serve_forever()
