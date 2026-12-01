"""API de administração hostil, para o ataque a tools/server-env/fake-psp/fake-psp.py.

Uso: python3 -I fake_admin_hostile.py MODO ARQUIVO_PORTA SEGREDO

Todas as respostas carregam o SEGREDO (e um "Authorization: Bearer SEGREDO") no corpo, como um diário bruto faria.
MODO:
- erro500: 500 com o diário no corpo.
- naojson: 200 com texto que não é JSON.
- lista: 200 com uma lista na raiz.
- semurl: 200 com entradas sem o campo url.
- datatexto: 200 com entradas de Pix cujo loggedDate é texto com o segredo.
- corpolista: 200 com entradas cujo body é uma lista e valor é objeto.
"""

import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

mode, port_path, secret = sys.argv[1:4]
leak = {"headers": {"Authorization": "Bearer " + secret}, "clientSecret": secret}


def entries():
    if mode == "semurl":
        return [{"method": "PUT", **leak}]
    if mode == "datatexto":
        return [
            {
                "method": "PUT",
                "url": "/cob/TXID0123456789012345678901234",
                "body": '{"valor":{"original":"1.00"}}',
                "loggedDate": "Bearer " + secret,
                **leak,
            }
        ]
    if mode == "corpolista":
        return [{"method": "PUT", "url": "/cob/TXID0123456789012345678901234", "body": "[1]", **leak}]
    return []


class Handler(BaseHTTPRequestHandler):
    def _reply(self):
        if mode == "erro500":
            status, data = 500, json.dumps({"erro": "interno", **leak}).encode()
        elif mode == "naojson":
            status, data = 200, ("<html>Bearer " + secret + "</html>").encode()
        elif mode == "lista":
            status, data = 200, json.dumps([leak]).encode()
        else:
            status, data = 200, json.dumps({"requests": entries(), "mappings": [], **leak}).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length", "0")))
        self._reply()

    def do_GET(self):
        self._reply()

    def log_message(self, *_):
        pass


server = HTTPServer(("127.0.0.1", 0), Handler)
with open(port_path, "w", encoding="utf-8") as handle:
    handle.write(str(server.server_port))
server.serve_forever()
