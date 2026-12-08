"""Verify the purchase flow over HTTP and capture the approval email locally."""

import json
from contextlib import ExitStack
from datetime import datetime
from decimal import Decimal
from pathlib import Path
import subprocess
import sys
import time
import unittest
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from uuid import uuid4
import xml.etree.ElementTree as xml


EUREKA = "http://127.0.0.1:18761/eureka/"
GATEWAY = "http://127.0.0.1:28081"
AUTH = "/auth-service/v1/auth"
ORDERS = "/pedidos-service/v1/pedidos"
PAYMENTS = "/pagamentos-service/v1/pagamentos"
PRODUCTS = "/inventario-service/v1/produtos"
MAILPIT = "http://127.0.0.1:8025/api/v1"
MAIL_RECIPIENT = "ci@example.invalid"


def request(method, url, data=None, token=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    req = Request(url, method=method, headers=headers, data=data)
    try:
        response = urlopen(req, timeout=3)
    except HTTPError as error:
        response = error
    with response:
        body = response.read()
        return response.status, json.loads(body) if body else {}


def wait_for(description, check, processes):
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        for name, process in processes.items():
            if process.poll() is not None:
                raise RuntimeError(f"{name} exited with {process.returncode}. See its log.")
        try:
            value = check()
            if value:
                return value
        except (URLError, TimeoutError):
            pass
        time.sleep(0.5)
    raise TimeoutError(f"Timed out waiting for {description}")


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=8)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


