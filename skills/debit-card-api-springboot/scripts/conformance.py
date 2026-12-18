#!/usr/bin/env python3
"""Black-box conformance check of a running Debit Card Application API against spec v0.15.0.

Usage:
  conformance.py --base-url http://localhost:8080/v1 [--spec debit-card-application.openapi.json]
                 [--secret <HS256 secret>] [--client-id mobile-app] [--ttl-days 30] [--only NAME,...]

The server must run with test doubles that follow the contract in references/conformance-contract.md:
HS256 test tokens signed with --secret, claims sub / roles / client_id / acr / auth_time, and stubs whose
behaviour is picked by the customer id and laser code. Stdlib only; if `jsonschema` (4.18+) is installed,
every JSON body is also validated against the spec's schemas.

Prints one line per check (PASS / FAIL / WARN) and a summary. Exit code 1 if any check failed.
"""
import argparse
import base64
import datetime as dt
import hashlib
import hmac
import json
import pathlib
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

HERE = pathlib.Path(__file__).resolve().parent
DEFAULT_SPEC = HERE.parent / "assets" / "spec" / "debit-card-application.openapi.json"
PII_VALUES = ["1234567890", "1103700123458", "JT1234567890", "JT0000000000", "สมชาย", "ใจดี", "1990-05-17"]
DOPA_OK = {"citizenId": "1103700123458", "laserCode": "JT1234567890", "firstNameTh": "สมชาย",
           "lastNameTh": "ใจดี", "dateOfBirth": "1990-05-17"}
DOPA_MISMATCH = dict(DOPA_OK, laserCode="JT0000000000")


class Result:
    def __init__(self):
        self.passed = self.failed = self.warned = 0

    def check(self, ok, name, info=""):
        if ok:
            self.passed += 1
            print(f"PASS {name}")
        else:
            self.failed += 1
            print(f"FAIL {name}" + (f"  [{info}]" if info else ""))
        return ok

    def warn(self, name):
        self.warned += 1
        print(f"WARN {name}")


class Resp:
    def __init__(self, status, headers, body):
        self.status = status
        self.headers = {k.lower(): v for k, v in headers.items()}
        self.raw = body
        try:
            self.json = json.loads(body.decode("utf-8")) if body else None
        except (ValueError, UnicodeDecodeError):
            self.json = None

    def h(self, name):
        return self.headers.get(name.lower())

    def __repr__(self):
        return f"{self.status} {self.raw[:300]!r}"


