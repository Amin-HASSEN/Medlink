"""Exercise the development deployment with synthetic data through the API Gateway."""
import base64
from datetime import datetime, timedelta, timezone
import json
from pathlib import Path
import re
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen
from uuid import uuid4

ROOT = Path(__file__).resolve().parents[2]
CONFIG = dict(
    line.split("=", 1) for line in (ROOT / ".env").read_text(encoding="utf-8").splitlines()
    if line and not line.startswith("#") and "=" in line
)
ORIGIN = CONFIG.get("PUBLIC_ORIGIN") or "http://localhost:5173"
API = "http://127.0.0.1:8080"
MAIL = "http://127.0.0.1:8025"
RABBIT = "http://127.0.0.1:15672"
PASSWORD = "MediLink-demo-passphrase-2026"
QUEUE = "medilink.notifications.appointments"
DEAD = "medilink.notifications.dead"
NS = uuid4().hex[:12]
BASIC = base64.b64encode(
    (CONFIG["RABBITMQ_USER"] + ":" + CONFIG["RABBITMQ_PASSWORD"]).encode()
).decode()


def http(base, path, method="GET", data=None, headers=None, expected=200):
    outgoing = {"Content-Type": "application/json", "Origin": ORIGIN, **(headers or {})}
    request = Request(base + path, json.dumps(data).encode() if data is not None else None, outgoing, method=method)
    try:
        response = urlopen(request, timeout=15)
    except HTTPError as exc:
        if exc.code != expected:
            correlation = exc.headers.get("X-Correlation-ID", "indisponible")
            raise RuntimeError(f"{method} {path} → {exc.code}, attendu {expected}, corrélation {correlation}") from None
        return None
    with response:
        if response.status != expected:
            raise RuntimeError(f"{method} {path} → {response.status}, attendu {expected}")
        body = response.read()
        return json.loads(body) if body else None


def api(path, method="GET", data=None, token=None, headers=None, expected=200):
    headers = headers or {}
    if token:
        headers = {**headers, "Authorization": "Bearer " + token}
    return http(API, "/api" + path, method, data, headers, expected)


def rabbit(path, method="GET", data=None):
    return http(RABBIT, "/api/" + path, method, data, {"Authorization": "Basic " + BASIC})


def wait(description, condition, seconds=45):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        try:
            result = condition()
            if result:
                return result
        except URLError:
            pass
        time.sleep(0.5)
    raise RuntimeError("Délai dépassé : " + description)


def compose(*args, capture=False):
    return subprocess.run(["docker", "compose", *args], cwd=ROOT, check=True,
                          capture_output=capture, encoding="utf-8" if capture else None).stdout


def activation(email):
    def find():
        messages = http(MAIL, "/api/v1/messages").get("messages", [])
        for message in messages:
            addresses = [item.get("Address", "") for item in (message.get("To") or [])]
            if email not in addresses:
                continue
            content = http(MAIL, "/api/v1/message/" + message["ID"])
            match = re.search(r"/activation#([A-Za-z0-9_-]{43})", content.get("Text") or "")
            if match:
                return match.group(1)
        return None

    token = wait("courrier d’activation", find)
    api("/auth/activation", "POST", {"token": token}, expected=204)


def signup(email, name, doctor=False):
    fields = {"email": email, "name": name, "password": PASSWORD}
    if doctor:
        fields["professionalNumber"] = "DEMO-" + NS
    api("/auth/" + ("doctor-requests" if doctor else "register"), "POST", fields, expected=202)
    activation(email)


def login(email, password):
    session = api("/auth/login", "POST", {"email": email, "password": password})
    return session["accessToken"], session["account"]["id"]


def iso(value):
    return value.isoformat().replace("+00:00", "Z")


def book(doctor_id, slot_id, patient_token):
    body = {"doctorId": doctor_id, "slotId": slot_id}
    headers = {"Idempotency-Key": str(uuid4())}
    item = api("/appointments", "POST", body, patient_token, headers, 201)
    replay = api("/appointments", "POST", body, patient_token, headers, 201)
    assert replay["id"] == item["id"], "Même réservation attendue au second appel"
    return item


def notifications(token, appointment_id, kind="BOOKED"):
    return [item for item in api("/notifications", token=token)
            if item["appointmentId"] == appointment_id and item["kind"] == kind]


def queued(queue):
    return rabbit("queues/%2F/" + quote(queue, safe=""))["messages_ready"]


def publish(payload, version=1):
    event_id = str(uuid4())
    message = {
        "eventId": event_id,
        "type": "AppointmentBooked",
        "version": version,
        "occurredAt": iso(datetime.now(timezone.utc)),
        "correlationId": "demo-" + NS,
        "payload": payload,
    }
    request = {
        "properties": {"delivery_mode": 2, "content_type": "application/json", "message_id": event_id},
        "routing_key": "appointment.booked", "payload": json.dumps(message), "payload_encoding": "string",
    }
    return event_id, request


