"""Ação do operador do provedor falso (FAKE_PSP) do zeny-front.

Uso: fake-psp.py listar
     fake-psp.py aprovar <pix|devolucao|terminal> [id]
     fake-psp.py recusar <pix|devolucao|terminal> [id]

Lê o diário do WireMock (`/__admin/requests/find`) para achar o que o servidor pediu, e registra
(`/__admin/mappings`) um stub de prioridade 1 para aquele id com o estado final do protocolo do FAKE_PSP do pin
(FakePspWire.kt e FakePspTerminalWire.kt). Sem id, decide o pendente mais recente do tipo.

Só biblioteca padrão. A URL do /__admin vem de ZENY_FAKE_PSP_ADMIN (padrão http://fake-psp:8080). O diário guarda os
cabeçalhos dos pedidos (inclusive o Authorization): este script nunca os lê nem os imprime.

Saída: 0 feito; 1 recusa de negócio (id inexistente, já decidido, de outro tipo, nada pendente) ou falha ao falar com
o /__admin; 2 uso incorreto.
"""

import json
import os
import random
import re
import string
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone

ADMIN = os.environ.get("ZENY_FAKE_PSP_ADMIN", "http://fake-psp:8080").rstrip("/")
TIMEOUT = 10
MARK = "zeny-fake-psp"
KINDS = ("pix", "devolucao", "terminal")
KIND_NAME = {"pix": "cobrança Pix", "devolucao": "devolução", "terminal": "order do terminal"}
KIND_PLURAL = {"pix": "Cobranças Pix", "devolucao": "Devoluções", "terminal": "Orders do terminal"}
JSON_HEADERS = {"Content-Type": "application/json"}
# O rtrId das devoluções (D + ISPB + data e hora + 11 letras ou dígitos) é o mesmo dos stubs de mappings.json.
RETURN_ID = "D" + "00000000" + "000000000000" + "FAKEPSP0000"


class Failure(Exception):
    """Falha que sai com um código e uma mensagem em pt-BR, sem rastro de exceção."""

    def __init__(self, message, code=1):
        super().__init__(message)
        self.code = code


def admin(method, path, payload=None):
    data = None if payload is None else json.dumps(payload).encode()
    request = urllib.request.Request(ADMIN + path, data=data, method=method, headers=JSON_HEADERS)
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT) as response:
            return json.loads(response.read() or b"{}")
    except urllib.error.HTTPError as error:
        raise Failure(f"A API de administração do provedor falso respondeu {error.code}.")
    except (urllib.error.URLError, OSError, ValueError):
        raise Failure(f"Não foi possível falar com a API de administração do provedor falso em {ADMIN}.")


def now_iso():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def logged_at(entry):
    """O instante do pedido em ms; ausente ou fora do formato vale 0 (o valor nunca vai à saída)."""
    value = entry.get("loggedDate", 0)
    return value if isinstance(value, int) and not isinstance(value, bool) else 0


def url_of(entry):
    """A URL do pedido do diário sem a query; vazia se a entrada não a traz."""
    url = entry.get("url")
    return url.split("?", 1)[0] if isinstance(url, str) else ""


def body_of(entry):
    try:
        body = json.loads(entry.get("body") or "{}")
    except ValueError:
        return {}
    return body if isinstance(body, dict) else {}


def find(method, pattern):
    found = admin("POST", "/__admin/requests/find", {"method": method, "urlPathPattern": pattern})
    requests = found.get("requests", []) if isinstance(found, dict) else []
    return [entry for entry in requests if isinstance(entry, dict) and url_of(entry)]


def decided():
    """Os (tipo, id) já decididos: os stubs que este script registrou, marcados no metadata."""
    result = {}
    for mapping in admin("GET", "/__admin/mappings").get("mappings", []):
        mark = (mapping.get("metadata") or {}).get(MARK)
        if mark:
            result[(mark["tipo"], mark["id"])] = mark["decisao"]
    return result


def pix_items():
    items = {}
    for entry in find("PUT", "/cob/[A-Za-z0-9]{26,35}"):
        txid = url_of(entry).rsplit("/", 1)[1]
        amount = (body_of(entry).get("valor") or {}).get("original")
        if amount:
            items[txid] = {"tipo": "pix", "id": txid, "valor": amount, "quando": logged_at(entry)}
    return items


def refund_items():
    items = {}
    for entry in find("PUT", "/pix/[A-Za-z0-9]{32}/devolucao/[^/]+"):
        parts = url_of(entry).split("/")
        amount = body_of(entry).get("valor")
        if amount:
            items[parts[4]] = {
                "tipo": "devolucao",
                "id": parts[4],
                "valor": amount,
                "quando": logged_at(entry),
                "e2e": parts[2],
            }
    return items


def order_items():
    items = {}
    for entry in find("POST", "/v1/orders"):
        body = body_of(entry)
        reference = body.get("external_reference")
        payments = (body.get("transactions") or {}).get("payments") or [{}]
        amount = payments[0].get("amount")
        terminal = ((body.get("config") or {}).get("point") or {}).get("terminal_id")
        if reference and amount and terminal:
            order_id = "ORD" + reference.upper()
            items[order_id] = {
                "tipo": "terminal",
                "id": order_id,
                "valor": amount,
                "quando": logged_at(entry),
                "referencia": reference,
                "terminal": terminal,
            }
    return items


COLLECTORS = {"pix": pix_items, "devolucao": refund_items, "terminal": order_items}


def pending(kind, done):
    return sorted(
        (item for item in COLLECTORS[kind]().values() if (kind, item["id"]) not in done),
        key=lambda item: item["quando"],
        reverse=True,
    )


