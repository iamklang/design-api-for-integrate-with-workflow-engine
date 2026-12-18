#!/usr/bin/env python3
"""Validate debit-card-application.openapi.yaml.

Usage: python3 validate_spec.py debit-card-application.openapi.yaml
Needs: pip install pyyaml openapi-spec-validator jsonschema
Checks: OpenAPI 3.1 structure; every example against its JSON Schema 2020-12 schema; negative payloads;
and rules from RFC 9110 / 9457 / 6585 / 6750 and the Idempotency-Key draft-09. Prints ALL OK and STANDARDS OK on success.
"""
import sys, yaml, json, copy
from openapi_spec_validator import validate
from jsonschema import Draft202012Validator, FormatChecker
from referencing import Registry, Resource
spec = yaml.safe_load(open(sys.argv[1]))
validate(spec); print("OpenAPI 3.1 structure: valid")
# citizen id check digit
cid = "1103700123458"
s = sum(int(cid[i]) * (13 - i) for i in range(12)); print("citizenId check digit ok:", (11 - s % 11) % 10 == int(cid[12]))
reg = Registry().with_resource("spec", Resource.from_contents(spec, default_specification=__import__("referencing.jsonschema").jsonschema.DRAFT202012))
def check(schema, value, label, expect=True):
    v = Draft202012Validator({"$ref": "spec" + schema["$ref"]} if "$ref" in schema else schema, registry=reg, format_checker=FormatChecker())
    errs = list(v.iter_errors(value))
    ok = (not errs) == expect
    print(("OK  " if ok else "BAD ") + label + ("" if ok else f" -> {[e.message for e in errs][:3]}"))
    return ok
def ex(e):
    return spec["components"]["examples"][e["$ref"].split("/")[-1]]["value"] if "$ref" in e else e["value"]
allok = True
for path, item in spec["paths"].items():
    for m, op in item.items():
        if m == "parameters": continue
        rb = op.get("requestBody", {}).get("content", {}).get("application/json")
        if rb:
            for n, e in rb.get("examples", {}).items(): allok &= check(rb["schema"], ex(e), f"{m.upper()} {path} request {n}")
        for code, r in op["responses"].items():
            if "$ref" in r: continue
            c = r.get("content", {}).get("application/json")
            if c:
                for n, e in c.get("examples", {}).items(): allok &= check(c["schema"], ex(e), f"{m.upper()} {path} {code} {n}")
for n, r in spec["components"]["responses"].items():
    c = r["content"]["application/problem+json"]
    exs = c.get("examples", {}) or {"example": {"value": c.get("example")}}
    for k, e in exs.items(): allok &= check(c["schema"], e["value"], f"response {n} {k}")
