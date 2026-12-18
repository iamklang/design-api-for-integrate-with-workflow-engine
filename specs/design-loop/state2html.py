#!/usr/bin/env python3
"""Render specs/design-loop/STATE.md as a summary page of the design loop.

Usage: python3 state2html.py STATE.md <style-donor.html> summary.html
The donor is any sibling report page whose <style> block is reused (e.g. reports/springboot-k8s-resource-sizing.html).
Re-run after every iteration; the page is rebuilt from STATE.md only.
"""
import html
import re
import sys

src, donor, out = sys.argv[1:4]
md = open(src, encoding="utf-8").read()
css = re.search(r"<style>(.*?)</style>", open(donor, encoding="utf-8").read(), re.S).group(1)
css = re.sub(r"/\* Calculator \*/.*?\.warns li\.ok \{[^}]*\}\n", "", css, flags=re.S)
css = re.sub(r"^/\* Layout:.*?\*/\n", "", css.lstrip("\n"), flags=re.S)
css = ("/* Layout: one reading column. Score matrix → trend → iterations (newest first) → rubric. */\n" + css + """
section > p { max-width: 74ch; }
td code { overflow-wrap: anywhere; }
.matrix table { min-width: 560px; }
.matrix td.s { text-align: center; font-family: var(--font-mono); font-weight: 600; width: 64px; }
.s1 { background: var(--down-soft); color: var(--down); }
.s2 { background: var(--down-soft); color: var(--down); }
.s3 { background: var(--unk-soft); color: var(--unk); }
.s4 { background: var(--up-soft); color: var(--up); }
.s5 { background: var(--up); color: var(--bg); }
.delta { font-size: 0.72rem; display: block; font-weight: 500; }
.kpis { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.kpis > div { background: var(--surface); border: 1px solid var(--line); border-radius: 10px; padding: 12px 14px; display: grid; gap: 2px; min-width: 0; }
.kpis .k { font-family: var(--font-mono); font-size: 0.72rem; color: var(--muted); letter-spacing: 0.05em; text-transform: uppercase; }
.kpis .v { font-family: var(--font-display); font-size: 1.5rem; font-weight: 700; }
@media (max-width: 760px) { .kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
.iter { border: 1px solid var(--line); border-radius: 12px; padding: 16px 18px; background: var(--surface); display: grid; gap: 10px; min-width: 0; }
.iter h3 { margin: 0; }
.iter .lbl { font-family: var(--font-mono); font-size: 0.72rem; color: var(--muted); letter-spacing: 0.05em; text-transform: uppercase; }
.trend svg { width: 100%; height: auto; display: block; }
.trend .axis { stroke: var(--line); }
.trend .line { fill: none; stroke: var(--accent); stroke-width: 2.5; }
.trend .dot { fill: var(--accent); }
.trend text { fill: var(--muted); font-family: var(--font-mono); font-size: 11px; }
footer { border-top: 1px solid var(--line); padding-top: 16px; }
""")


def esc(s):
    return html.escape(str(s), quote=False)


def inline(text):
    codes = []

    def keep(m):
        codes.append("<code>" + esc(m.group(1)) + "</code>")
        return f"\x00{len(codes) - 1}\x00"

    text = re.sub(r"`([^`]+)`", keep, text)
    text = esc(text)
    text = re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", r'<a href="\2" target="_blank" rel="noopener">\1</a>', text)
    text = re.sub(r"(?<![\"'>])(https?://[^\s)<]+)", r'<a href="\1" target="_blank" rel="noopener">\1</a>', text)
    text = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", text)
    return re.sub(r"\x00(\d+)\x00", lambda m: codes[int(m.group(1))], text)


def rows(block):
    out = []
    for line in block.strip().splitlines():
        if line.strip().startswith("|") and not re.match(r"^\|[-| ]+\|$", line.strip()):
            out.append([c.strip() for c in line.strip().strip("|").split("|")])
    return out


def score_of(cell):
    m = re.match(r"\s*(\d)", cell)
    return int(m.group(1)) if m else None


# ---- parse ----
title = re.search(r"^# (.+)$", md, re.M).group(1)
intro = md.split("## Rubric", 1)[0].split("\n", 2)[2].strip()
rubric = rows(re.search(r"## Rubric[^\n]*\n(.*?)\n## ", md, re.S).group(1))[1:]
criteria = [r[0] for r in rubric]
base_block = re.search(r"## Baseline[^\n]*\n(.*?)\n## ", md, re.S).group(1)
base = {r[0]: (score_of(r[1]), r[2] if len(r) > 2 else "") for r in rows(base_block)[1:]}

