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
 ({"action": "ACCEPT_MARKET_CONDUCT", "data": {"disclosureId": "x", "disclosureVersion": "1", "accepted": True, "citizenId": "1"}}, "field of another action rejected"),
 ({"action": "ACCEPT_MARKET_CONDUCT", "data": {"disclosureId": "x", "disclosureVersion": "1", "accepted": False}}, "accepted=false rejected"),
 ({"action": "VERIFY_DOPA", "data": {"citizenId": "123", "laserCode": "JT1234567890", "firstNameTh": "a", "lastNameTh": "b", "dateOfBirth": "1990-01-01"}}, "short citizenId rejected"),
 ({"action": "APPROVE", "data": {}}, "unknown action rejected"),
 ({"action": "CHECK_RISK_LEVEL", "data": {"x": 1}}, "risk check with data rejected"),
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
print("STANDARDS OK" if std_ok else "STANDARDS FAILED")
