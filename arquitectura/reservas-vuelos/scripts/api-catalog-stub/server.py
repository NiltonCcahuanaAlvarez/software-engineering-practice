"""Catálogo de ciudades de demostración. Sólo para desarrollo local: no es el api-catalog real.

Contrato (el que consume RestCityLookupClient):
    GET /cities?airportCode=LIM -> 200 {"cities":[{"airportCode":"LIM","name":"Lima"}]}
    GET /cities?airportCode=XXX -> 200 {"cities":[]}          (ausencia confirmada)
    GET /health                 -> 200 {"status":"UP"}
"""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import parse_qs, urlparse

CITIES = {"LIM": "Lima", "CUZ": "Cusco", "AQP": "Arequipa", "BOG": "Bogotá", "MEX": "Ciudad de México", "SCL": "Santiago"}


class Handler(BaseHTTPRequestHandler):
    def _send(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        url = urlparse(self.path)
        if url.path == "/cities":
            code = (parse_qs(url.query).get("airportCode") or [""])[0].upper()
            cities = [{"airportCode": code, "name": CITIES[code]}] if code in CITIES else []
            self._send(200, {"cities": cities})
        elif url.path == "/health":
            self._send(200, {"status": "UP"})
        else:
            self._send(404, {"error": "not found"})

    def log_message(self, fmt, *args):  # un renglón por petición, sin datos sensibles
        print("api-catalog-stub", self.command, urlparse(self.path).path, flush=True)


if __name__ == "__main__":
    HTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