def main():
    wait("santé Gateway", lambda: http(API, "/actuator/health")["status"] == "UP", 60)
    admin, _ = login(CONFIG["BOOTSTRAP_ADMIN_EMAIL"], CONFIG["BOOTSTRAP_ADMIN_PASSWORD"])
    doctor_email = f"medecin-{NS}@medilink.test"
    patient_email = f"patient-{NS}@medilink.test"
    signup(doctor_email, "Dr Démonstration " + NS, doctor=True)
    signup(patient_email, "Patient Démonstration " + NS)
    api("/auth/login", "POST", {"email": doctor_email, "password": PASSWORD}, expected=401)
    account = next(user for user in api("/auth/admin/users", token=admin) if user["email"] == doctor_email)
    api("/auth/admin/users/" + account["id"] + "/status", "PATCH", {"status": "ACTIVE"}, admin)
    doctor, doctor_id = login(doctor_email, PASSWORD)
    patient, patient_id = login(patient_email, PASSWORD)
    api("/auth/admin/users", token=patient, expected=403)
    specialty_id = api("/doctors/specialties")[0]["id"]
    api("/doctors/me/profile", "PUT", {"name": "Dr Démonstration " + NS, "specialtyId": specialty_id,
        "clinic": "Clinique de démonstration", "city": "Ville test", "bio": "Compte fictif.", "listed": True}, doctor)

    begins = datetime.now(timezone.utc).replace(microsecond=0) + timedelta(days=2)
    slots = []
    for index in range(6):
        start = begins + timedelta(hours=index)
        slot = api("/doctors/me/availability", "POST",
                   {"startsAt": iso(start), "endsAt": iso(start + timedelta(minutes=30))}, doctor, expected=201)
        slots.append(slot["id"])

    first = book(doctor_id, slots[0], patient)
    wait("notification issue de AppointmentBooked", lambda: notifications(patient, first["id"]))
    print("1. Réservation persistée et notification reçue via RabbitMQ.", flush=True)

    api("/appointments/" + first["id"] + "/status", "PATCH", {"status": "CONFIRMED"}, doctor)
    wait("notification de confirmation", lambda: notifications(patient, first["id"], "CONFIRMED"))
    records = "/records/patients/" + patient_id
    api(records, token=doctor, expected=403)
    api("/consents/" + doctor_id, "PUT", {"expiresAt": iso(begins + timedelta(days=5))}, patient)
    written = api(records, "POST", {"kind": "CONSULTATION_REPORT", "title": "Compte rendu de démonstration",
                                   "text": "Donnée fictive"}, doctor, expected=201)
    assert api(records + "/" + written["entry"]["id"], token=patient)["text"] == "Donnée fictive"
    imported = api(records + "/hospital-import", "POST", token=doctor, expected=201)
    assert imported["text"].startswith("LOCAL-")
    api("/consents/" + doctor_id, "DELETE", token=patient, expected=204)
    api(records, token=doctor, expected=403)
    assert any(audit["patientId"] == patient_id and not audit["succeeded"]
               for audit in api("/records/admin/audit", token=admin))
    print("   Approbation, consentement, journal et adaptation SOAP vérifiés.", flush=True)

    wait("file prête", lambda: queued(QUEUE) == 0)
    compose("stop", "notification-service")
    try:
        extra = [book(doctor_id, slot_id, patient) for slot_id in slots[1:]]
        wait("cinq messages sans consommateur", lambda: queued(QUEUE) == 5)
    finally:
        compose("start", "--wait", "notification-service")
    wait("consommation du retard", lambda: all(notifications(patient, item["id"]) for item in extra), seconds=70)
    wait("file des notifications vide", lambda: queued(QUEUE) == 0)
    print("2. Cinq événements mis en file pendant l’arrêt, puis consommés au redémarrage.", flush=True)

    before = queued(DEAD)
    invalid, request = publish({"controlledFailure": True})
    assert rabbit("exchanges/%2F/medilink.events/publish", "POST", request)["routed"]
    wait("message en file morte", lambda: queued(DEAD) == before + 1)
    log = compose("logs", "--no-color", "notification-service", capture=True)
    lines = [line for line in log.splitlines() if "Rejected invalid appointment event " + invalid in line]
    assert len(lines) == 3, f"Trois tentatives attendues, trouvé {len(lines)}"
    print("3. Trois tentatives vérifiées dans les journaux, puis mise en file morte.", flush=True)

    synthetic = str(uuid4())
    _, request = publish({"appointmentId": synthetic, "doctorId": doctor_id, "patientId": patient_id, "startsAt": iso(begins)})
    assert rabbit("exchanges/%2F/medilink.events/publish", "POST", request)["routed"]
    assert rabbit("exchanges/%2F/medilink.events/publish", "POST", request)["routed"]
    wait("notification de l’événement répété", lambda: notifications(patient, synthetic))
    wait("acquittement des deux livraisons", lambda: rabbit("queues/%2F/" + quote(QUEUE, safe=""))["messages"] == 0)
    assert len(notifications(patient, synthetic)) == 1
    print("4. Deux livraisons du même eventId, une seule notification par destinataire.", flush=True)


if __name__ == "__main__":
    main()
