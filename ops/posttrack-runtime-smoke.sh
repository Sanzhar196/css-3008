#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
smoke_dir="$(mktemp -d)"
smoke_project="posttrack-smoke-$(openssl rand -hex 8)"
export POSTTRACK_DB_PASSWORD="$(openssl rand -hex 32)"
export POSTTRACK_TEST_DB_PASSWORD="$(openssl rand -hex 32)"
export POSTTRACK_RUNTIME_DB_PASSWORD="$(openssl rand -hex 32)"
export POSTTRACK_MIGRATION_DB_PASSWORD="$(openssl rand -hex 32)"
export POSTTRACK_JWT_SECRET="$(openssl rand -hex 32)"
export POSTTRACK_ADMIN_EMAIL="admin@example.com"
export POSTTRACK_ADMIN_PASSWORD="Pt!7$(openssl rand -hex 24)"

cat > "$smoke_dir/compose.yaml" <<YAML
services:
  app:
    image: ${smoke_project}:local
    ports: !override
      - target: 8082
        host_ip: 127.0.0.1
  migrate:
    image: ${smoke_project}:local
  db:
    ports: !reset []
YAML

compose=(docker compose --env-file /dev/null -p "$smoke_project"
    -f compose.posttrack.yaml -f "$smoke_dir/compose.yaml")
cleanup() {
    "${compose[@]}" --profile app down --volumes --remove-orphans
    rm -f "$smoke_dir/compose.yaml"
    rmdir "$smoke_dir"
}
trap cleanup EXIT

"${compose[@]}" build app
"${compose[@]}" up -d --wait --wait-timeout 90 app

identity="$(PGPASSWORD="$POSTTRACK_RUNTIME_DB_PASSWORD" "${compose[@]}" exec -T -e PGPASSWORD db \
    psql -X -A -t -h 127.0.0.1 -U posttrack_runtime -d posttrack -v ON_ERROR_STOP=1 -c "
        SELECT current_database(), current_user, rolsuper,
               has_schema_privilege(current_user, 'public', 'CREATE'),
               has_table_privilege(current_user, 'public.parcels', 'DELETE'),
               has_table_privilege(current_user, 'public.flyway_schema_history', 'UPDATE')
        FROM pg_roles WHERE rolname = current_user;
    ")"
printf 'Database and runtime privileges: %s\n' "$identity"
[[ "$identity" == 'posttrack|posttrack_runtime|f|f|f|f' ]]

export POSTTRACK_SMOKE_URL="http://$("${compose[@]}" port app 8082)"
python3 - <<'PY'
import json
import os
import secrets
import subprocess
from urllib.error import HTTPError
from urllib.request import Request, urlopen

base_url = os.environ["POSTTRACK_SMOKE_URL"]