class Api:
    def __init__(self, args, spec, res):
        self.base = args.base_url.rstrip("/")
        parsed = urllib.parse.urlsplit(self.base)
        self.origin = f"{parsed.scheme}://{parsed.netloc}"
        self.secret = args.secret.encode()
        self.client_id = args.client_id
        self.spec = spec
        self.res = res
        self.catalog = parse_catalog(spec)
        self.problem_base = None
        self.deprecation_seen = set()
        self.validator = make_validator(spec, res)

    # ---- tokens -------------------------------------------------------------
    def token(self, sub, roles=("CUSTOMER",), mfa=False, auth_age=0, client=None, sign_with=None):
        now = int(time.time())
        claims = {"sub": sub, "roles": list(roles), "client_id": client or self.client_id,
                  "iat": now, "exp": now + 900, "auth_time": now - auth_age}
        if mfa:
            claims["acr"] = "urn:bank:acr:mfa"
        enc = lambda o: base64.urlsafe_b64encode(json.dumps(o, separators=(",", ":")).encode()).rstrip(b"=")
        signing_input = enc({"alg": "HS256", "typ": "JWT"}) + b"." + enc(claims)
        sig = hmac.new(sign_with or self.secret, signing_input, hashlib.sha256).digest()
        return (signing_input + b"." + base64.urlsafe_b64encode(sig).rstrip(b"=")).decode()

    # ---- http -----------------------------------------------------------------
    def call(self, method, path, token=None, body=None, headers=None, raw_url=None):
        url = raw_url or (self.base + path)
        data = None
        hdrs = {"Accept": "application/json"}
        if token:
            hdrs["Authorization"] = "Bearer " + token
        if body is not None:
            data = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode("utf-8")
            hdrs["Content-Type"] = "application/json"
        hdrs.update(headers or {})
        req = urllib.request.Request(url, data=data, method=method, headers=hdrs)
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                resp = Resp(r.status, dict(r.headers), r.read())
        except urllib.error.HTTPError as e:
            resp = Resp(e.code, dict(e.headers), e.read())
        self.observe(resp, url)
        return resp

    def observe(self, r, url):
        """Checks that hold for every response, recorded once per kind of failure."""
        is_app = "/debit-card-applications" in url
        if is_app and r.h("cache-control") != "no-store":
            self.res.check(False, "every application response has Cache-Control: no-store", f"{url} -> {r.h('cache-control')}")
        if r.status >= 400 and r.status != 500:
            self.check_problem(r)
        if 200 <= r.status < 300:
            self.deprecation_seen.add(bool(r.h("deprecation")))
            if r.h("deprecation"):
                if not (re.fullmatch(r"@-?\d+", r.h("deprecation") or "") and r.h("sunset")
                        and 'rel="deprecation"' in (r.h("link") or "")):
                    self.res.check(False, "Deprecation/Sunset/Link headers well formed", str(r.headers))
            if r.json is not None and is_app and isinstance(r.json, dict) and "status" in r.json:
                self.validate(r.json, "DebitCardApplication", url)
                for v in PII_VALUES:
                    if v in r.raw.decode("utf-8", "replace"):
                        self.res.check(False, "no personal data value in any response", f"{v} in {url}")

    def check_problem(self, r):
        ct = (r.h("content-type") or "").split(";")[0].strip()
        b = r.json or {}
        slug = str(b.get("type", "")).rsplit("/", 1)[-1]
        ok = (ct == "application/problem+json" and b.get("status") == r.status and slug in self.catalog
              and self.catalog[slug][0] == r.status and b.get("title") == self.catalog[slug][1])
        if not ok:
            self.res.check(False, "problem response matches the catalog (content type, type, status, title)",
                           f"{r.status} {ct} {b}")
        if self.problem_base is None and "type" in b:
            self.problem_base = str(b["type"]).rsplit("/", 1)[0] + "/"
        elif "type" in b and not str(b["type"]).startswith(self.problem_base):
            self.res.check(False, "all problem types share one absolute base URI", str(b["type"]))
        if r.status == 401 and not (r.h("www-authenticate") or "").startswith("Bearer"):
            self.res.check(False, "every 401 has a Bearer WWW-Authenticate challenge", str(r.headers))
        self.validate(b, "Problem", "problem")

    def validate(self, instance, schema_name, where):
        if self.validator is None:
            return
        errors = list(self.validator(schema_name).iter_errors(instance))
        if errors:
            self.res.check(False, f"{schema_name} body matches the spec schema",
                           f"{where}: {errors[0].message} at {list(errors[0].absolute_path)}")

    # ---- helpers --------------------------------------------------------------
    @staticmethod
    def key():
        return '"' + str(uuid.uuid4()) + '"'

    def create(self, tok, product="DEBIT_STANDARD", account="1234567890", key=None):
        return self.call("POST", "/debit-card-applications", tok,
                         {"accountNumber": account, "cardProductCode": product},
                         {"Idempotency-Key": key or self.key()})

    def act(self, app_id, tok, action, data=None, etag=None, key=None, body=None, extra_headers=None):
        hdrs = {"Idempotency-Key": key or self.key()}
        if etag is not None:
            hdrs["If-Match"] = etag
        hdrs.update(extra_headers or {})
        payload = body if body is not None else ({"action": action} if data is None else {"action": action, "data": data})
        return self.call("POST", f"/debit-card-applications/{app_id}/actions", tok, payload, hdrs)

    def problem_type(self, r):
        return str((r.json or {}).get("type", "")).rsplit("/", 1)[-1]

    def pointers(self, r):
        return [e.get("pointer") for e in (r.json or {}).get("errors", [])]


def parse_catalog(spec):
    desc = spec["info"]["description"]
    sec = desc.split("## Problem types", 1)[1].split("\n## ", 1)[0]
    cat = {}
    for line in sec.splitlines():
        m = re.match(r"\s*\| `([a-z-]+)` \| (\d{3}) \| ([^|]+) \|", line)
        if m:
            cat[m.group(1)] = (int(m.group(2)), m.group(3).strip())
    return cat


def make_validator(spec, res):
    try:
        import jsonschema
        from referencing import Registry, Resource
        from referencing.jsonschema import DRAFT202012
    except ImportError:
        res.warn("jsonschema/referencing not installed: response bodies are not validated against the spec schemas"
                 " (pip install jsonschema)")
        return None
    registry = Registry().with_resource("urn:spec", Resource.from_contents(spec, default_specification=DRAFT202012))
    cache = {}

    def get(name):
        if name not in cache:
            cache[name] = jsonschema.Draft202012Validator(
                {"$ref": f"urn:spec#/components/schemas/{name}"}, registry=registry,
                format_checker=jsonschema.Draft202012Validator.FORMAT_CHECKER)
        return cache[name]
    return get


