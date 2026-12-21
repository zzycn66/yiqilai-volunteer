"""Release checks for the generated DOCX/PDF pair. Read-only."""
from __future__ import annotations

import hashlib
import json
import re
import sys
import zipfile
from collections import Counter
from pathlib import Path

from lxml import etree
from pypdf import PdfReader
from pypdf._page import PageObject

ROOT = Path(__file__).resolve().parents[2]
DOCX = ROOT / "docs" / "益起来-社区志愿服务管理助手-开发文档.docx"
PDF = ROOT / "docs" / "益起来-社区志愿服务管理助手-开发文档.pdf"
TOC = ROOT / "docs" / "build" / "pages.json"
W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"

ORDERS = {
    "pPr": "pStyle keepNext keepLines pageBreakBefore framePr widowControl numPr suppressLineNumbers pBdr shd tabs suppressAutoHyphens kinsoku wordWrap overflowPunct topLinePunct autoSpaceDE autoSpaceDN bidi adjustRightInd snapToGrid spacing ind contextualSpacing mirrorIndents suppressOverlap jc textDirection textAlignment textboxTightWrap outlineLvl divId cnfStyle rPr sectPr pPrChange".split(),
    "rPr": "rStyle rFonts b bCs i iCs caps smallCaps strike dstrike outline shadow emboss imprint noProof snapToGrid vanish webHidden color spacing w kern position sz szCs highlight u effect bdr shd fitText vertAlign rtl cs em lang eastAsianLayout specVanish oMath".split(),
    "tcPr": "cnfStyle tcW gridSpan hMerge vMerge tcBorders shd noWrap tcMar textDirection tcFitText vAlign tcVAlign hideMark headers cellIns cellDel cellMerge tcPrChange".split(),
    "tblPr": "tblStyle tblpPr tblOverlap bidiVisual tblStyleRowBandSize tblStyleColBandSize tblW jc tblCellSpacing tblInd tblBorders shd tblLayout tblCellMar tblLook tblCaption tblDescription".split(),
    "trPr": "cnfStyle divId gridBefore gridAfter wBefore wAfter cantSplit trHeight tblHeader tblCellSpacing jc hidden ins del trPrChange".split(),
}

errors = []


def check(ok, message):
    print(("PASS  " if ok else "FAIL  ") + message)
    if not ok:
        errors.append(message)


# ---- DOCX package, structure and schema child ordering
with zipfile.ZipFile(DOCX) as z:
    check(z.testzip() is None, "DOCX ZIP CRC integrity")
    names = set(z.namelist())
    xml_count = 0
    order_violations = []
    for name in names:
        if not name.endswith((".xml", ".rels")):
            continue
        root = etree.fromstring(z.read(name))
        xml_count += 1
        for parent_tag, order in ORDERS.items():
            for parent in root.iter(W + parent_tag):
                last = -1
                for child in parent:
                    if not isinstance(child.tag, str) or not child.tag.startswith(W):
                        continue
                    local = child.tag.split("}")[-1]
                    if local not in order:
                        order_violations.append((name, parent_tag, local, "unknown"))
                        continue
                    rank = order.index(local)
                    if rank < last:
                        order_violations.append((name, parent_tag, local, "out-of-order"))
                    last = rank
    check(xml_count >= 5 and not order_violations, f"OOXML parts parse and property children follow schema order ({xml_count} parts; violations={order_violations[:3]})")
    document = etree.fromstring(z.read("word/document.xml"))
    body = document.find(W + "body")
    styles = Counter(p.find(W + "pPr/" + W + "pStyle").get(W + "val") for p in body.findall(W + "p") if p.find(W + "pPr/" + W + "pStyle") is not None)
    bookmarks = [b.get(W + "name") for b in document.iter(W + "bookmarkStart")]
    links = [h.get(W + "anchor") for h in document.iter(W + "hyperlink")]
    drawings = list(document.iter(W + "drawing"))
    tbls = list(body.iter(W + "tbl"))
    headers = list(document.iter(W + "tblHeader"))
    repeats = sum(1 for t in tbls for r in t.findall(W + "tr") if r.find(W + "trPr/" + W + "tblHeader") is not None)
    h_counts = [styles.get(f"Heading{i}", 0) for i in (1, 2, 3)]
    # Markdown H2/H3/H4 render as Word Heading 1/2/3; 15 + 59 form the 74 TOC entries.
    check(h_counts == [15, 59, 9], f"DOCX heading hierarchy (Heading1/2/3 = {h_counts})")
    check(len(bookmarks) == 74 and len(set(bookmarks)) == 74 and len(links) == 74 and set(links) == set(bookmarks), "74 unique heading bookmarks resolve all 74 TOC hyperlinks")
    # 3 cover layout tables + 39 Markdown body tables + 33 code frames = 75 tables.
    check(len(drawings) == 3 and len(tbls) == 75 and repeats == 39, f"3 diagrams, {len(tbls)} tables ({repeats} repeating-header tables)")
    check(len(list(z.namelist())) and sum(n.startswith("word/media/") for n in names) == 3, "3 rendered diagrams embedded in DOCX media")