iters = []
for m in re.finditer(r"^### (Iteration \d+[^\n]*)\n(.*?)(?=^### |^## |\Z)", md, re.S | re.M):
    head, body = m.group(1), m.group(2)
    tables = re.findall(r"((?:^\|.*\|\s*\n)+)", body, re.M)
    scores = {}
    if tables:
        for r in rows(tables[-1])[1:]:
            if r[0] in criteria:
                scores[r[0]] = (score_of(r[1]), r[1])
        body = body.replace(tables[-1], "")
    parts = {}
    for pm in re.finditer(r"^\*\*(\w[\w ]*):\*\*(.*?)(?=^\*\*\w[\w ]*:\*\*|\Z)", body, re.S | re.M):
        parts[pm.group(1)] = pm.group(2).strip()
    iters.append({"head": head, "parts": parts, "scores": scores})

final = re.search(r"^## Final summary\n(.*)\Z", md, re.S | re.M)

# ---- matrix ----
cols = [("Baseline", {c: (base[c][0], str(base[c][0])) for c in criteria})] + \
       [(re.match(r"Iteration \d+", it["head"]).group(0).replace("Iteration", "It."), it["scores"]) for it in iters]
head_cells = "".join(f"<th>{esc(c)}</th>" for c, _ in cols)
body_rows = []
for c in criteria:
    cells, prev = [], None
    for _, sc in cols:
        v = sc.get(c, (prev, ""))[0] if sc.get(c) else prev
        d = "" if prev is None or v is None or v == prev else f'<span class="delta">{"+" if v > prev else ""}{v - prev}</span>'
        cells.append(f'<td class="s s{v}">{v if v is not None else "–"}{d}</td>')
        prev = v
    body_rows.append(f"<tr><td>{esc(c)}</td>{''.join(cells)}</tr>")
matrix = (f'<div class="tbl matrix"><table><thead><tr><th>Criterion</th>{head_cells}</tr></thead>'
          f"<tbody>{''.join(body_rows)}</tbody></table></div>")


def totals():
    t, last = [], {c: base[c][0] for c in criteria}
    t.append(sum(last.values()))
    for it in iters:
        for c in criteria:
            if c in it["scores"] and it["scores"][c][0] is not None:
                last[c] = it["scores"][c][0]
        t.append(sum(last.values()))
    return t, last


tot, latest = totals()
maxi = 5 * len(criteria)

# trend svg
W, H, P = 640, 200, 34
n = len(tot)
xs = [P + (W - 2 * P) * (i / max(n - 1, 1)) for i in range(n)]
ys = [H - P - (H - 2 * P) * ((v - len(criteria)) / (maxi - len(criteria))) for v in tot]
pts = " ".join(f"{x:.1f},{y:.1f}" for x, y in zip(xs, ys))
labels = "".join(f'<text x="{x:.1f}" y="{H - 10}" text-anchor="middle">{"B" if i == 0 else i}</text>'
                 f'<circle class="dot" cx="{x:.1f}" cy="{y:.1f}" r="4"/>'
                 f'<text x="{x:.1f}" y="{y - 10:.1f}" text-anchor="middle">{v}</text>'
                 for i, (x, y, v) in enumerate(zip(xs, ys, tot)))
svg = (f'<svg viewBox="0 0 {W} {H}" role="img" aria-label="Total score per iteration, out of {maxi}">'
       f'<line class="axis" x1="{P}" y1="{H - P}" x2="{W - P}" y2="{H - P}"/>'
       f'<line class="axis" x1="{P}" y1="{P}" x2="{W - P}" y2="{P}" stroke-dasharray="4 4"/>'
       f'<text x="{P - 6}" y="{P + 4}" text-anchor="end">{maxi}</text>'
       f'<text x="{P - 6}" y="{H - P + 4}" text-anchor="end">{len(criteria)}</text>'
       f'<polyline class="line" points="{pts}"/>{labels}</svg>')

weakest = sorted(latest.items(), key=lambda kv: kv[1])
low = [c for c, v in weakest if v == weakest[0][1]]
status = "หยุดแล้ว" if final else "กำลังทำงาน"

kpis = f"""<div class="kpis">
  <div><span class="k">Iterations</span><span class="v">{len(iters)}</span></div>
  <div><span class="k">Total score</span><span class="v">{tot[-1]}/{maxi}</span></div>
  <div><span class="k">From baseline</span><span class="v">{'+' if tot[-1] >= tot[0] else ''}{tot[-1] - tot[0]}</span></div>
  <div><span class="k">Loop</span><span class="v">{status}</span></div>
</div>"""


def md_to_html(text):
    out, items = [], []
    for line in text.splitlines():
        s = line.strip()
        if s.startswith("- "):
            items.append(s[2:])
            continue
        if items and s and not line.startswith(" "):
            out.append("<ul>" + "".join(f"<li>{inline(x)}</li>" for x in items) + "</ul>"); items = []
        if items and s:
            items[-1] += " " + s
            continue
        if s:
            out.append(f"<p>{inline(s)}</p>")
    if items:
        out.append("<ul>" + "".join(f"<li>{inline(x)}</li>" for x in items) + "</ul>")
    return "\n".join(out)


