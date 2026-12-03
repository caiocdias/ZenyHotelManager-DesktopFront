"""Ação do operador do provedor falso (FAKE_PSP) do zeny-front.

Uso: fake-psp.py listar
     fake-psp.py aprovar <pix|devolucao|terminal|preautorizacao|captura|estorno> [id]
     fake-psp.py recusar <pix|devolucao|terminal|preautorizacao|captura|estorno> [id]

Lê o diário do WireMock (`/__admin/requests/find`) para achar o que o servidor pediu, e registra
(`/__admin/mappings`) um stub de prioridade 1 para aquele id com o estado final do protocolo do FAKE_PSP do pin
(FakePspWire.kt e FakePspTerminalWire.kt). Sem id, decide o pendente mais recente do tipo.

Pré-autorização Smart POS (order de captura manual, `capture_mode: manual`): `preautorizacao` aprova (a order fica
`action_required`/`waiting_capture`) ou recusa (`failed`); ao aprovar, registra também a captura e o cancelamento da
order, que o servidor confirma na resposta e o mock responde na hora (a liberação não tem ação do operador). `captura`
decide o pedido de captura que o servidor enviou à order aprovada: aprovar registra a order `processed` com o valor
capturado do corpo do pedido (a sobra, o pré-autorizado menos o capturado, é a liberada), recusar registra `failed`.
O id da captura é `CAP` mais o final do id da order.

Estorno da venda Smart POS (`POST /v1/orders/{id}/refund`): ao aprovar a venda (`terminal`), registra também o estorno,
que o mock responde na hora com o reembolso em andamento (`in_process`) e deixa a consulta da order com ele pendente.
`estorno` decide o pedido de estorno que o servidor enviou à venda aprovada: aprovar registra a order `refunded` com
o reembolso `processed` do valor inteiro; recusar, a order `processed` com o reembolso `rejected`. O id do estorno é
`EST` mais o final do id da order.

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
from decimal import Decimal

ADMIN = os.environ.get("ZENY_FAKE_PSP_ADMIN", "http://fake-psp:8080").rstrip("/")
TIMEOUT = 10
MARK = "zeny-fake-psp"
KINDS = ("pix", "devolucao", "terminal", "preautorizacao", "captura", "estorno")
KIND_NAME = {
    "pix": "cobrança Pix",
    "devolucao": "devolução",
    "terminal": "order do terminal",
    "preautorizacao": "pré-autorização",
    "captura": "captura",
    "estorno": "estorno",
}
KIND_PLURAL = {
    "pix": "Cobranças Pix",
    "devolucao": "Devoluções",
    "terminal": "Orders do terminal",
    "preautorizacao": "Pré-autorizações",
    "captura": "Capturas",
    "estorno": "Estornos",
}
JSON_HEADERS = {"Content-Type": "application/json"}
# O rtrId das devoluções (D + ISPB + data e hora + 11 letras ou dígitos) é o mesmo dos stubs de mappings.json.
RETURN_ID = "D" + "00000000" + "000000000000" + "FAKEPSP0000"
REFERENCE = re.compile(r"[A-Za-z0-9_-]{1,80}")
AMOUNT = re.compile(r"[0-9]{1,12}(\.[0-9]{1,2})?")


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


def order_items(manual=False):
    """As orders pedidas ao mock: a venda (sem captura manual) ou a pré-autorização (`capture_mode: manual`)."""
    items = {}
    for entry in find("POST", "/v1/orders"):
        body = body_of(entry)
        if (body.get("capture_mode") == "manual") != manual:
            continue
        reference = body.get("external_reference")
        payments = (body.get("transactions") or {}).get("payments") or [{}]
        amount = payments[0].get("amount")
        terminal = ((body.get("config") or {}).get("point") or {}).get("terminal_id")
        if isinstance(reference, str) and REFERENCE.fullmatch(reference) and amount and terminal:
            order_id = "ORD" + reference.upper()
            items[order_id] = {
                "tipo": "preautorizacao" if manual else "terminal",
                "id": order_id,
                "valor": amount,
                "quando": logged_at(entry),
                "referencia": reference,
                "terminal": terminal,
            }
    return items


def capture_id(order_id):
    return "CAP" + order_id[3:]


def capture_items():
    """Os pedidos de captura das pré-autorizações aprovadas: a mais recente por order, com o valor do corpo."""
    orders = order_items(manual=True)
    done = decided()
    items = {}
    for entry in find("POST", "/v1/orders/[A-Za-z0-9_-]{1,83}/capture"):
        order = orders.get(url_of(entry).split("/")[3])
        payments = (body_of(entry).get("transactions") or {}).get("payments") or [{}]
        amount = payments[0].get("amount")
        if order is None or done.get(("preautorizacao", order["id"])) != "aprovar":
            continue
        if not isinstance(amount, str) or not AMOUNT.fullmatch(amount):
            continue
        item = {
            "tipo": "captura",
            "id": capture_id(order["id"]),
            "valor": amount,
            "quando": logged_at(entry),
            "order": order,
        }
        if item["id"] not in items or items[item["id"]]["quando"] <= item["quando"]:
            items[item["id"]] = item
    return items


def refund_order_id(order_id):
    return "EST" + order_id[3:]


def refund_request_items():
    """Os pedidos de estorno das vendas aprovadas: o mais recente por order, com o valor inteiro da venda."""
    orders = order_items()
    done = decided()
    items = {}
    for entry in find("POST", "/v1/orders/[A-Za-z0-9_-]{1,83}/refund"):
        order = orders.get(url_of(entry).split("/")[3])
        if order is None or done.get(("terminal", order["id"])) != "aprovar":
            continue
        item = {
            "tipo": "estorno",
            "id": refund_order_id(order["id"]),
            "valor": order["valor"],
            "quando": logged_at(entry),
            "order": order,
        }
        if item["id"] not in items or items[item["id"]]["quando"] <= item["quando"]:
            items[item["id"]] = item
    return items


COLLECTORS = {
    "pix": pix_items,
    "devolucao": refund_items,
    "terminal": order_items,
    "preautorizacao": lambda: order_items(manual=True),
    "captura": capture_items,
    "estorno": refund_request_items,
}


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


def compact(value):
    return json.dumps(value, separators=(",", ":"))


class Raw(dict):
    """A resposta completa do stub (em vez do `jsonBody` com status 200), para o corpo com template."""


def stub(kind, item, decision, request, response, name, extra=None):
    return {
        "name": f"fake-psp {kind} {decision} {item['id']} {name}".strip(),
        "priority": 1,
        "metadata": {MARK: {"tipo": kind, "id": item["id"], "decisao": decision}},
        "request": request,
        "response": dict(response)
        if isinstance(response, Raw)
        else {"status": 200, "headers": JSON_HEADERS, "jsonBody": response},
        **(extra or {}),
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


def pix_refund_stubs(item, approve):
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


def refund_order(order, order_status, payment_status, refund_status):
    """A venda comum com o único reembolso do valor inteiro (`transactions.refunds[]` do fio do pin)."""
    body = order_body(order, True)
    body["status"] = order_status
    body["transactions"]["payments"][0]["status"] = payment_status
    body["transactions"]["refunds"] = [
        {
            "id": "REF" + order["id"][3:],
            "transaction_id": "PAY" + order["id"][3:],
            "amount": order["valor"],
            "status": refund_status,
        }
    ]
    return body


def refund_request_stub(item):
    """O estorno pedido à venda aprovada: respondido na hora com o reembolso em andamento, e a consulta fica igual."""
    pending = refund_order(item, "processed", "processed", "in_process")
    lookups = []
    for _, request, response in order_lookups(pending):
        pending_lookup = stub("estorno", item, "pedir", request, response, "pendente")
        pending_lookup.pop("metadata")
        lookups.append(
            {
                "name": "webhook",
                "parameters": {
                    "method": "POST",
                    "url": "http://localhost:8080/__admin/mappings",
                    "headers": JSON_HEADERS,
                    "body": compact(pending_lookup),
                },
            }
        )
    reply = Raw(status=201, headers=JSON_HEADERS, body=compact(pending))
    request = {"method": "POST", "urlPath": f"/v1/orders/{item['id']}/refund"}
    return ("estorno", request, reply, {"serveEventListeners": lookups})


def estorno_stubs(item, approve):
    order = item["order"]
    if approve:
        return order_lookups(refund_order(order, "refunded", "refunded", "processed"))
    return order_lookups(refund_order(order, "processed", "processed", "rejected"))


def order_stubs(item, approve):
    body = order_body(item, approve)
    by_reference = {
        "method": "GET",
        "urlPath": "/v1/orders",
        "queryParameters": {"external_reference": {"equalTo": item["referencia"]}},
    }
    stubs = [
        ("", {"method": "GET", "urlPath": "/v1/orders/" + item["id"]}, body),
        ("busca", by_reference, {"data": [body]}),
    ]
    # A venda aprovada pode ser estornada: o pedido de estorno é respondido na hora, com a decisão depois.
    return stubs + [refund_request_stub(item)] if approve else stubs


def manual_order(item, status, payments, detail=None):
    """A order de captura manual (pré-autorização) no fio do pin: ecoa `capture_mode: manual`."""
    order = {
        "id": item["id"],
        "type": "point",
        "capture_mode": "manual",
        "status": status,
        "external_reference": item["referencia"],
        "total_amount": item["valor"],
        "config": {"point": {"terminal_id": item["terminal"]}},
        "transactions": {"payments": payments},
    }
    if detail:
        order["status_detail"] = detail
    return order


def card_payment(item, status, amount, detail=None):
    payment = {"id": "PAY" + item["id"][3:], "status": status, "amount": amount}
    if detail:
        payment["status_detail"] = detail
    if status != "rejected":
        payment["date_approved"] = now_iso()
        payment["payment_method"] = {"id": "visa"}
        payment["card"] = {"last_digits": "4242"}
    return payment


def order_lookups(order):
    """A consulta da order por id e a busca por referência, com a mesma order."""
    by_reference = {
        "method": "GET",
        "urlPath": "/v1/orders",
        "queryParameters": {"external_reference": {"equalTo": order["external_reference"]}},
    }
    return [
        ("", {"method": "GET", "urlPath": "/v1/orders/" + order["id"]}, order),
        ("busca", by_reference, {"data": [order]}),
    ]


def preauthorization_stubs(item, approve):
    if not approve:
        rejected = card_payment(item, "rejected", item["valor"])
        return order_lookups(manual_order(item, "failed", [rejected]))
    held = card_payment(item, "action_required", item["valor"], "waiting_capture")
    stubs = order_lookups(manual_order(item, "action_required", [held], "waiting_capture"))
    # A captura e o cancelamento o servidor confirma na resposta (e depois pela consulta): o mock responde na hora.
    # O valor capturado vem do corpo do pedido. A consulta fica autorizada até o operador decidir a captura; o
    # cancelamento (a liberação) registra a consulta cancelada, sem ação do operador.
    amount = "{{jsonPath request.body '$.transactions.payments[0].amount'}}"
    processed = card_payment(item, "processed", amount, "accredited")
    capture = Raw(
        status=200,
        headers=JSON_HEADERS,
        transformers=["response-template"],
        body=compact(manual_order(item, "processed", [processed], "accredited")),
    )
    canceled = manual_order(item, "canceled", [])
    lookup = {"method": "GET", "urlPath": "/v1/orders/" + item["id"]}
    canceled_lookup = stub("preautorizacao", item, "aprovar", lookup, canceled, "liberada")
    canceled_lookup.pop("metadata")
    registration = {
        "serveEventListeners": [
            {
                "name": "webhook",
                "parameters": {
                    "method": "POST",
                    "url": "http://localhost:8080/__admin/mappings",
                    "headers": JSON_HEADERS,
                    "body": compact(canceled_lookup),
                },
            }
        ]
    }
    stubs.append(("captura", {"method": "POST", "urlPath": f"/v1/orders/{item['id']}/capture"}, capture))
    stubs.append(
        ("cancelamento", {"method": "POST", "urlPath": f"/v1/orders/{item['id']}/cancel"}, canceled, registration)
    )
    return stubs


def capture_stubs(item, approve):
    order = item["order"]
    if approve:
        if Decimal(item["valor"]) > Decimal(order["valor"]):
            raise Failure(f"O valor da captura ({item['valor']}) passa do pré-autorizado ({order['valor']}).")
        payment = card_payment(order, "processed", item["valor"], "accredited")
        return order_lookups(manual_order(order, "processed", [payment], "accredited"))
    return order_lookups(manual_order(order, "failed", [card_payment(order, "rejected", order["valor"])]))


STUBS = {
    "pix": pix_stubs,
    "devolucao": pix_refund_stubs,
    "terminal": order_stubs,
    "preautorizacao": preauthorization_stubs,
    "captura": capture_stubs,
    "estorno": estorno_stubs,
}


def random_id(length):
    return "".join(random.SystemRandom().choice(string.ascii_uppercase + string.digits) for _ in range(length))


def decide(kind, wanted, approve):
    item = pick(kind, wanted)
    decision = "aprovar" if approve else "recusar"
    for name, request, response, *extra in STUBS[kind](item, approve):
        admin("POST", "/__admin/mappings", stub(kind, item, decision, request, response, name, *extra))
    print(f"{KIND_NAME[kind].capitalize()} {item['id']} (valor {item['valor']}): {'aprovada' if approve else 'recusada'}.")
    if kind == "captura" and approve:
        released = Decimal(item["order"]["valor"]) - Decimal(item["valor"])
        print(f"Capturado {item['valor']}; liberado {released} (pré-autorizado {item['order']['valor']}).")
    print("O servidor vê a decisão na próxima verificação (até cerca de 40 segundos).")


def usage():
    kinds = "|".join(KINDS)
    return f"Uso: fake-psp.py listar | aprovar <{kinds}> [id] | recusar <{kinds}> [id]"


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
