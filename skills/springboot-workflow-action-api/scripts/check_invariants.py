#!/usr/bin/env python3
"""Static check of a Spring Boot project against the Option B workflow-action invariants.

Usage: check_invariants.py <project-root>
Prints one line per check (PASS / WARN / FAIL) and exits 1 if any FAIL.
It greps source text, so it can miss unusual code shapes: treat a WARN as "look", not as proof.
"""
import pathlib
import re
import sys


def strip_comments(src: str) -> str:
    """Remove // and /* */ comments from Java/Kotlin source, keeping string and char literals intact,
    so a word in a comment (e.g. "do not add @Validated here") is not mistaken for code."""
    out, i, n = [], 0, len(src)
    while i < n:
        c = src[i]
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j]); i = j
        elif c in "\"'":
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            out.append(src[i:j + 1]); i = j + 1
        elif src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j < 0 else j
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2)
            seg = src[i:n if j < 0 else j + 2]
            out.append("\n" * seg.count("\n")); i = n if j < 0 else j + 2
        else:
            out.append(c); i += 1
    return "".join(out)


def read_all(root: pathlib.Path, sub: str, exts=(".java", ".kt")):
    files = {}
    base = root / sub
    if base.is_dir():
        for p in base.rglob("*"):
            if p.suffix in exts and p.is_file():
                text = p.read_text(encoding="utf-8", errors="replace")
                files[p] = strip_comments(text) if p.suffix in (".java", ".kt") else text
    return files


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    root = pathlib.Path(sys.argv[1]).resolve()
    main_src = read_all(root, "src/main")
    test_src = read_all(root, "src/test")
    resources = read_all(root, "src/main/resources", (".yaml", ".yml", ".properties"))
    build = ""
    for name in ("pom.xml", "build.gradle", "build.gradle.kts"):
        if (root / name).exists():
            build += (root / name).read_text(encoding="utf-8", errors="replace")
    if not main_src:
        print(f"FAIL no Java/Kotlin sources under {root}/src/main")
        return 1

    all_main = "\n".join(main_src.values())
    all_test = "\n".join(test_src.values())
    all_res = "\n".join(resources.values())
    results = []

    def check(level_if_bad, name, ok, why):
        results.append(("PASS" if ok else level_if_bad, name, why))

    # 1. No class-level @Validated on controllers
    offenders = []
    for path, text in main_src.items():
        if re.search(r"@(Rest)?Controller\b", text):
            head = text.split(" class ", 1)[0] if " class " in text else text
            if re.search(r"@Validated\b", head):
                offenders.append(path.name)
    check("FAIL", "no class-level @Validated on controllers", not offenders,
          "class-level @Validated routes header constraints through AOP -> ConstraintViolationException instead of 400"
          + (f" (found in {', '.join(offenders)})" if offenders else ""))

    # 2. Strict binding for action data
    strict_local = re.search(r"enable\(\s*DeserializationFeature\.FAIL_ON_UNKNOWN_PROPERTIES|FAIL_ON_UNKNOWN_PROPERTIES\s*,\s*true", all_main)
    strict_global = re.search(r"fail-on-unknown-properties\s*[:=]\s*true", all_res)
    check("FAIL", "strict binding of action data (FAIL_ON_UNKNOWN_PROPERTIES)", bool(strict_local or strict_global),
          "Jackson 3 ignores unknown fields by default; a field meant for another action would vanish silently")
    if strict_global and not strict_local:
        results.append(("WARN", "strictness is global", "spring.jackson.deserialization.fail-on-unknown-properties=true affects every endpoint; prefer a strict copy used only for action data"))

    # 3. Flush before building the response
    check("FAIL", "saveAndFlush/flush before ETag", bool(re.search(r"saveAndFlush\(|\.flush\(\)", all_main)),
          "without a flush the @Version (ETag) in the response lags the database")

    # 4. Optimistic locking
    check("FAIL", "@Version on the aggregate", "@Version" in all_main, "ETag and lost-update protection come from @Version")
    check("WARN", "OptimisticLockingFailureException mapped", "OptimisticLockingFailureException" in all_main,
          "a lost race at flush should map to 412, not 500")

    # 5. Conditional request handling
    check("FAIL", "If-Match read and 428/412 mapped",
          "If-Match" in all_main and re.search(r"PRECONDITION_REQUIRED|\b428\b", all_main) and re.search(r"PRECONDITION_FAILED|\b412\b", all_main),
          "missing If-Match -> 428, mismatch -> 412")
    check("WARN", "If-Match uses strong comparison (W/ never matches)", bool(re.search(r"W/|weak", all_main + all_test, re.I)),
          "RFC 9110: If-Match MUST use strong comparison; reject weak tags and add a test that W/\"n\" does not match")

    # 6. Idempotency
    check("FAIL", "Idempotency-Key read and 422 mapped",
          "Idempotency-Key" in all_main and re.search(r"UNPROCESSABLE_(CONTENT|ENTITY)|\b422\b", all_main),
          "same key + different payload -> 422")
    check("WARN", "fingerprint is key-order independent", bool(re.search(r"WRITE_PROPERTIES_SORTED|ORDER_MAP_ENTRIES_BY_KEYS|TreeMap", all_main)),
          "hash the whole body with sorted keys so a reordered retry counts as the same request")

    # 7. Problem details with a type
    check("FAIL", "ProblemDetail with stable type", "ProblemDetail" in all_main and "setType(" in all_main,
          "clients switch on the RFC 9457 type URI, not on detail text")
    check("WARN", "errors[] with JSON Pointer", '"pointer"' in all_main or "pointer" in all_main,
          "validation errors should point at /data/... fields")

    # 8. Workflow engine only after commit
    engine_files = [p for p, t in main_src.items() if re.search(r"\b(CamundaClient|ZeebeClient)\b", t)]
    if engine_files:
        tx_engine = [p.name for p in engine_files if "@Transactional" in main_src[p]]
        check("FAIL", "engine client not used inside @Transactional classes", not tx_engine,
              "call the engine after commit via an outbox listener" + (f" (found in {', '.join(tx_engine)})" if tx_engine else ""))
        check("FAIL", "after-commit listener present",
              bool(re.search(r"@ApplicationModuleListener|@TransactionalEventListener", all_main)),
              "use Spring Modulith @ApplicationModuleListener (outbox) to reach the engine")
        check("WARN", "adapter can be disabled in tests", "camunda.client.enabled" in all_main + all_test,
              "@ConditionalOnProperty(camunda.client.enabled) + camunda.client.enabled=false lets tests start without a broker")
    else:
        results.append(("PASS", "no workflow engine client", "engine checks skipped"))

    # 9. Jackson generation for Boot 4
    if re.search(r"spring-boot-starter-parent</artifactId>\s*<version>4\.|org\.springframework\.boot['\"]?\s*version\s*['\"]4\.", build):
        j2 = [p.name for p, t in main_src.items() if re.search(r"import com\.fasterxml\.jackson\.(databind|core)\.", t)]
        check("WARN", "Jackson 3 APIs on Boot 4", not j2,
              "Boot 4 defaults to Jackson 3 (tools.jackson.*); Jackson 2 support is deprecated" + (f" (Jackson 2 imports in {', '.join(j2)})" if j2 else ""))

    # 10. Security: error dispatch
    if "SecurityFilterChain" in all_main:
        check("WARN", "ERROR dispatch permitted", bool(re.search(r"dispatcherTypeMatchers\([^)]*ERROR", all_main)),
              "Spring Security docs recommend permitting ERROR dispatches so error responses are not hidden behind 401/403")

    # 10b. Modulith JPA outbox column length
    if re.search(r"spring-modulith-(starter|events)-jpa", build):
        meta = root / "src/main/resources"
        extra = ""
        if meta.is_dir():
            for p in meta.rglob("*"):
                if p.is_file() and p.suffix in (".xml", ".sql", ".yaml", ".yml"):
                    extra += p.read_text(encoding="utf-8", errors="replace")
        check("WARN", "outbox serialized_event column wide enough",
              bool(re.search(r"serializedEvent|serialized_event", extra)),
              "Modulith's JPA outbox maps serialized_event with a plain @Column, so a Hibernate-generated schema gets "
              "VARCHAR(255) and longer events fail to insert (500); add META-INF/orm.xml or create event_publication in a migration")

    # 11. Tests cover the contract
    codes = [c for c in ("409", "412", "422", "428", "403") if re.search(rf"\b{c}\b", all_test)]
    check("WARN", "tests assert 403/409/412/422/428", len(codes) == 5,
          f"found {codes or 'none'}; port LoanActionApiTest from the reference")
    check("WARN", "no @Transactional on outbox tests",
          not re.search(r"@Transactional\s*\n\s*class\s+\w*(Outbox|Workflow)", all_test),
          "after-commit listeners never fire in a rolled-back test transaction")

    width = max(len(n) for _, n, _ in results)
    for level, name, why in results:
        print(f"{level:4}  {name.ljust(width)}  {why if level != 'PASS' else ''}".rstrip())
    fails = sum(1 for r in results if r[0] == "FAIL")
    warns = sum(1 for r in results if r[0] == "WARN")
    print(f"\n{fails} FAIL, {warns} WARN, {len(results) - fails - warns} PASS")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