def call(method, path, expected=200, token=None, body=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = None if body is None else json.dumps(body).encode()
    try:
        response = urlopen(Request(base_url + path, data, headers, method=method), timeout=10)
    except HTTPError as error:
        response = error
    with response:
        print(f"{method} {path}: {response.status}", flush=True)
        if response.status != expected:
            raise AssertionError(f"Expected HTTP {expected}, got {response.status}")
        return json.load(response)


def login(email, password):
    return call("POST", "/api/v1/auth/login", body={"email": email, "password": password})["accessToken"]


def account(role):
    password = "Pt!7" + secrets.token_hex(24)
    return {"firstName": "Smoke", "lastName": role, "email": f"{role.lower()}@example.com",
            "phone": "+77000000000", "password": password, "confirmPassword": password}


assert call("GET", "/actuator/health")["status"] == "UP"
admin = login(os.environ["POSTTRACK_ADMIN_EMAIL"], os.environ["POSTTRACK_ADMIN_PASSWORD"])
operator_account = account("Operator")
client_account = account("Client")
other_account = account("Other")
call("POST", "/api/v1/admin/operators", 201, admin, operator_account)
call("POST", "/api/v1/auth/register", 201, body=client_account)
call("POST", "/api/v1/auth/register", 201, body=other_account)
operator = login(operator_account["email"], operator_account["password"])
client = login(client_account["email"], client_account["password"])
other = login(other_account["email"], other_account["password"])
warehouse, pickup = [
    call("POST", "/api/v1/facilities", 201, admin,
         {"code": code, "type": kind, "name": code, "city": "Smoke", "address": "Test address"})["id"]
    for code, kind in [("SMOKE-WH", "WAREHOUSE"), ("SMOKE-PU", "PICKUP_POINT")]
]

parcel = call("POST", "/api/v1/parcels", 201, client,
              {"marketplace": "Smoke", "externalTrackingNumber": "SMOKE-TRACKING"})
path = f"/api/v1/parcels/{parcel['id']}"
foreign = call("POST", "/api/v1/parcels", 201, other,
               {"marketplace": "Smoke", "externalTrackingNumber": "FOREIGN-TRACKING"})
assert call("GET", path, 401)["code"] == "UNAUTHENTICATED"
assert call("PUT", path + "/status", 403, client, {"status": "CANCELLED"})["code"] == "FORBIDDEN"
assert call("GET", f"/api/v1/parcels/{foreign['id']}", 404, client)["code"] == "NOT_FOUND"
assert call("GET", "/api/v1/parcels?status=REGISTERED&trackingNumber=FOREIGN-TRACKING", token=client) == []
assert call("GET", f"/api/v1/parcels?trackingNumber={foreign['trackingNumber']}", token=client) == []
page = call("GET", "/api/v1/parcels?page=0&size=1&status=REGISTERED", token=client)
assert [item["id"] for item in page] == [parcel["id"]]
assert call("GET", "/api/v1/parcels/summary", token=client) == {"total": 1, "active": 1, "delivered": 0}
call("PUT", path + "/details", token=operator, body={"weightKg": 1.5, "destinationPickupPointId": pickup})
steps = [("AT_WAREHOUSE", warehouse), ("IN_TRANSIT", None), ("CUSTOMS", None),
         ("AT_DESTINATION", pickup), ("READY_FOR_PICKUP", None), ("DELIVERED", None)]
for status, facility in steps:
    updated = call("PUT", path + "/status", token=operator, body={"status": status, "facilityId": facility})
    assert updated["status"] == status

before = call("GET", path, token=client)
error = call("PUT", path + "/details", 409, operator, {"weightKg": 5})
assert error["code"] == "INVALID_TRANSITION"
assert call("GET", path, token=client) == before
history = call("GET", path + "/history", token=client)
assert [entry["toStatus"] for entry in history] == ["REGISTERED"] + [status for status, _ in steps]
assert call("GET", "/api/v1/notifications/unread-count", token=client)["unreadCount"] == len(history)
assert call("GET", "/api/v1/parcels/summary", token=client) == {"total": 1, "active": 0, "delivered": 1}
assert call("GET", "/api/v1/parcels/summary", token=other) == {"total": 1, "active": 1, "delivered": 0}
print("Runtime smoke test passed: full delivery, immutable closed details, history and notifications.")

if os.getenv("POSTTRACK_RUN_BROWSER_TESTS") == "1":
    # A full page and one additional row exercise the real list pagination.
    for index in range(21):
        call("POST", "/api/v1/parcels", 201, client,
             {"marketplace": "Smoke", "externalTrackingNumber": f"BROWSER-TRACKING-{index}"})
    browser_env = {
        **os.environ,
        "POSTTRACK_BROWSER_PARCEL_ID": foreign["id"],
        "POSTTRACK_BROWSER_WAREHOUSE_ID": warehouse,
        "POSTTRACK_BROWSER_ADMIN_EMAIL": os.environ["POSTTRACK_ADMIN_EMAIL"],
        "POSTTRACK_BROWSER_ADMIN_PASSWORD": os.environ["POSTTRACK_ADMIN_PASSWORD"],
    }
    for role, seed in [("CLIENT", client_account), ("OTHER", other_account), ("OPERATOR", operator_account)]:
        browser_env[f"POSTTRACK_BROWSER_{role}_EMAIL"] = seed["email"]
        browser_env[f"POSTTRACK_BROWSER_{role}_PASSWORD"] = seed["password"]
    subprocess.run(["node", "src/test/browser/navigation.mjs"], env=browser_env, check=True)
PY
