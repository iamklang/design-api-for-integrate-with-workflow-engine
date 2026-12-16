#!/usr/bin/env python3
"""Grade one run directory: grade.py <run-dir> <case-name>. Writes <run-dir>/grading.json."""
import json, pathlib, re, subprocess, sys, shutil

run, case = pathlib.Path(sys.argv[1]), sys.argv[2]
proj = run / "outputs" / "project"
checker = pathlib.Path("/Users/klang/Git/springboot-poc/skills/springboot-workflow-action-api/scripts/check_invariants.py")
meta = json.loads((run.parent / "eval_metadata.json").read_text())
texts = meta["assertions"]


def src(sub, exts=(".java",)):
    base = proj / sub
    return "\n".join(p.read_text(errors="replace") for p in base.rglob("*") if p.is_file() and p.suffix in exts) if base.exists() else ""


main, test = src("src/main"), src("src/test")
res = src("src/main/resources", (".yaml", ".yml", ".properties")) + src("src/test/resources", (".yaml", ".yml", ".properties"))
pom = (proj / "pom.xml").read_text() if (proj / "pom.xml").exists() else ""
out = []


def add(i, ok, ev):
    out.append({"text": texts[i], "passed": bool(ok), "evidence": ev})


# 1 mvn test
if pom:
    r = subprocess.run(["mvn", "-o", "-q", "test"], cwd=proj, capture_output=True, text=True, timeout=900)
    # Read the per-class lines from surefire XML (one file per class, @Nested classes included).
    total = 0
    fails = 0
    for rep in (proj / "target" / "surefire-reports").glob("TEST-*.xml") if (proj / "target").exists() else []:
        head = rep.read_text(errors="replace")[:2000]
        m = re.search(r'<testsuite[^>]*?tests="(\d+)"', head)
        f = re.search(r'<testsuite[^>]*?failures="(\d+)"', head)
        e = re.search(r'<testsuite[^>]*?errors="(\d+)"', head)
        if m:
            total += int(m.group(1)); fails += int(f.group(1) if f else 0) + int(e.group(1) if e else 0)
    add(0, r.returncode == 0 and total > 0, f"exit={r.returncode}, tests={total}, failures+errors={fails}")
    shutil.rmtree(proj / "target", ignore_errors=True)
else:
    add(0, False, "no pom.xml")
# 2 checker
r = subprocess.run([sys.executable, "-I", str(checker), str(proj)], capture_output=True, text=True)
summary = r.stdout.strip().splitlines()[-1] if r.stdout.strip() else r.stderr[-200:]
fails = [l for l in r.stdout.splitlines() if l.startswith("FAIL")]
add(1, r.returncode == 0, summary + ("; " + " | ".join(f[:90] for f in fails) if fails else ""))
# 3 single endpoint
m = re.findall(r'@PostMapping\(\s*(?:value\s*=\s*|path\s*=\s*)?"([^"]*actions[^"]*)"', main)
add(2, bool(m), f"POST mappings with 'actions': {m}")
# 4 strict binding
strict = re.search(r"FAIL_ON_UNKNOWN_PROPERTIES", main) or re.search(r"fail-on-unknown-properties\s*[:=]\s*true", res) or re.search(r"ignoreUnknown\s*=\s*false", main)
add(3, bool(strict), "FAIL_ON_UNKNOWN_PROPERTIES / ignoreUnknown=false found" if strict else "no strict binding configuration found")
# 5 428/412
ok5 = re.search(r"PRECONDITION_REQUIRED|\b428\b", main) and re.search(r"PRECONDITION_FAILED|\b412\b", main) and "If-Match" in main
t5 = bool(re.search(r"\b428\b|isPreconditionRequired", test)) and bool(re.search(r"\b412\b|isPreconditionFailed", test))
add(4, ok5 and t5, f"main maps 428/412: {bool(ok5)}, tests assert both: {t5}")
# 6 idempotency
ok6 = "Idempotency-Key" in main and re.search(r"UNPROCESSABLE_(CONTENT|ENTITY)|\b422\b", main)
t6 = bool(re.search(r"\b422\b|isUnprocessable", test)) and bool(re.search(r"[Rr]eplay|same.*key|Idempotent", test))
add(5, ok6 and t6, f"main handles key+422: {bool(ok6)}, tests cover 422 and replay: {t6}")
# 7 allowedActions
aa = re.compile(r"(allowed|available)_?[Aa]ctions")
add(6, bool(aa.search(main)) and bool(aa.search(test)), f"allowed/availableActions in main: {bool(aa.search(main))}, in tests: {bool(aa.search(test))}")
# 8 problem type
add(7, "ProblemDetail" in main and "setType(" in main, f"ProblemDetail: {'ProblemDetail' in main}, setType: {'setType(' in main}")
if case == "merchant-onboarding-with-camunda":
    files = {p: p.read_text(errors="replace") for p in (proj / "src/main").rglob("*.java")} if proj.exists() else {}
    eng = [p.name for p, t in files.items() if re.search(r"\bCamundaClient\b", t)]
    tx = [n for n in eng if "@Transactional" in files[[p for p in files if p.name == n][0]]]
    listener = bool(re.search(r"@ApplicationModuleListener|@TransactionalEventListener", main))
    add(8, bool(eng) and not tx and listener, f"CamundaClient in {eng}, in @Transactional classes {tx}, after-commit listener {listener}")
    nobroker = bool(re.search(r"camunda\.client\.enabled\s*[=:]\s*false", test + res)) or bool(re.search(r"@MockitoBean\s+\w*(Workflow|Camunda|Port)", test))
    add(9, nobroker, f"client disabled or port mocked in tests: {nobroker}")
    d13 = bool(re.search(r"\\\\d\{13\}|\[0-9\]\{13\}|length\s*=\s*13|min\s*=\s*13,\s*max\s*=\s*13", main))
    add(10, d13, f"13-digit rule found: {d13}")
else:
    eng = bool(re.search(r"camunda|zeebe", pom, re.I))
    add(8, not eng, f"engine dependency in pom: {eng}")
    rule = bool(re.search(r"approvedAmount.{0,80}(compareTo|>|exceed)|(compareTo|exceed).{0,80}approvedAmount", main, re.S))
    trule = bool(re.search(r"approvedAmount", test)) and bool(re.search(r"exceed|greater|more|> ?amount|over", test, re.I))
    add(9, rule and trule, f"rule in main: {rule}, covered in tests: {trule}")
    lost = bool(re.search(r"\b412\b|isPreconditionFailed|OptimisticLock", test))
    add(10, lost, f"stale/concurrent update asserted in tests: {lost}")

passed = sum(e["passed"] for e in out)
grading = {"expectations": out, "summary": {"passed": passed, "failed": len(out) - passed, "total": len(out), "pass_rate": round(passed / len(out), 3)}}
(run / "grading.json").write_text(json.dumps(grading, ensure_ascii=False, indent=2))
print(json.dumps(grading["summary"]), *[f"{'✔' if e['passed'] else '✘'} {e['text'][:60]} — {e['evidence']}" for e in out], sep="\n")