# negative cases: strictness
A = {"$ref": "#/components/schemas/ActionRequest"}
neg = [
 ({"action": "ACCEPT_MARKET_CONDUCT", "data": {"documentId": "MC-X", "documentVersion": "1", "documentDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "accepted": True, "citizenId": "1"}}, "field of another action rejected"),
 ({"action": "ACCEPT_MARKET_CONDUCT", "data": {"documentId": "MC-X", "documentVersion": "1", "documentDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "accepted": False}}, "accepted=false rejected"),
 ({"action": "VERIFY_DOPA", "data": {"citizenId": "123", "laserCode": "JT1234567890", "firstNameTh": "a", "lastNameTh": "b", "dateOfBirth": "1990-01-01"}}, "short citizenId rejected"),
 ({"action": "APPROVE", "data": {}}, "unknown action rejected"),
 ({"action": "CHECK_RISK_LEVEL", "data": {"x": 1}}, "risk check with data rejected"),
 ({"action": "ACCEPT_PDPA_CONSENT", "data": {"consentVersion": "1", "documentDigest": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "purposes": []}}, "old field name consentVersion rejected"),
 ({"action": "ACCEPT_MARKET_CONDUCT", "data": {"documentId": "MC-X", "documentVersion": "1", "accepted": True}}, "market conduct without documentDigest rejected"),
 ({"action": "ACCEPT_PDPA_CONSENT", "data": {"documentId": "PDPA-NOTICE", "documentVersion": "1", "documentDigest": "ABC", "purposes": [{"purposeCode": "MARKETING", "granted": False}]}}, "PDPA with malformed digest rejected"),
]
for v, label in neg: allok &= check(A, v, "negative: " + label, expect=False)
allok &= check(A, {"action": "CANCEL"}, "CANCEL without data accepted")
print("ALL OK" if allok else "SOME FAILED")

# ---- standards checks ----
import re
std_ok = True
def std(ok, label):
    global std_ok
    std_ok &= ok
    print(("OK  " if ok else "BAD ") + "std: " + label)
comp = spec["components"]
def resolve(n):
    while isinstance(n, dict) and "$ref" in n:
        cur = spec
        for p in n["$ref"].lstrip("#/").split("/"): cur = cur[p]
        n = cur
    return n
# every 401 carries WWW-Authenticate (RFC 9110 15.5.2)
for path, item in spec["paths"].items():
    for m, op in item.items():
        if m == "parameters": continue
        for code, r in op["responses"].items():
            r = resolve(r)
            if code == "401": std("WWW-Authenticate" in r.get("headers", {}), f"{m.upper()} {path} 401 has WWW-Authenticate")
            if code == "412": std("ETag" in r.get("headers", {}), f"{m.upper()} {path} 412 returns current ETag")
            c = r.get("content", {}).get("application/problem+json")
            if c:
                exs = list(c.get("examples", {}).values()) or [{"value": c.get("example")}]
                for e in exs:
                    std(e["value"]["status"] == int(code), f"{m.upper()} {path} {code} problem status matches HTTP ({e['value']['type'].rsplit('/',1)[-1]})")
        # state-changing ops require Idempotency-Key
        if m == "post":
            names = [resolve(p)["name"] for p in item.get("parameters", []) + op.get("parameters", [])]
            std("Idempotency-Key" in names, f"POST {path} requires Idempotency-Key")
            if path.endswith("/actions"):
                std("If-Match" in names and {"412","428"} <= set(op["responses"]), f"POST {path} If-Match with 412/428")
            std({"400","409","422"} <= set(op["responses"]), f"POST {path} documents draft-09 400/409/422")
# parameter and header examples match their schemas
for kind in ("parameters", "headers"):
    for n, p in comp[kind].items():
        if "example" in p:
            ok = check(p["schema"], p["example"], f"{kind} {n} example matches schema")
            std(ok, f"{kind} {n} example valid")
# Idempotency-Key is a Structured Field String (RFC 9651 / draft 2.1): quoted
std(resolve({"$ref": "#/components/parameters/IdempotencyKey"})["example"].startswith('"'), "Idempotency-Key example is a quoted sf-string")
# problem extension member names: >= 3 chars, start with letter (RFC 9457 4)
for k in comp["schemas"]["Problem"]["properties"]:
    if k not in ("type","title","status","detail","instance"):
        std(bool(re.fullmatch(r"[A-Za-z][A-Za-z0-9_]{2,}", k)), f"problem extension name '{k}' follows RFC 9457 §4")
# discriminator: property required in every oneOf member (OAS 3.1 Composition)
ar = comp["schemas"]["ActionRequest"]
for r in ar["oneOf"]:
    std("action" in resolve(r).get("required", []), f"discriminator 'action' required in {r['$ref'].rsplit('/',1)[-1]}")
std(set(ar["discriminator"]["mapping"].values()) == {r["$ref"] for r in ar["oneOf"]}, "discriminator mapping covers exactly the oneOf members")
std(set(ar["discriminator"]["mapping"]) == set(comp["schemas"]["ActionName"]["enum"]), "discriminator keys == ActionName enum")
# no deprecated Schema 'example' keyword (OAS 3.1)
def walk(n, path="$"):
    if isinstance(n, dict):
        if "schema" in n and isinstance(n["schema"], dict) and "example" in n["schema"]: yield path
        for k, v in n.items(): yield from walk(v, f"{path}.{k}")
    elif isinstance(n, list):
        for i, v in enumerate(n): yield from walk(v, f"{path}[{i}]")
bad = list(walk(spec)); std(not bad, f"no deprecated schema.example ({bad[:3]})")
for sn, s in comp["schemas"].items():
    std("example" not in s, f"schema {sn} uses examples, not example")
# every problem type used is unique per meaning
types = {}
for rn, r in comp["responses"].items():
    c = r["content"]["application/problem+json"]
    for e in (list(c.get("examples", {}).values()) or [{"value": c.get("example")}]):
        types.setdefault(e["value"]["type"], set()).add(e["value"]["status"])
std(all(len(v) == 1 for v in types.values()), f"each problem type has one status ({len(types)} types)")
# traceability: every acceptance step stores digest + server-side evidence
sr = comp["schemas"]["StepResults"]["properties"]
for step in ("marketConduct", "pdpaConsent"):
    std({"documentDigest", "evidence"} <= set(sr[step]["required"]), f"{step} result keeps documentDigest and evidence")
for step, spec_ in sr.items():
    req_ = set(spec_.get("required", []))
    std("evidence" in req_, f"steps.{step} requires server-recorded evidence")
    std(any(f.endswith("At") for f in req_), f"steps.{step} requires its own timestamp")
std(set(comp["schemas"]["StepEvidence"]["required"]) == {"channel", "actor", "requestId"}, "StepEvidence records channel, actor and requestId")
std("ruleSetVersion" in sr["riskCheck"]["required"], "risk result records the rule set version")
for en, e in comp["examples"].items():
    v = e["value"]
    if isinstance(v, dict) and "steps" in v:
        for step, res in v["steps"].items():
            std(bool(res.get("evidence", {}).get("requestId")), f"example {en} steps.{step} carries evidence.requestId")
# ergonomics: document steps advertise the document; progress matches status
PROG = {"DRAFT": 0, "RISK_CHECKED": 1, "MARKET_CONDUCT_ACCEPTED": 2, "PDPA_CONSENT_ACCEPTED": 3,
        "DOPA_VERIFIED": 4, "CONFIRMED": 5}
req_digests = {}
for e in comp["examples"].values():
    v = e["value"]
    if isinstance(v, dict) and v.get("action") in ("ACCEPT_MARKET_CONDUCT", "ACCEPT_PDPA_CONSENT"):
        req_digests[v["action"]] = v["data"]["documentDigest"]
for path, item in spec["paths"].items():
    for op in item.values():
        rb = op.get("requestBody") if isinstance(op, dict) else None
        if rb:
            for e in rb["content"]["application/json"].get("examples", {}).values():
                v = resolve(e)["value"]
                if v.get("action") in ("ACCEPT_MARKET_CONDUCT", "ACCEPT_PDPA_CONSENT"):
                    req_digests[v["action"]] = v["data"]["documentDigest"]
for en, e in comp["examples"].items():
    v = e["value"]
    if not (isinstance(v, dict) and "allowedActions" in v):
        continue
    if v["status"] in PROG:
        std(v["progress"]["completedSteps"] == PROG[v["status"]], f"example {en} progress matches status")
    for a in v["allowedActions"]:
        if a["action"] in ("ACCEPT_MARKET_CONDUCT", "ACCEPT_PDPA_CONSENT"):
            std("document" in a, f"example {en} {a['action']} advertises its document")
            if a["action"] in req_digests:
                std(a["document"]["sha256"] == req_digests[a["action"]], f"example {en} {a['action']} digest matches request example")
# PII: x-pii fields are writeOnly, never echoed, data responses are no-store
pii_names, pii_values = set(), set()
def find_pii(n):
    if isinstance(n, dict):
        for k, v in n.get("properties", {}).items():
            if isinstance(v, dict) and v.get("x-pii"):
                pii_names.add(k)
                std(v.get("writeOnly") is True, f"PII field {k} is writeOnly")
        for v in n.values(): find_pii(v)
    elif isinstance(n, list):
        for v in n: find_pii(v)
find_pii(comp["schemas"])
std(len(pii_names) >= 6, f"PII fields marked ({sorted(pii_names)})")
def collect(n, out):
    if isinstance(n, dict):
        for k, v in n.items():
            if k in pii_names and isinstance(v, str): out.add(v)
            collect(v, out)
    elif isinstance(n, list):
        for v in n: collect(v, out)
collect(spec["paths"], pii_values)
def strings(n):
    if isinstance(n, dict):
        for v in n.values(): yield from strings(v)
    elif isinstance(n, list):
        for v in n: yield from strings(v)
    elif isinstance(n, str): yield n
for en, e in comp["examples"].items():
    v = e["value"]
    if isinstance(v, dict) and "allowedActions" in v:
        leaked = [x for x in strings(v) if any(pv in x for pv in pii_values)]
        std(not leaked, f"response example {en} echoes no PII value")
for path, item in spec["paths"].items():
    for m, op in item.items():
        if m == "parameters": continue
        for code, r in op["responses"].items():
            r = resolve(r)
            if code.startswith("2") and "application/json" in r.get("content", {}):
                std("Cache-Control" in r.get("headers", {}), f"{m.upper()} {path} {code} sends Cache-Control: no-store")
# resilience: actions document 503 with Retry-After; retry rules stated
du = resolve(spec["paths"]["/debit-card-applications/{applicationId}/actions"]["post"]["responses"].get("503", {}))
std("Retry-After" in du.get("headers", {}), "actions 503 sends Retry-After")
std("not stored" in du.get("description", ""), "503 states it is not stored under the Idempotency-Key")
d = spec["info"]["description"]
for phrase in ("## Retries and external checks", "Time budget", "not** counted", "Retry policy for clients"):
    std(phrase in d, f"retry rule present: {phrase.strip('#* ')}")
# evolvability: every enum a client reads in a response is extensible (except HTTP method)
seen_r = set()
def enums_in(n, path):
    if isinstance(n, dict):
        if "$ref" in n:
            name = n["$ref"].rsplit("/", 1)[-1]
            if name in seen_r: return
            seen_r.add(name); enums_in(comp["schemas"][name], name); return
        if "enum" in n and path != "AllowedAction.properties.method":
            std(n.get("x-extensible-enum") is True, f"response enum {path} is x-extensible-enum")
        for k, v in n.items(): enums_in(v, f"{path}.{k}")
    elif isinstance(n, list):
        for v in n: enums_in(v, path)
for root in ("DebitCardApplication", "Problem"):
    enums_in({"$ref": f"#/components/schemas/{root}"}, root)
std("const" not in comp["schemas"]["Progress"]["properties"]["totalSteps"], "progress.totalSteps can grow")
std("## Compatibility and versioning" in spec["info"]["description"], "compatibility policy stated")
# consistency: one naming scheme
DOC = {"documentId", "documentVersion", "documentDigest"}
sch = comp["schemas"]
for a in ("AcceptMarketConductAction", "AcceptPdpaConsentAction"):
    std(DOC <= set(sch[a]["properties"]["data"]["required"]), f"{a} uses documentId/documentVersion/documentDigest")
for st in ("marketConduct", "pdpaConsent"):
    std(DOC <= set(sch["StepResults"]["properties"][st]["required"]), f"steps.{st} uses the same document field names")
MAP = {"CHECK_RISK_LEVEL": ("RISK_CHECKED", "riskCheck"), "ACCEPT_MARKET_CONDUCT": ("MARKET_CONDUCT_ACCEPTED", "marketConduct"),
       "ACCEPT_PDPA_CONSENT": ("PDPA_CONSENT_ACCEPTED", "pdpaConsent"), "VERIFY_DOPA": ("DOPA_VERIFIED", "dopa"),
       "CONFIRM": ("CONFIRMED", "confirmation"), "CANCEL": ("CANCELLED", None)}
std(set(MAP) == set(sch["ActionName"]["enum"]), "every action has a documented status mapping")
for act, (status, step) in MAP.items():
    std(status in sch["ApplicationStatus"]["enum"], f"{act} -> status {status} exists")
    if step: std(step in sch["StepResults"]["properties"], f"{act} -> steps.{step} exists")
std(all(re.fullmatch(r"https://api\.example\.com/problems/[a-z0-9]+(-[a-z0-9]+)*", t) for t in types), "problem types are kebab-case under /problems/")
def ts(n, path="$"):
    if isinstance(n, dict):
        for k, v in n.get("properties", {}).items():
            if isinstance(v, dict) and v.get("format") == "date-time":
                std(k.endswith("At"), f"timestamp {path}.{k} ends with At")
        for k, v in n.items(): ts(v, f"{path}.{k}" if k != "properties" else path)
    elif isinstance(n, list):
        for v in n: ts(v, path)
ts(sch, "schemas")
# executable flows (Arazzo) stay in step with the spec
import os
az_path = os.path.join(os.path.dirname(os.path.abspath(sys.argv[1])), "debit-card-application.arazzo.yaml")
std(os.path.exists(az_path), "Arazzo flows file present")
if os.path.exists(az_path):
    az = yaml.safe_load(open(az_path, encoding="utf-8"))
    std(str(az.get("arazzo", "")).startswith("1.0"), "Arazzo version 1.0.x")
    ops = {op["operationId"]: (path, m, op) for path, item in spec["paths"].items() for m, op in item.items() if m != "parameters"}
    for wf in az["workflows"]:
        ids = [st["stepId"] for st in wf["steps"]]
        std(len(ids) == len(set(ids)), f"{wf['workflowId']}: stepIds unique")
        for st in wf["steps"]:
            tag = f"{wf['workflowId']}.{st['stepId']}"
            std(st["operationId"] in ops, f"{tag}: operationId exists")
            path, m, op = ops[st["operationId"]]
            sent = {x["name"] for x in st.get("parameters", [])}
            req = {resolve(x)["name"] for x in spec["paths"][path].get("parameters", []) + op.get("parameters", []) if resolve(x).get("required")}
            std(req <= sent, f"{tag}: sends every required parameter")
            for x in st.get("parameters", []):
                if x["name"] == "Idempotency-Key":
                    std(x["value"].startswith('"') and x["value"].endswith('"'), f"{tag}: Idempotency-Key is quoted")
            codes = [c["condition"].split("==")[1].strip() for c in st.get("successCriteria", []) if c["condition"].startswith("$statusCode")]
            for code in codes:
                std(code in op["responses"], f"{tag}: expected status {code} is documented")
            body = st.get("requestBody", {}).get("payload", {})
            if "action" in body:
                schema = comp["schemas"][ar["discriminator"]["mapping"][body["action"]].rsplit("/", 1)[-1]]
                need = set(schema["properties"]["data"].get("required", []))
                std(need <= set(body.get("data", {})), f"{tag}: payload has every required data field")
                std(set(body.get("data", {})) <= set(schema["properties"]["data"].get("properties", {})), f"{tag}: payload has no unknown data field")
                for c in st.get("successCriteria", []):
                    if c["condition"].startswith("$response.body#/status") and code == "200" and body["action"] in MAP:
                        std(c["condition"].endswith(f"'{MAP[body['action']][0]}'"), f"{tag}: expects status {MAP[body['action']][0]}")
    happy = [st["requestBody"]["payload"].get("action") for st in az["workflows"][0]["steps"] if "action" in st["requestBody"]["payload"]]
    std(happy == [a for a in MAP if a != "CANCEL"], "happy path covers every step in order")
# resilience: no stuck states - every non-final application expires; final ones offer nothing
FINAL = {"CONFIRMED", "REJECTED", "CANCELLED", "EXPIRED"}
std(FINAL <= set(comp["schemas"]["ApplicationStatus"]["enum"]), "final statuses include EXPIRED")
from datetime import datetime
for en, e in comp["examples"].items():
    v = e["value"]
    if not (isinstance(v, dict) and "allowedActions" in v): continue
    if v["status"] in FINAL:
        std(v["allowedActions"] == [], f"example {en} (final) offers no actions")
        std("expiresAt" not in v, f"example {en} (final) has no expiresAt")
    else:
        std("expiresAt" in v, f"example {en} (open) has expiresAt")
        if "expiresAt" in v:
            ex_, up_ = (datetime.fromisoformat(v[k].replace("Z", "+00:00")) for k in ("expiresAt", "updatedAt"))
            std(ex_ > up_, f"example {en} expiresAt is after updatedAt")
            std(any(a["action"] == "CANCEL" for a in v["allowedActions"]), f"example {en} (open) can always be cancelled")
std("No application is left half-way" in spec["info"]["description"], "expiry rule stated")
# ergonomics: every advertised document resolves to an operation in this spec
import base64
doc_op = spec["paths"].get("/documents/{documentId}/{documentVersion}", {}).get("get")
std(doc_op is not None, "document endpoint defined")
if doc_op:
    h = doc_op["responses"]["200"]["headers"]
    std("Repr-Digest" in h, "document response carries Repr-Digest (RFC 9530)")
    hexd = h["ETag"]["example"].strip('"')
    std(h["Repr-Digest"]["example"] == "sha-256=:" + base64.b64encode(bytes.fromhex(hexd)).decode() + ":", "Repr-Digest example equals the hex digest in ETag")
    for en, e in comp["examples"].items():
        v = e["value"]
        if isinstance(v, dict) and "allowedActions" in v:
            for a in v["allowedActions"]:
                d = a.get("document")
                if d:
                    std(d["href"] == f"/v1/documents/{d['id']}/{d['version']}", f"example {en} document href matches the document endpoint")
# evolvability: deprecation signals are declared where clients can read them
from email.utils import parsedate_to_datetime
from datetime import timezone
for path, item in spec["paths"].items():
    for m, op in item.items():
        if m == "parameters": continue
        for code, r in op["responses"].items():
            if code.startswith("2"):
                hs = resolve(r).get("headers", {})
                std({"Deprecation", "Sunset", "Link"} <= set(hs), f"{m.upper()} {path} {code} declares Deprecation, Sunset and Link")
hd = comp["headers"]
dep = hd["Deprecation"]["example"]; sun = hd["Sunset"]["example"]
std(bool(re.fullmatch(r"@-?[0-9]+", dep)), "Deprecation example is a Structured Field Date (RFC 9745)")
dep_t = datetime.fromtimestamp(int(dep[1:]), tz=timezone.utc); sun_t = parsedate_to_datetime(sun)
std((sun_t - dep_t).days >= 365, f"Sunset is at least 12 months after Deprecation ({dep_t.date()} -> {sun_t.date()})")
std('rel="deprecation"' in hd["DeprecationLink"]["example"], "Link uses rel=deprecation")
std(dep in spec["info"]["description"] and sun in spec["info"]["description"], "policy text shows the same header values")
std("enumUnknownDefaultCase" in spec["info"]["description"], "generator setting for unknown enum values documented")
# security: step-up (RFC 9470) for sensitive actions
SENSITIVE = {"VERIFY_DOPA", "CONFIRM"}
for en, e in comp["examples"].items():
    v = e["value"]
    if isinstance(v, dict) and "allowedActions" in v:
        for a in v["allowedActions"]:
            std(("stepUp" in a) == (a["action"] in SENSITIVE), f"example {en} {a['action']} stepUp hint {'present' if a['action'] in SENSITIVE else 'absent'}")
ua = comp["responses"]["Unauthorized"]
std("stepUpRequired" in ua["content"]["application/problem+json"]["examples"], "401 documents step-up-required")
std("insufficient_user_authentication" in comp["headers"]["WWWAuthenticate"]["description"], "WWW-Authenticate documents the RFC 9470 challenge")
std("step-up (401)" in spec["info"]["description"], "check order includes step-up")
# standards: every problem type is defined in the catalog (RFC 9457 §4) with the same status
cat = {}
sec = spec["info"]["description"].split("## Problem types", 1)[1].split("\n    ## ", 1)[0]
for line in sec.splitlines():
    m = re.match(r"\s*\| `([a-z-]+)` \| (\d{3}) \| ([^|]+) \|", line)
    if m: cat[m.group(1)] = (int(m.group(2)), m.group(3).strip())
used = {}
def find_types(n):
    if isinstance(n, dict):
        if isinstance(n.get("type"), str) and "/problems/" in n["type"] and "status" in n:
            used.setdefault(n["type"].rsplit("/", 1)[-1], set()).add(n["status"])
        for v in n.values(): find_types(v)
    elif isinstance(n, list):
        for v in n: find_types(v)
find_types(spec)
for t, sts in sorted(used.items()):
    std(t in cat, f"problem type {t} is in the catalog")
    if t in cat: std(sts == {cat[t][0]}, f"problem type {t} status matches catalog ({cat[t][0]})")
std(set(cat) <= set(used), f"catalog has no unused types ({sorted(set(cat) - set(used))})")
print("STANDARDS OK" if std_ok else "STANDARDS FAILED")