def clock(item):
    return datetime.fromtimestamp(item["quando"] / 1000, timezone.utc).strftime("%H:%M:%S")


def list_pending():
    done = decided()
    for kind in KINDS:
        items = pending(kind, done)
        print(f"{KIND_PLURAL[kind]} pendentes: {len(items)}")
        for item in items:
            print(f"  {item['id']}  valor {item['valor']}  às {clock(item)} UTC")


def pick(kind, wanted):
    done = decided()
    if wanted is None:
        items = pending(kind, done)
        if not items:
            raise Failure(f"Nenhuma {KIND_NAME[kind]} pendente.")
        return items[0]
    item = COLLECTORS[kind]().get(wanted)
    if item is None:
        others = [other for other in KINDS if other != kind and wanted in COLLECTORS[other]()]
        if others:
            raise Failure(f"O id {wanted} é de outro tipo ({KIND_NAME[others[0]]}), não de {KIND_NAME[kind]}.")
        raise Failure(f"O id {wanted} não encontrado entre os pedidos de {KIND_NAME[kind]} ao provedor.")
    if (kind, wanted) in done:
        raise Failure(f"O id {wanted} já foi decidido ({done[(kind, wanted)]}).")
    return item


def stub(kind, item, decision, request, response, name):
    return {
        "name": f"fake-psp {kind} {decision} {item['id']} {name}".strip(),
        "priority": 1,
        "metadata": {MARK: {"tipo": kind, "id": item["id"], "decisao": decision}},
        "request": request,
        "response": {"status": 200, "headers": JSON_HEADERS, "jsonBody": response},
    }


def pix_stubs(item, approve):
    body = {
        "txid": item["id"],
        "status": "CONCLUIDA" if approve else "REMOVIDA_PELO_PSP",
        "calendario": {"criacao": now_iso(), "expiracao": 3600},
        "valor": {"original": item["valor"]},
        "chave": "chave-do-hotel",
        "pixCopiaECola": "00020126-copia-e-cola-demo",
    }
    if approve:
        end_to_end = "E00000000" + datetime.now(timezone.utc).strftime("%Y%m%d%H%M") + random_id(11)
        body["pix"] = [{"endToEndId": end_to_end, "txid": item["id"], "valor": item["valor"], "horario": now_iso()}]
    return [("", {"method": "GET", "urlPath": "/cob/" + item["id"]}, body)]


def refund_stubs(item, approve):
    body = {
        "id": item["id"],
        "rtrId": RETURN_ID,
        "valor": item["valor"],
        "horario": {"solicitacao": now_iso()},
        "status": "DEVOLVIDO" if approve else "NAO_REALIZADO",
    }
    path = f"/pix/{item['e2e']}/devolucao/{item['id']}"
    return [("", {"method": "GET", "urlPath": path}, body)]


def order_body(item, approve):
    payment = {
        "id": "PAY" + item["id"][3:],
        "status": "processed" if approve else "rejected",
        "amount": item["valor"],
    }
    if approve:
        payment["date_approved"] = now_iso()
        payment["payment_method"] = {"id": "visa"}
        payment["card"] = {"last_digits": "4242"}
    return {
        "id": item["id"],
        "type": "point",
        "status": "processed" if approve else "failed",
        "external_reference": item["referencia"],
        "total_amount": item["valor"],
        "config": {"point": {"terminal_id": item["terminal"]}},
        "transactions": {"payments": [payment]},
    }


def order_stubs(item, approve):
    body = order_body(item, approve)
    by_reference = {
        "method": "GET",
        "urlPath": "/v1/orders",
        "queryParameters": {"external_reference": {"equalTo": item["referencia"]}},
    }
    return [
        ("", {"method": "GET", "urlPath": "/v1/orders/" + item["id"]}, body),
        ("busca", by_reference, {"data": [body]}),
    ]


STUBS = {"pix": pix_stubs, "devolucao": refund_stubs, "terminal": order_stubs}


def random_id(length):
    return "".join(random.SystemRandom().choice(string.ascii_uppercase + string.digits) for _ in range(length))


def decide(kind, wanted, approve):
    item = pick(kind, wanted)
    decision = "aprovar" if approve else "recusar"
    for name, request, response in STUBS[kind](item, approve):
        admin("POST", "/__admin/mappings", stub(kind, item, decision, request, response, name))
    print(f"{KIND_NAME[kind].capitalize()} {item['id']} (valor {item['valor']}): {'aprovada' if approve else 'recusada'}.")
    print("O servidor vê a decisão na próxima verificação (até cerca de 40 segundos).")


def usage():
    return "Uso: fake-psp.py listar | aprovar <pix|devolucao|terminal> [id] | recusar <pix|devolucao|terminal> [id]"


def main(argv):
    if argv == ["listar"]:
        list_pending()
        return 0
    if len(argv) in (2, 3) and argv[0] in ("aprovar", "recusar") and argv[1] in KINDS:
        wanted = argv[2] if len(argv) == 3 else None
        if wanted is not None and not re.fullmatch(r"[A-Za-z0-9_.-]{1,80}", wanted):
            raise Failure("Id fora do formato esperado.")
        decide(argv[1], wanted, argv[0] == "aprovar")
        return 0
    raise Failure(usage(), 2)


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except Failure as failure:
        print(failure, file=sys.stderr)
        sys.exit(failure.code)
    except Exception:
        # Resposta inesperada do /__admin: mensagem fixa, sem rastro e sem ecoar valor (o diário tem o Authorization).
        print("Resposta inesperada da API de administração do provedor falso.", file=sys.stderr)
        sys.exit(1)