def parse_time(s):
    return dt.datetime.fromisoformat(s.replace("Z", "+00:00"))


def sub(kind="cust"):
    return f"{kind}-{uuid.uuid4().hex[:8]}"


# ============================================================================ scenarios
def s_auth(api, r):
    x = api.call("GET", f"/debit-card-applications/{uuid.uuid4()}")
    r.check(x.status == 401 and api.problem_type(x) == "unauthorized", "no token -> 401 unauthorized", x)
    r.check((x.h("www-authenticate") or "").startswith("Bearer"), "401 carries WWW-Authenticate: Bearer")
    bad = api.token(sub(), sign_with=b"wrong-secret-wrong-secret-wrong-secret!!")
    x = api.call("GET", f"/debit-card-applications/{uuid.uuid4()}", bad)
    r.check(x.status == 401 and 'error="invalid_token"' in (x.h("www-authenticate") or ""),
            "bad signature -> 401 with error=\"invalid_token\"", x.h("www-authenticate"))
    x = api.call("GET", f"/debit-card-applications/{uuid.uuid4()}", api.token(sub(), client="unknown-client"))
    r.check(x.status == 401 and 'invalid_token' in (x.h("www-authenticate") or ""),
            "token from an unknown OAuth client (no channel) -> 401 invalid_token", x)


def s_create(api, r):
    tok = api.token(sub())
    x = api.call("POST", "/debit-card-applications", tok, {"accountNumber": "1234567890", "cardProductCode": "DEBIT_STANDARD"})
    r.check(x.status == 400 and api.problem_type(x) == "idempotency-key-missing", "create without Idempotency-Key -> 400", x)
    x = api.create(tok, key=str(uuid.uuid4()))
    r.check(x.status == 400 and api.problem_type(x) == "invalid-idempotency-key", "unquoted Idempotency-Key -> 400 invalid-idempotency-key", x)
    x = api.call("POST", "/debit-card-applications", tok, {"accountNumber": "1234567890", "cardProductCode": "DEBIT_STANDARD", "extra": 1},
                 {"Idempotency-Key": api.key()})
    r.check(x.status == 400 and "/extra" in api.pointers(x), "unknown body field -> 400 with pointer /extra", x)
    x = api.create(tok, account="12345")
    r.check(x.status == 400 and "/accountNumber" in api.pointers(x), "bad account number -> 400 at /accountNumber", x)
    r.check("12345" not in x.raw.decode(), "error detail does not echo the account number")
    x = api.create(tok, account="0000000000")
    r.check(x.status == 400 and "/accountNumber" in api.pointers(x), "account not owned by caller -> 400 at /accountNumber", x)
    x = api.create(api.token(sub(), roles=("SUPPORT",)))
    r.check(x.status == 403 and api.problem_type(x) == "forbidden-action", "non-customer role -> 403 forbidden-action", x)

    key = api.key()
    x = api.create(tok, key=key)
    if not r.check(x.status == 201, "create -> 201", x):
        return
    b = x.json
    r.check(b["status"] == "DRAFT" and b["progress"] == {"completedSteps": 0, "totalSteps": 5}, "new application is DRAFT, progress 0/5")
    r.check(x.h("location", ) is not None and x.h("location").endswith("/debit-card-applications/" + b["id"]), "Location points to the application", x.h("location"))
    r.check(re.fullmatch(r'"[^"]+"', x.h("etag") or "") is not None, "create returns a strong ETag", x.h("etag"))
    r.check(b["accountNumberMasked"] == "******7890", "account number is masked as ******7890")
    r.check([a["action"] for a in b["allowedActions"]] == ["CHECK_RISK_LEVEL", "CANCEL"], "DRAFT allows CHECK_RISK_LEVEL then CANCEL")
    r.check(parse_time(b["expiresAt"]) - parse_time(b["createdAt"]) == dt.timedelta(days=api.ttl_days),
            f"expiresAt = createdAt + {api.ttl_days} days", (b.get("createdAt"), b.get("expiresAt")))
    r.check(all(a["href"] == f"{urllib.parse.urlsplit(api.base).path}/debit-card-applications/{b['id']}/actions" for a in b["allowedActions"]),
            "allowedActions[].href is the actions URI", b["allowedActions"][0]["href"])
    y = api.create(tok, key=key)
    r.check(y.status == 201 and y.json == b and y.h("idempotent-replayed") == "true", "create replay with same key -> same 201 + Idempotent-Replayed", y)
    y = api.create(tok, product="DEBIT_PLATINUM", key=key)
    r.check(y.status == 422 and api.problem_type(y) == "idempotency-key-reused", "same key, different create body -> 422", y)
    other = api.create(api.token(sub()), key=key)
    r.check(other.status == 201 and other.json["id"] != b["id"], "Idempotency-Key is scoped to the caller")


