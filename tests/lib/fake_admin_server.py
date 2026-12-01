"""API de administração do WireMock simulada, para os testes de tools/server-env/fake-psp/fake-psp.py.

Uso: python3 -I fake_admin_server.py DIARIO.json REGISTRADOS.json ARQUIVO_PORTA

- POST /__admin/requests/find: devolve as entradas de DIARIO.json (lista de pedidos no formato do WireMock) cujo
  método e caminho casam com o filtro (method, urlPath ou urlPathPattern).
- GET /__admin/mappings: devolve os stubs registrados (REGISTRADOS.json).
- POST /__admin/mappings: acrescenta o stub ao REGISTRADOS.json.
Só escuta em 127.0.0.1, numa porta livre, que grava em ARQUIVO_PORTA.
"""

import json
import re
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

journal_path, registered_path, port_path = sys.argv[1:4]


def load(path):
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


class Handler(BaseHTTPRequestHandler):
    def _reply(self, status, payload):
        data = json.dumps(payload).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _body(self):
        return json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}")

    def do_POST(self):
        body = self._body()
        if self.path == "/__admin/requests/find":
            found = []
            for entry in load(journal_path):
                path = entry["url"].split("?", 1)[0]
                if entry["method"] != body.get("method", entry["method"]):
                    continue
                if "urlPath" in body and path != body["urlPath"]:
                    continue
                if "urlPathPattern" in body and not re.fullmatch(body["urlPathPattern"], path):
                    continue
                found.append(entry)
            self._reply(200, {"requests": found})
        elif self.path == "/__admin/mappings":
            registered = load(registered_path)
            registered.append(body)
            with open(registered_path, "w", encoding="utf-8") as handle:
                json.dump(registered, handle)
            self._reply(201, body)
        else:
            self._reply(404, {})

    def do_GET(self):
        if self.path == "/__admin/mappings":
            registered = load(registered_path)
            self._reply(200, {"mappings": registered, "meta": {"total": len(registered)}})
        else:
            self._reply(404, {})

    def log_message(self, *_):
        pass


server = HTTPServer(("127.0.0.1", 0), Handler)
with open(port_path, "w", encoding="utf-8") as handle:
    handle.write(str(server.server_port))
server.serve_forever()