class PurchaseFlow(unittest.TestCase):
    def setUp(self):
        self.resources = ExitStack()
        self.addCleanup(self.resources.close)
        self.processes = {}
        self.token = None
        self.start("discovery", 18761)
        wait_for("Eureka", lambda: request("GET", EUREKA + "apps")[0] == 200, self.processes)

        # Start callees before callers so their first registry fetch has the required routes.
        for module, database in (
            ("auth-service", "auth_service"),
            ("inventario-service", "inventario_service"),
            ("pedidos-service", "pedidos_ms"),
            ("pagamentos-service", None),
        ):
            self.start(module, 0, database)
            wait_for(module, lambda: self.registered(module), self.processes)

        self.start("gateway", 28081)
        wait_for("Gateway", lambda: self.registered("gateway"), self.processes)

    def start(self, module, port, database=None):
        jars = list(Path(module, "target").glob("*.jar"))
        if len(jars) != 1:
            raise RuntimeError(f"Expected one packaged JAR in {module}/target, found {len(jars)}")
        args = [
            "java", "-Xms64m", "-Xmx256m", "-XX:ActiveProcessorCount=2", "-jar", str(jars[0].resolve()),
            f"--server.port={port}", "--server.address=127.0.0.1",
            f"--eureka.client.service-url.defaultZone={EUREKA}",
            "--eureka.instance.ip-address=127.0.0.1",
            "--eureka.instance.prefer-ip-address=true",
            "--eureka.client.registry-fetch-interval-seconds=3",
            "--management.otlp.tracing.export.enabled=false",
        ]
        if module not in ("discovery", "gateway"):
            args.append("--management.server.address=127.0.0.1")
        if module == "discovery":
            # Keep discovery caching, but shorten its refresh interval for this test server.
            args.append("--eureka.server.response-cache-update-interval-ms=2000")
        if database:
            args.append(f"--spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/{database}")
        if module == "notificacoes-service":
            args.extend([
                "--spring.mail.host=127.0.0.1", "--spring.mail.port=1025",
                f"--spring.mail.username={MAIL_RECIPIENT}",
                f"--spring.mail.properties[mail.smtp.from]={MAIL_RECIPIENT}",
                "--spring.mail.properties[mail.smtp.auth]=false",
                "--spring.mail.properties[mail.smtp.starttls.enable]=false",
            ])
        log = self.resources.enter_context((REPORT_DIR / f"{module}.log").open("wb"))
        process = subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT)
        self.resources.callback(stop, process)
        self.processes[module] = process

    def registered(self, module):
        status, body = request("GET", EUREKA + "apps/" + module.upper())
        if status != 200:
            return False
        instances = body["application"]["instance"]
        if isinstance(instances, dict):
            instances = [instances]
        return any(instance["status"] == "UP" for instance in instances)

    def api(self, method, path, expected, body=None):
        status, result = request(method, GATEWAY + path, body, self.token)
        self.assertEqual(status, expected, f"{method} {path}")
        return result

    def purchase(self, product, quantity, expected_total, decision, final_order_status):
        product_path = f"{PRODUCTS}/{product}"
        available_before = self.api("GET", product_path, 200)["quantidadeDisponivel"]
        available_after_reservation = available_before - quantity
        order = self.api("POST", ORDERS, 201, {"itens": [{"produtoId": product, "quantidade": quantity}]})
        self.assertEqual(order["status"], "REALIZADO")
        self.assertEqual(self.api("GET", product_path, 200)["quantidadeDisponivel"], available_after_reservation)
        payment = self.api("POST", PAYMENTS, 201, {"pedidoId": order["id"], "formaPagamento": "PIX"})
        self.assertEqual(payment["status"], "PENDENTE")
        self.assertEqual(Decimal(str(payment["valor"])), expected_total, "Total do pagamento")
        order_path = f"{ORDERS}/{order['id']}"
        wait_for("pedido pendente", lambda: self.api("GET", order_path, 200)["status"] == "AGUARDANDO_CONFIRMAR_PAGAMENTO", self.processes)
        payment = self.api("PATCH", f"{PAYMENTS}/{payment['id']}/{decision}", 200)
        self.assertEqual(payment["status"], "APROVADO" if decision == "aprovar" else "RECUSADO")
        wait_for(final_order_status, lambda: self.api("GET", order_path, 200)["status"] == final_order_status, self.processes)
        expected_stock = available_after_reservation if decision == "aprovar" else available_before
        wait_for("saldo após a decisão", lambda: self.api("GET", product_path, 200)["quantidadeDisponivel"] == expected_stock, self.processes)
        return order

    def approval_email_id(self, order_id):
        status, inbox = request("GET", f"{MAILPIT}/messages")
        self.assertEqual(status, 200, "Consultar a caixa SMTP de teste")
        subject = f"Pagamento confirmado - Pedido #{order_id}"
        return next((message["ID"] for message in inbox["messages"] or [] if message["Subject"] == subject), None)

    def assert_approval_email(self, order, product_name):
        message_id = wait_for("e-mail de aprovação", lambda: self.approval_email_id(order["id"]), self.processes)
        status, message = request("GET", f"{MAILPIT}/message/{message_id}")
        self.assertEqual(status, 200, "Ler o e-mail de aprovação")
        self.assertEqual([recipient["Address"] for recipient in message["To"]], [MAIL_RECIPIENT])
        body = message["Text"]
        order_date = datetime.fromisoformat(order["dataCriacao"]).strftime("%d/%m/%Y às %H:%M:%S")
        self.assertIn(order_date, body)
        self.assertIn(f"Produto: {product_name}", body)
        self.assertIn("Quantidade: 2", body)
        self.assertRegex(body, r"Valor: R\$ 12[.,]50")
        self.assertRegex(body, r"Valor total do pedido: R\$ 25[.,]00")

    def test_login_purchase_and_stock(self):
        self.api("GET", ORDERS, 401)
        suffix = uuid4().hex
        credentials = {"email": f"ci-{suffix}@example.invalid", "password": "Ci-ficticio-123!"}
        self.api("POST", AUTH + "/register", 201, {"nome": "Pessoa de teste", **credentials})
        self.token = self.api("POST", AUTH + "/login", 200, credentials)["token"]
        self.assertEqual(len(self.token.split(".")), 3, "Login did not issue a JWT")
        product = self.api("POST", PRODUCTS, 201, {
            "nome": f"Caderno CI {suffix}", "descricao": "Dado fictício", "preco": 12.50, "quantidadeDisponivel": 3,
        })
        self.assertEqual(product["quantidadeDisponivel"], 3)
        self.purchase(product["id"], 1, Decimal("12.50"), "recusar", "CANCELADO")
        self.start("notificacoes-service", 0)
        wait_for("Notificações", lambda: self.registered("notificacoes-service"), self.processes)
        order = self.purchase(product["id"], 2, Decimal("25.00"), "aprovar", "CONFIRMADO")
        self.assert_approval_email(order, product["nome"])
        self.api("POST", ORDERS, 400, {"itens": [{"produtoId": product["id"], "quantidade": 3}]})
        self.assertEqual(self.api("GET", f"{PRODUCTS}/{product['id']}", 200)["quantidadeDisponivel"], 1)


if __name__ == "__main__":
    REPORT_DIR = Path(sys.argv[1]).resolve()
    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    result = unittest.TextTestRunner(verbosity=2).run(unittest.defaultTestLoader.loadTestsFromTestCase(PurchaseFlow))
    suite = xml.Element("testsuite", name="integration", tests=str(result.testsRun),
                        failures=str(len(result.failures)), errors=str(len(result.errors)))
    case = xml.SubElement(suite, "testcase", classname="PurchaseFlow", name="test_login_purchase_and_stock",
                          time=f"{time.monotonic() - started:.3f}")
    for kind, problems in (("failure", result.failures), ("error", result.errors)):
        for _, details in problems:
            xml.SubElement(case, kind).text = details
    xml.ElementTree(suite).write(REPORT_DIR / "junit.xml", encoding="utf-8", xml_declaration=True)
    sys.exit(0 if result.wasSuccessful() else 1)