def new_app(api, who=None, product="DEBIT_STANDARD"):
    who = who or sub()
    tok = api.token(who)
    x = api.create(tok, product=product)
    assert x.status == 201, f"create failed: {x}"
    return who, tok, x.json, x.h("etag")


def s_read(api, r):
    who, tok, app, etag = new_app(api)
    x = api.call("GET", f"/debit-card-applications/{app['id']}", tok)
    r.check(x.status == 200 and x.h("etag") == etag and x.json == app, "GET returns the application and the same ETag", x)
    x = api.call("GET", f"/debit-card-applications/{app['id']}", api.token(sub()))
    r.check(x.status == 404 and api.problem_type(x) == "not-found", "another customer's application -> 404 (not 403)", x)
    x = api.call("GET", f"/debit-card-applications/{uuid.uuid4()}", tok)
    r.check(x.status == 404 and api.problem_type(x) == "not-found", "unknown id -> 404 not-found", x)
    x = api.call("GET", "/debit-card-applications/not-a-uuid", tok)
    r.check(x.status == 404 and api.problem_type(x) == "not-found", "non-UUID id -> 404 not-found", x)


def s_guards(api, r):
    who, tok, app, etag = new_app(api)
    aid = app["id"]
    mfa = api.token(who, mfa=True)
    x = api.act(aid, tok, "CHECK_RISK_LEVEL", {})
    r.check(x.status == 428 and api.problem_type(x) == "precondition-required", "no If-Match -> 428", x)
    x = api.act(aid, tok, "CHECK_RISK_LEVEL", {}, etag="W/" + etag)
    r.check(x.status == 412 and x.h("etag") == etag, "weak If-Match never matches -> 412 with current ETag", x)
    x = api.act(aid, tok, "CHECK_RISK_LEVEL", {}, etag='"999"')
    r.check(x.status == 412 and api.problem_type(x) == "precondition-failed", "stale If-Match -> 412 precondition-failed", x)
    x = api.act(aid, tok, "APPROVE", {}, etag=etag)
    r.check(x.status == 400 and api.problem_type(x) == "unknown-action", "unknown action -> 400 unknown-action", x)
    x = api.act(aid, tok, "CHECK_RISK_LEVEL", {"x": 1}, etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/x"], "field in data of an action without input -> 400 /data/x", x)
    x = api.act(aid, tok, None, etag=etag, body={"action": "CANCEL", "data": {}, "foo": 1})
    r.check(x.status == 400 and "/foo" in api.pointers(x), "unknown envelope member -> 400 /foo", x)
    x = api.act(aid, tok, "ACCEPT_MARKET_CONDUCT", {"documentId": "MC-DEBIT-STANDARD", "documentVersion": "2026.03",
                                                    "documentDigest": "0" * 64, "accepted": True, "citizenId": "1"}, etag=etag)
    r.check(x.status == 400 and "/data/citizenId" in api.pointers(x), "field of another action -> 400 /data/citizenId", x)
    x = api.act(aid, tok, "CHECK_RISK_LEVEL", {"x": 1}, etag=etag, extra_headers={"Idempotency-Key": ""})
    r.check(x.status == 400 and api.problem_type(x) == "invalid-payload", "check order: data (400) before Idempotency-Key", x)
    x = api.act(aid, mfa, "CONFIRM", {"termsAccepted": True}, etag=etag)
    r.check(x.status == 409 and api.problem_type(x) == "action-not-allowed" and x.json.get("currentStatus") == "DRAFT"
            and x.json.get("allowedActions") == ["CHECK_RISK_LEVEL", "CANCEL"],
            "skipping a step -> 409 with currentStatus and allowedActions", x)
    # step-up (RFC 9470)
    x = api.act(aid, tok, "CONFIRM", {"termsAccepted": True}, etag=etag)
    wa = x.h("www-authenticate") or ""
    r.check(x.status == 401 and api.problem_type(x) == "step-up-required", "CONFIRM without MFA -> 401 step-up-required", x)
    r.check('error="insufficient_user_authentication"' in wa and 'acr_values="urn:bank:acr:mfa"' in wa and "max_age=300" in wa,
            "step-up 401 carries the RFC 9470 challenge", wa)
    x = api.act(aid, api.token(who, mfa=True, auth_age=600), "VERIFY_DOPA", DOPA_OK, etag=etag)
    r.check(x.status == 401 and api.problem_type(x) == "step-up-required", "MFA login older than max_age -> 401 step-up-required", x)
    x = api.act(aid, tok, "NOPE", {}, etag=etag)
    r.check(x.status == 400, "check order: unknown action (400) before step-up", x)
    x = api.act(aid, api.token(who, roles=("SUPPORT",)), "CONFIRM", {"termsAccepted": True}, etag=etag)
    r.check(x.status == 401, "check order: step-up (401) before role (403)", x)
    x = api.act(aid, api.token(who, roles=("SUPPORT",), mfa=True), "CONFIRM", {"termsAccepted": True}, etag=etag)
    r.check(x.status == 403 and api.problem_type(x) == "forbidden-action", "role may not act -> 403 forbidden-action", x)
    x = api.act(aid, api.token(sub()), "CANCEL", {}, etag=etag)
    r.check(x.status == 404, "action on another customer's application -> 404", x)
    x = api.act(aid, tok, "CANCEL", {"reason": "x" * 501}, etag=etag)
    r.check(x.status == 400 and "/data/reason" in api.pointers(x), "cancel reason over 500 chars -> 400 /data/reason", x)


def go(api, r, aid, tok, action, data, etag, name, status=200, **kw):
    x = api.act(aid, tok, action, data, etag=etag, **kw)
    r.check(x.status == status, name, x)
    return x


def evidence_ok(step, who, key):
    ev = step.get("evidence", {})
    return ev.get("actor") == who and ev.get("requestId") == key.strip('"') and ev.get("channel")


def s_happy(api, r):
    who, tok, app, etag = new_app(api)
    aid = app["id"]
    mfa = api.token(who, mfa=True)
    k = api.key()
    x = go(api, r, aid, tok, "CHECK_RISK_LEVEL", None, etag, "CHECK_RISK_LEVEL without data (counts as {}) -> 200", key=k)
    b = x.json
    rc = b["steps"].get("riskCheck", {})
    r.check(b["status"] == "RISK_CHECKED" and rc.get("ruleSetVersion") and rc.get("checkedAt"), "risk check recorded with ruleSetVersion")
    r.check(evidence_ok(rc, who, k), "riskCheck evidence = token subject, channel, Idempotency-Key", rc.get("evidence"))
    r.check(x.h("etag") != etag, "ETag changes after a state change")
    etag = x.h("etag")
    first = b["allowedActions"][0]
    r.check(first["action"] == "ACCEPT_MARKET_CONDUCT" and "document" in first and b["allowedActions"][-1]["action"] == "CANCEL",
            "next step first with its document, CANCEL last")
    doc = first.get("document", {})
    d = api.call("GET", None, raw_url=api.origin + doc.get("href", "/missing"), token=tok)
    body_sha = hashlib.sha256(d.raw).hexdigest()
    r.check(d.status == 200 and (d.h("content-type") or "").startswith("text/html"), "document href -> 200 text/html", d.status)
    r.check(body_sha == doc.get("sha256"), "document bytes hash to allowedActions[].document.sha256")
    r.check(d.h("etag") == f'"{body_sha}"', "document ETag is the quoted hex SHA-256", d.h("etag"))
    r.check(d.h("repr-digest") == "sha-256=:" + base64.b64encode(hashlib.sha256(d.raw).digest()).decode() + ":",
            "document Repr-Digest (RFC 9530) matches the bytes", d.h("repr-digest"))
    r.check(d.h("cache-control") == "public, max-age=31536000, immutable", "document Cache-Control is public, max-age=31536000, immutable", d.h("cache-control"))
    d2 = api.call("GET", None, raw_url=api.origin + doc.get("href", "/missing"))
    r.check(d2.status == 401, "document without a token -> 401", d2.status)
    d3 = api.call("GET", None, raw_url=api.origin + doc.get("href", "/missing").rsplit("/", 1)[0] + "/1999.01", token=tok)
    r.check(d3.status == 404, "unknown document version -> 404", d3.status)
    mc = {"documentId": doc["id"], "documentVersion": doc["version"], "documentDigest": doc["sha256"], "accepted": True}
    x = api.act(aid, tok, "ACCEPT_MARKET_CONDUCT", dict(mc, documentDigest="f" * 64), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/documentDigest"], "wrong document digest -> 400 /data/documentDigest", x)
    x = api.act(aid, tok, "ACCEPT_MARKET_CONDUCT", dict(mc, accepted=False), etag=etag)
    r.check(x.status == 400 and "/data/accepted" in api.pointers(x), "accepted=false -> 400 /data/accepted", x)
    k = api.key()
    x = go(api, r, aid, tok, "ACCEPT_MARKET_CONDUCT", mc, etag, "ACCEPT_MARKET_CONDUCT -> 200", key=k)
    m = x.json["steps"].get("marketConduct", {})
    r.check(x.json["status"] == "MARKET_CONDUCT_ACCEPTED" and m.get("documentDigest") == doc["sha256"] and evidence_ok(m, who, k),
            "market conduct records document id, version, digest and evidence")
    etag = x.h("etag")
    pd = x.json["allowedActions"][0]["document"]
    pdpa = {"documentId": pd["id"], "documentVersion": pd["version"], "documentDigest": pd["sha256"],
            "purposes": [{"purposeCode": "CARD_ISSUANCE", "granted": True}, {"purposeCode": "MARKETING", "granted": False}]}
    x = api.act(aid, tok, "ACCEPT_PDPA_CONSENT", dict(pdpa, purposes=[{"purposeCode": "CARD_ISSUANCE", "granted": False}]), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/purposes"], "required purpose not granted -> 400 /data/purposes", x)
    x = api.act(aid, tok, "ACCEPT_PDPA_CONSENT", dict(pdpa, purposes=pdpa["purposes"] + [{"purposeCode": "MARKETING", "granted": True}]), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/purposes"], "purpose listed twice -> 400 /data/purposes", x)
    x = api.act(aid, tok, "ACCEPT_PDPA_CONSENT", dict(pdpa, purposes=[{"purposeCode": "SPAM", "granted": True}]), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/purposes/0/purposeCode"], "unknown purpose -> 400 /data/purposes/0/purposeCode", x)
    x = go(api, r, aid, tok, "ACCEPT_PDPA_CONSENT", pdpa, etag, "ACCEPT_PDPA_CONSENT -> 200")
    r.check(x.json["steps"].get("pdpaConsent", {}).get("purposes") == pdpa["purposes"], "PDPA purposes recorded as sent")
    etag = x.h("etag")
    nxt = x.json["allowedActions"][0]
    r.check(nxt["action"] == "VERIFY_DOPA" and nxt.get("stepUp") == {"acrValues": "urn:bank:acr:mfa", "maxAge": 300},
            "VERIFY_DOPA is advertised with its stepUp hint", nxt)
    x = api.act(aid, mfa, "VERIFY_DOPA", dict(DOPA_OK, citizenId="1103700123459"), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/citizenId"], "citizen id with a wrong check digit -> 400 /data/citizenId", x)
    r.check("1103700123459" not in x.raw.decode("utf-8", "replace"), "error does not echo the citizen id")
    x = api.act(aid, mfa, "VERIFY_DOPA", dict(DOPA_OK, dateOfBirth="1990-13-45"), etag=etag)
    r.check(x.status == 400 and api.pointers(x) == ["/data/dateOfBirth"] and "1990-13-45" not in x.raw.decode(),
            "bad date -> 400 /data/dateOfBirth without echoing the value", x)
    x = go(api, r, aid, mfa, "VERIFY_DOPA", DOPA_MISMATCH, etag, "DOPA mismatch is a business result -> 200")
    dp = x.json["steps"].get("dopa", {})
    r.check(x.json["status"] == "PDPA_CONSENT_ACCEPTED" and dp.get("result") == "NOT_MATCHED" and dp.get("attemptsRemaining") == 2,
            "mismatch keeps the status and uses one attempt", dp)
    r.check(x.h("etag") != etag, "a mismatch still changes the ETag")
    etag = x.h("etag")
    k = api.key()
    x = go(api, r, aid, mfa, "VERIFY_DOPA", DOPA_OK, etag, "VERIFY_DOPA with MFA -> 200", key=k)
    dp = x.json["steps"].get("dopa", {})
    r.check(x.json["status"] == "DOPA_VERIFIED" and dp.get("result") == "MATCHED" and dp.get("citizenIdMasked") == "x-xxxx-xxxxx-45-8",
            "DOPA verified; citizen id only masked (x-xxxx-xxxxx-45-8)", dp)
    replay = api.act(aid, mfa, "VERIFY_DOPA", DOPA_OK, etag=etag, key=k)
    r.check(replay.status == 200 and replay.raw == x.raw and replay.h("idempotent-replayed") == "true"
            and replay.h("etag") == x.h("etag"), "same key + same body -> identical replay with Idempotent-Replayed", replay)
    reordered = api.act(aid, mfa, None, etag=etag, key=k, body={"data": dict(reversed(list(DOPA_OK.items()))), "action": "VERIFY_DOPA"})
    r.check(reordered.status == 200 and reordered.h("idempotent-replayed") == "true", "key order does not change the fingerprint", reordered)
    x2 = api.act(aid, mfa, "VERIFY_DOPA", DOPA_MISMATCH, etag=etag, key=k)
    r.check(x2.status == 422 and api.problem_type(x2) == "idempotency-key-reused", "same key, different body -> 422", x2)
    etag = x.h("etag")
    k = api.key()
    x = go(api, r, aid, mfa, "CONFIRM", {"termsAccepted": True}, etag, "CONFIRM with MFA -> 200", key=k)
    b = x.json
    r.check(b["status"] == "CONFIRMED" and b["progress"] == {"completedSteps": 5, "totalSteps": 5} and b["allowedActions"] == []
            and "expiresAt" not in b and evidence_ok(b["steps"].get("confirmation", {}), who, k),
            "CONFIRMED: progress 5/5, no actions, no expiresAt, evidence recorded")
    x = api.act(aid, tok, "CANCEL", {}, etag=x.h("etag"))
    r.check(x.status == 409 and x.json.get("currentStatus") == "CONFIRMED" and x.json.get("allowedActions") == [],
            "action on a final application -> 409 with empty allowedActions", x)
    # 4xx is stored under the key: a retry with the same key replays it
    stale_key = api.key()
    a = api.act(aid, tok, "CANCEL", {}, etag='"1"', key=stale_key)
    bb = api.act(aid, tok, "CANCEL", {}, etag='"1"', key=stale_key)
    r.check(a.status == 412 and bb.status == 412 and bb.h("idempotent-replayed") == "true" and a.raw == bb.raw,
            "a final 4xx is stored and replayed under its key", bb)


def s_rejections(api, r):
    who, tok, app, etag = new_app(api, who=sub("cust-high"))
    x = go(api, r, app["id"], tok, "CHECK_RISK_LEVEL", {}, etag, "high-risk risk check -> 200")
    b = x.json
    r.check(b["status"] == "REJECTED" and b.get("rejection", {}).get("reasonCode") == "HIGH_RISK" and b["allowedActions"] == []
            and "expiresAt" not in b and b["progress"]["completedSteps"] == 1, "HIGH risk -> REJECTED / HIGH_RISK, final", b)

    who, tok, app, etag = new_app(api)
    aid = app["id"]
    mfa = api.token(who, mfa=True)
    etag = api.act(aid, tok, "CHECK_RISK_LEVEL", {}, etag=etag).h("etag")
    x = api.call("GET", f"/debit-card-applications/{aid}", tok)
    doc = x.json["allowedActions"][0]["document"]
    etag = api.act(aid, tok, "ACCEPT_MARKET_CONDUCT", {"documentId": doc["id"], "documentVersion": doc["version"],
                                                     "documentDigest": doc["sha256"], "accepted": True}, etag=etag).h("etag")
    x = api.call("GET", f"/debit-card-applications/{aid}", tok)
    doc = x.json["allowedActions"][0]["document"]
    etag = api.act(aid, tok, "ACCEPT_PDPA_CONSENT", {"documentId": doc["id"], "documentVersion": doc["version"],
                                                   "documentDigest": doc["sha256"],
                                                   "purposes": [{"purposeCode": "CARD_ISSUANCE", "granted": True}]}, etag=etag).h("etag")
    for i in range(3):
        x = api.act(aid, mfa, "VERIFY_DOPA", DOPA_MISMATCH, etag=etag)
        etag = x.h("etag")
    b = x.json or {}
    r.check(x.status == 200 and b.get("status") == "REJECTED" and b.get("rejection", {}).get("reasonCode") == "DOPA_ATTEMPTS_EXCEEDED"
            and b["steps"]["dopa"]["attemptsRemaining"] == 0, "third DOPA mismatch -> REJECTED / DOPA_ATTEMPTS_EXCEEDED", x)


def s_dependency(api, r):
    who, tok, app, etag = new_app(api, who=sub("cust-flaky"))
    k = api.key()
    t0 = time.time()
    x = api.act(app["id"], tok, "CHECK_RISK_LEVEL", {}, etag=etag, key=k)
    took = time.time() - t0
    r.check(x.status == 503 and api.problem_type(x) == "dependency-unavailable", "risk engine too slow -> 503 dependency-unavailable", x)
    r.check(re.fullmatch(r"[1-9]\d*", x.h("retry-after") or "") is not None, "503 has Retry-After in seconds", x.h("retry-after"))
    r.check(took < 8.5, "server answers within its 8 s budget", f"{took:.1f}s")
    g = api.call("GET", f"/debit-card-applications/{app['id']}", tok)
    r.check(g.json["status"] == "DRAFT" and g.h("etag") == etag, "after 503 nothing changed (status and ETag)")
    y = api.act(app["id"], tok, "CHECK_RISK_LEVEL", {}, etag=etag, key=k)
    r.check(y.status == 200 and y.h("idempotent-replayed") is None, "503 is not stored: same key runs again -> 200", y)


def s_in_progress(api, r):
    who, tok, app, etag = new_app(api, who=sub("cust-lag"))
    k = api.key()
    out = {}
    t = threading.Thread(target=lambda: out.setdefault("a", api.act(app["id"], tok, "CHECK_RISK_LEVEL", {}, etag=etag, key=k)))
    t.start()
    time.sleep(0.5)
    x = api.act(app["id"], tok, "CHECK_RISK_LEVEL", {}, etag=etag, key=k)
    t.join()
    r.check(x.status == 409 and api.problem_type(x) == "idempotency-request-in-progress", "same key while the first call runs -> 409 in-progress", x)
    r.check(out["a"].status == 200, "the first call completes", out["a"])
    y = api.act(app["id"], tok, "CHECK_RISK_LEVEL", {}, etag=etag, key=k)
    r.check(y.status == 200 and y.h("idempotent-replayed") == "true", "after it completes, the same key replays", y)


def s_cancel(api, r):
    who, tok, app, etag = new_app(api)
    x = go(api, r, app["id"], tok, "CANCEL", {"reason": "Changed my mind"}, etag, "CANCEL from DRAFT -> 200")
    r.check(x.json["status"] == "CANCELLED" and x.json["allowedActions"] == [] and "expiresAt" not in x.json, "CANCELLED is final")
    x = go(api, r, app["id"], tok, "CANCEL", {}, '*', "If-Match: * matches, then status check -> 409", status=409)


SCENARIOS = [("auth", s_auth), ("create", s_create), ("read", s_read), ("guards", s_guards), ("happy", s_happy),
             ("rejections", s_rejections), ("dependency", s_dependency), ("in_progress", s_in_progress), ("cancel", s_cancel)]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--base-url", default="http://localhost:8080/v1")
    ap.add_argument("--spec", default=str(DEFAULT_SPEC))
    ap.add_argument("--secret", default="conformance-secret-0123456789abcdef-0123456789")
    ap.add_argument("--client-id", default="mobile-app")
    ap.add_argument("--ttl-days", type=int, default=30)
    ap.add_argument("--only", default="")
    args = ap.parse_args()
    spec_path = pathlib.Path(args.spec)
    if spec_path.suffix in (".yaml", ".yml"):
        import yaml  # only needed for a YAML spec
        spec = yaml.safe_load(spec_path.read_text(encoding="utf-8"))
    else:
        spec = json.loads(spec_path.read_text(encoding="utf-8"))
    res = Result()
    api = Api(args, spec, res)
    api.ttl_days = args.ttl_days
    only = {s for s in args.only.split(",") if s}
    for name, fn in SCENARIOS:
        if only and name not in only:
            continue
        print(f"--- {name}")
        try:
            fn(api, res)
        except Exception as e:  # a crash in one scenario must not hide the others
            res.check(False, f"scenario {name} ran to the end", f"{type(e).__name__}: {e}")
    print("--- global")
    if len(api.deprecation_seen) > 1:
        res.check(False, "Deprecation headers are on every 2xx or on none")
    elif True in api.deprecation_seen:
        res.check(True, "Deprecation/Sunset/Link present on every 2xx (deprecation enabled)")
    else:
        res.warn("no 2xx carried Deprecation: run with deprecation enabled to test the header format")
    print(f"\n{res.passed} passed, {res.failed} failed, {res.warned} warnings")
    print("CONFORMANCE OK" if res.failed == 0 else "CONFORMANCE FAILED")
    return 1 if res.failed else 0


if __name__ == "__main__":
    sys.exit(main())