iter_html = []
for it in reversed(iters):
    p = it["parts"]
    blocks = [f'<div class="iter"><h3>{inline(it["head"])}</h3>']
    for key, label in (("Changed", "เปลี่ยนอะไร"), ("Why", "ทำไม"), ("Sources", "แหล่งอ้างอิง"), ("Validation", "ผลตรวจ")):
        if key in p:
            blocks.append(f'<div><span class="lbl">{label}</span>{md_to_html(p[key])}</div>')
    notes = [f"{esc(c)}: {esc(v[1])}" for c, v in it["scores"].items() if "(" in v[1]]
    if notes:
        blocks.append('<div><span class="lbl">หมายเหตุคะแนน</span><ul>' + "".join(f"<li>{n_}</li>" for n_ in notes) + "</ul></div>")
    blocks.append("</div>")
    iter_html.append("\n".join(blocks))

rubric_tbl = ('<div class="tbl"><table><thead><tr><th>Criterion</th><th>Baseline</th><th>เหตุผลตอนเริ่ม</th><th>5 คะแนนคือ</th></tr></thead><tbody>'
              + "".join(f"<tr><td>{esc(r[0])}</td><td class=\"s s{base[r[0]][0]}\">{base[r[0]][0]}</td><td>{inline(base[r[0]][1])}</td><td>{inline(r[1])}</td></tr>" for r in rubric)
              + "</tbody></table></div>")

SECTIONS = [("scores", "คะแนน"), ("iterations", "แต่ละรอบ"), ("rubric", "เกณฑ์")] + ([("final", "สรุปสุดท้าย")] if final else [])
toc = "\n".join(f'    <a href="#{a}">{esc(b)}</a>' for a, b in SECTIONS)
final_html = (f'<section id="final"><div class="sec-head"><span class="step">04 · สรุปสุดท้าย</span><h2>สรุปสุดท้าย</h2></div>{md_to_html(final.group(1))}</section>'
              if final else "")

page = f"""<!DOCTYPE html>
<html lang="th">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Debit card design loop</title>
<meta name="claude:viewport-fit-sides" content="cover">
<link rel="preconnect" href="https://fonts.googleapis.com">
<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Bai+Jamjuree:wght@500;600;700&family=IBM+Plex+Mono:wght@400;500&family=IBM+Plex+Sans+Thai:wght@400;500;600&display=swap">
<style>
{css}</style>
</head>
<body>
<div class="wrap">

<header>
  <div class="eyebrow">Design loop · Debit card application API · Option B</div>
  <h1>{esc(title)}</h1>
  <p class="lede">ปรับ design ของ <code>specs/debit-card-application.openapi.yaml</code> ทีละรอบ แต่ละรอบเลือกเกณฑ์ที่คะแนนต่ำสุด แก้หนึ่งจุด แล้วตรวจด้วย <code>validate_spec.py</code> ตอนนี้เกณฑ์ที่ต่ำสุดคือ {", ".join(f"<b>{esc(c)}</b>" for c in low)} ({weakest[0][1]}/5)</p>
  {kpis}
  <nav class="toc" aria-label="สารบัญ">
{toc}
  </nav>
</header>

<section id="scores">
<div class="sec-head"><span class="step">01 · คะแนน</span><h2>คะแนนแต่ละเกณฑ์ต่อรอบ</h2></div>
<p>ช่องที่ไม่มีคะแนนในรอบนั้นใช้คะแนนล่าสุดก่อนหน้า ตัวเลขเล็กคือส่วนต่างจากรอบก่อน คะแนนเป็นการประเมินของ loop เอง ไม่ใช่ผลวัด</p>
{matrix}
<h3>คะแนนรวม (เต็ม {maxi})</h3>
<div class="trend">{svg}</div>
</section>

<section id="iterations">
<div class="sec-head"><span class="step">02 · แต่ละรอบ</span><h2>แต่ละรอบ (ใหม่สุดก่อน)</h2></div>
{chr(10).join(iter_html) if iter_html else "<p>ยังไม่มีรอบที่เสร็จ</p>"}
</section>

<section id="rubric">
<div class="sec-head"><span class="step">03 · เกณฑ์</span><h2>เกณฑ์และคะแนนตั้งต้น</h2></div>
{md_to_html(intro)}
{rubric_tbl}
</section>

{final_html}

<footer class="small muted">สร้างจาก <code>specs/design-loop/STATE.md</code> ด้วย <code>specs/design-loop/state2html.py</code> · spec: <code>specs/debit-card-application.openapi.yaml</code> · ยังไม่ได้ commit หรือ push</footer>

</div>
</body>
</html>
"""
open(out, "w", encoding="utf-8").write(page)
print("iterations:", len(iters), "total:", tot, "bytes:", len(page.encode()))