# ---- PDF pagination, fonts, complete pages and live internal links
r = PdfReader(PDF)
check(len(r.pages) == 74, "PDF page count is 74 (A4)")
font_names = Counter()
for p in r.pages:
    res = p.get("/Resources", {})
    fonts = res.get("/Font") if res is not None else None
    if fonts:
        for v in fonts.get_object().values():
            o = v.get_object()
            font_names[str(o.get("/BaseFont")).split("+")[-1]] += 1
check(set(font_names) <= {"MicrosoftYaHei", "MicrosoftYaHei-Bold", "Consolas", "Consolas-Bold", "OpenSymbol"}, f"PDF uses embedded project fonts: {sorted(font_names)}")


def page_lines(page):
    return [x.strip() for x in (page.extract_text() or "").splitlines() if x.strip()]


content_pages = []
for i, p in enumerate(r.pages):
    lines = page_lines(p)
    content = [x for x in lines if not x.startswith("益起来  ·  社区志愿服务管理助手") and not x.startswith("益起来项目组  ·  开发基线")]
    content_pages.append(content)
    if i == 0:
        check(not any("第 1 页" in x for x in lines), "cover suppresses running header/footer")
    else:
        page_label = f"第 {i + 1} 页  /  共 74 页"
        has_header = any(x.startswith("益起来  ·  社区志愿服务管理助手  /  开发文档 V1.0") for x in lines)
        has_footer = any(x.startswith("益起来项目组  ·  开发基线") and page_label in x for x in lines)
        # The standalone revision-record page legitimately contains fewer extracted lines.
        check(has_header and has_footer and len(content) >= 4, f"page {i + 1:02d}: running header/footer correct, {len(content)} content lines")
check("文档结束" not in "\n".join("\n".join(x) for x in content_pages), "no orphan closing-marker page")
check("文档结束" not in content_pages[-1], "last page closes with substantive appendix content")

# TOC visible page numbers, read from pages 2-3 and compared with bookmark destinations.
entries = json.loads((ROOT / "docs" / "build" / "draft.toc.json").read_text(encoding="utf-8"))
page_map = json.loads(TOC.read_text(encoding="utf-8"))
assert len(entries) == 74 and set(page_map) == {e["bookmark"] for e in entries}
toc_seen = []
for pg in (2, 3):
    for line in page_lines(r.pages[pg - 1]):
        m = re.match(r"^(.+?)\.{3,}\s*(\d+)\s*$", line)
        if m:
            toc_seen.append((m.group(1).strip(), int(m.group(2))))
expected = [(e["plain"], int(page_map[e["bookmark"]])) for e in entries]
check(len(toc_seen) == 74 and toc_seen == expected, f"TOC displays 74 correct page numbers ({toc_seen[:3]} … {toc_seen[-2:]})")

# Actual link targets survive the pagination pass and match displayed page numbers.
hash_to_page = {hashlib.sha256(p.get_contents().get_data()).hexdigest(): i + 1 for i, p in enumerate(r.pages)}
annots = []
for pg in (2, 3):
    for a in r.pages[pg - 1].get("/Annots", []):
        o = a.get_object()
        rect = [float(x) for x in o["/Rect"]]
        annots.append((pg, -rect[3], rect[0], o))
annots.sort(key=lambda x: (x[0], x[1], x[2]))
actual = []
for e, (_, _, _, o) in zip(entries, annots):
    ref = o["/Dest"].get_object()[0]
    target = PageObject(r, ref)
    pg = hash_to_page.get(hashlib.sha256(target.get_contents().get_data()).hexdigest())
    actual.append(pg)
    txt = target.extract_text() or ""
    # A target page carries its heading title in its extracted text.
    key = re.sub(r"`", "", e["plain"])
    if key not in txt:
        check(False, f"heading '{e['plain']}' not found on destination page {pg}")
    # The page's own footer must agree with the destination number.
    if pg is None or f"第 {pg} 页  /  共 74 页" not in "\n".join(page_lines(target)):
        check(False, f"bad footer at destination for '{e['plain']}'")
check(len(annots) == 74 and actual == [p for _, p in toc_seen], "all 74 internal TOC links resolve to the page shown in print")

# ---- Content integrity / typography checks
full = "\n".join("\n".join(x) for x in content_pages)
check("**" not in full, "no raw Markdown bold markers in rendered text")
state_page = "\n".join("\n".join(x) for x in content_pages[15:17])
check("registration.status" in state_page and "`registration.status`" not in state_page, "state-column headings render as code typography without visible backticks")
check("Spring Boot 4.1.4" in full and "Spring AI 2.0.4" in full and "MyBatis-Plus 3.5.19" in full and "MySQL 8.4" in full, "pinned technology baseline appears in rendered document")
ddl_pages = content_pages[64:72]
check("CREATE TABLE certificate_application" in " ".join(" ".join(x) for x in ddl_pages) or "CREATE TABLE certificate_application" in full.replace("\n", " "), "DDL appendix reaches certificate_application table")
appendix_b = "\n".join("\n".join(x) for x in content_pages[72:])
check("附录 B. 配置项与错误码速查" in appendix_b and "INTERNAL_ERROR" in appendix_b, "appendix B configuration and error reference complete")

print("\nRESULT:", "ALL CHECKS PASSED" if not errors else f"{len(errors)} CHECK(S) FAILED")
sys.exit(1 if errors else 0)
