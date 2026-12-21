"""Render the Yiqilai UI/UX specification Markdown as a styled, paginated Word document.

This is a purpose-built renderer for the project's own Markdown subset: ATX headings,
pipe tables, fenced code blocks, blockquotes, lists, images/captions and inline code/bold.
It produces a strictly grayscale cover, clickable outline (page numbers injected after
PDF pagination check), running headers/footers and repeating table headers. Built-in
template colors are neutralized as well. No network access is used.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from datetime import datetime
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

from docx import Document
from docx.enum.section import WD_ORIENT
from docx.enum.table import WD_ALIGN_VERTICAL, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK, WD_LINE_SPACING, WD_TAB_ALIGNMENT, WD_TAB_LEADER
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor
from lxml import etree

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_MD = ROOT / "docs" / "益起来-社区志愿服务管理助手-UIUX设计规范.md"
CONTENT_CM = 17.0
BODY_FONT = "Microsoft YaHei"
MONO_FONT = "Consolas"
INK = "111111"
DEEP = "111111"
TEAL = "333333"
MID_TEAL = "595959"
LIGHT_TEAL = "EFEFEF"
GRID = "DADADA"
ROW_ALT = "FFFFFF"
CODE_BG = "F7F7F7"
CODE_INK = "111111"
BERRY = "333333"


# --------------------------------------------------------------------------- XML helpers
def rgb(hex_color: str) -> RGBColor:
    return RGBColor.from_string(hex_color.replace("#", "").upper())


PPR_ORDER = (
    "pStyle keepNext keepLines pageBreakBefore framePr widowControl numPr suppressLineNumbers "
    "pBdr shd tabs suppressAutoHyphens kinsoku wordWrap overflowPunct topLinePunct autoSpaceDE "
    "autoSpaceDN bidi adjustRightInd snapToGrid spacing ind contextualSpacing mirrorIndents "
    "suppressOverlap jc textDirection textAlignment textboxTightWrap outlineLvl divId cnfStyle "
    "rPr sectPr pPrChange"
).split()
RPR_ORDER = (
    "rStyle rFonts b bCs i iCs caps smallCaps strike dstrike outline shadow emboss imprint noProof "
    "snapToGrid vanish webHidden color spacing w kern position sz szCs highlight u effect bdr shd "
    "fitText vertAlign rtl cs em lang eastAsianLayout specVanish oMath"
).split()
TCPR_ORDER = (
    "cnfStyle tcW gridSpan hMerge vMerge tcBorders shd noWrap tcMar textDirection tcFitText "
    "vAlign tcVAlign hideMark headers cellIns cellDel cellMerge tcPrChange"
).split()
TBLPR_ORDER = (
    "tblStyle tblpPr tblOverlap bidiVisual tblStyleRowBandSize tblStyleColBandSize tblW jc "
    "tblCellSpacing tblInd tblBorders shd tblLayout tblCellMar tblLook tblCaption tblDescription"
).split()
TRPR_ORDER = (
    "cnfStyle divId gridBefore gridAfter wBefore wAfter cantSplit trHeight tblHeader "
    "tblCellSpacing jc hidden ins del trPrChange"
).split()


def insert_ordered(parent, child, order: list[str]):
    """Insert a WordprocessingML child at its schema position (not merely at the list end)."""
    tag = child.tag.split("}")[-1]
    rank = order.index(tag)
    for existing in list(parent):
        name = existing.tag.split("}")[-1]
        if name in order and order.index(name) > rank:
            existing.addprevious(child)
            return child
    parent.append(child)
    return child


def replace_ordered(parent, tag: str, order: list[str]):
    """Remove any existing property element and return a fresh, correctly placed one."""
    for old in list(parent.findall(qn("w:" + tag))):
        parent.remove(old)
    el = OxmlElement("w:" + tag)
    insert_ordered(parent, el, order)
    return el


def set_rfonts(rpr, ascii_font: str, east_asia: str | None = None):
    rfonts = rpr.find(qn("w:rFonts"))
    if rfonts is None:
        rfonts = OxmlElement("w:rFonts")
        rpr.insert(0, rfonts)
    for attr in ("asciiTheme", "hAnsiTheme", "eastAsiaTheme", "cstheme"):
        if rfonts.get(qn("w:" + attr)) is not None:
            del rfonts.attrib[qn("w:" + attr)]
    rfonts.set(qn("w:ascii"), ascii_font)
    rfonts.set(qn("w:hAnsi"), ascii_font)
    rfonts.set(qn("w:cs"), ascii_font)
    rfonts.set(qn("w:eastAsia"), east_asia or ascii_font)


def style_font(style, name: str = BODY_FONT, size: float | None = None, color: str | None = None, bold: bool | None = None):
    style.font.name = name
    rpr = style.element.get_or_add_rPr()
    set_rfonts(rpr, name, BODY_FONT if name == MONO_FONT else name)
    if size is not None:
        style.font.size = Pt(size)
    if color is not None:
        style.font.color.rgb = rgb(color)
    if bold is not None:
        style.font.bold = bold


def run_font(run, name: str, size: float, color: str, bold: bool | None = None, italic: bool | None = None):
    run.font.name = name
    run.font.size = Pt(size)
    run.font.color.rgb = rgb(color)
    if bold is not None:
        run.font.bold = bold
    if italic is not None:
        run.font.italic = italic
    rpr = run._r.get_or_add_rPr()
    set_rfonts(rpr, name, BODY_FONT if name == MONO_FONT else name)


def shade_run(run, fill: str):
    rpr = run._r.get_or_add_rPr()
    shd = replace_ordered(rpr, "shd", RPR_ORDER)
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), fill)


def set_cell_shading(cell, fill: str):
    tcpr = cell._tc.get_or_add_tcPr()
    shd = replace_ordered(tcpr, "shd", TCPR_ORDER)
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), fill)


def set_cell_margins(cell, top=70, bottom=70, left=95, right=95):
    tcpr = cell._tc.get_or_add_tcPr()
    mar = replace_ordered(tcpr, "tcMar", TCPR_ORDER)
    for side, val in (("top", top), ("left", left), ("bottom", bottom), ("right", right)):
        el = OxmlElement("w:" + side)
        el.set(qn("w:w"), str(val))
        el.set(qn("w:type"), "dxa")
        mar.append(el)


def set_cell_borders(cell, spec: dict[str, tuple[str, int, str]]):
    """spec: edge -> (val, size_eighths_pt, color)."""
    tcpr = cell._tc.get_or_add_tcPr()
    borders = replace_ordered(tcpr, "tcBorders", TCPR_ORDER)
    for edge in ("top", "left", "bottom", "right"):
        el = OxmlElement("w:" + edge)
        if edge in spec:
            val, sz, color = spec[edge]
            el.set(qn("w:val"), val)
            el.set(qn("w:sz"), str(sz))
            el.set(qn("w:space"), "0")
            el.set(qn("w:color"), color)
        else:
            el.set(qn("w:val"), "nil")
        borders.append(el)
def set_table_borders(table, color=GRID, sz=4, inside=True):
    tblpr = table._tbl.tblPr
    borders = replace_ordered(tblpr, "tblBorders", TBLPR_ORDER)
    edges = ["top", "left", "bottom", "right"]
    if inside:
        edges += ["insideH", "insideV"]
    for edge in edges:
        el = OxmlElement("w:" + edge)
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), str(sz))
        el.set(qn("w:space"), "0")
        el.set(qn("w:color"), color)
        borders.append(el)
def no_table_borders(table):
    tblpr = table._tbl.tblPr
    borders = replace_ordered(tblpr, "tblBorders", TBLPR_ORDER)
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        el = OxmlElement("w:" + edge)
        el.set(qn("w:val"), "nil")
        borders.append(el)


def set_table_fixed(table, widths_cm: list[float]):
    tblpr = table._tbl.tblPr
    table.autofit = False
    layout = replace_ordered(tblpr, "tblLayout", TBLPR_ORDER)
    layout.set(qn("w:type"), "fixed")
    tw = replace_ordered(tblpr, "tblW", TBLPR_ORDER)
    tw.set(qn("w:w"), str(int(round(sum(widths_cm) * 566.929))))
    tw.set(qn("w:type"), "dxa")
    # The grid and every tcW must agree for Word and LibreOffice.
    grid = table._tbl.tblGrid
    cols = grid.findall(qn("w:gridCol"))
    for col, width in zip(cols, widths_cm):
        col.set(qn("w:w"), str(int(round(width * 566.929))))
    for row in table.rows:
        for cell, width in zip(row.cells, widths_cm):
            cell.width = Cm(width)


def set_row_flags(row, header=False, cant_split=False):
    trpr = row._tr.get_or_add_trPr()
    if header:
        el = replace_ordered(trpr, "tblHeader", TRPR_ORDER)
        el.set(qn("w:val"), "true")
    if cant_split:
        el = replace_ordered(trpr, "cantSplit", TRPR_ORDER)
        el.set(qn("w:val"), "true")


def set_row_height(row, cm: float, rule="atLeast"):
    trpr = row._tr.get_or_add_trPr()
    h = replace_ordered(trpr, "trHeight", TRPR_ORDER)
    h.set(qn("w:val"), str(int(round(cm * 566.929))))
    h.set(qn("w:hRule"), rule)


def add_p_border(paragraph, edge="bottom", color=GRID, sz=6, space=4, edges: dict | None = None):
    ppr = paragraph._p.get_or_add_pPr()
    pdr = ppr.find(qn("w:pBdr"))
    if pdr is None:
        pdr = replace_ordered(ppr, "pBdr", PPR_ORDER)
    edges = edges or {edge: (color, sz, space)}
    for e, (c, s, sp) in edges.items():
        el = OxmlElement("w:" + e)
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), str(s))
        el.set(qn("w:space"), str(sp))
        el.set(qn("w:color"), c)
        pdr.append(el)


def shade_paragraph(paragraph, fill: str):
    ppr = paragraph._p.get_or_add_pPr()
    shd = replace_ordered(ppr, "shd", PPR_ORDER)
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), fill)


def add_bookmark(paragraph, name: str, bid: int):
    start = OxmlElement("w:bookmarkStart")
    start.set(qn("w:id"), str(bid))
    start.set(qn("w:name"), name)
    end = OxmlElement("w:bookmarkEnd")
    end.set(qn("w:id"), str(bid))
    ppr = paragraph._p.pPr
    if ppr is not None:
        ppr.addnext(start)
    else:
        paragraph._p.insert(0, start)
    paragraph._p.append(end)


def add_field(paragraph, instruction: str, placeholder: str, size: float, color: str, bold=False):
    def new_run():
        r = OxmlElement("w:r")
        rpr = OxmlElement("w:rPr")
        set_rfonts(rpr, BODY_FONT, BODY_FONT)
        if bold:
            rpr.append(OxmlElement("w:b"))
        c = OxmlElement("w:color"); c.set(qn("w:val"), color); rpr.append(c)
        sz = OxmlElement("w:sz"); sz.set(qn("w:val"), str(int(round(size * 2)))); rpr.append(sz)
        szcs = OxmlElement("w:szCs"); szcs.set(qn("w:val"), str(int(round(size * 2)))); rpr.append(szcs)
        r.append(rpr)
        return r

    r1 = new_run(); fc = OxmlElement("w:fldChar"); fc.set(qn("w:fldCharType"), "begin"); r1.append(fc)
    r2 = new_run(); instr = OxmlElement("w:instrText"); instr.set(qn("xml:space"), "preserve"); instr.text = f" {instruction} "; r2.append(instr)
    r3 = new_run(); fc = OxmlElement("w:fldChar"); fc.set(qn("w:fldCharType"), "separate"); r3.append(fc)
    r4 = new_run(); t = OxmlElement("w:t"); t.text = placeholder; r4.append(t)
    r5 = new_run(); fc = OxmlElement("w:fldChar"); fc.set(qn("w:fldCharType"), "end"); r5.append(fc)
    for r in (r1, r2, r3, r4, r5):
        paragraph._p.append(r)


# --------------------------------------------------------------------------- Markdown parsing
def display_width(s: str) -> int:
    return sum(2 if ord(ch) > 127 else 1 for ch in s.expandtabs(4))


def split_row(row: str) -> list[str]:
    row = row.strip()
    out, buf, in_code, esc = [], [], False, False
    for idx, ch in enumerate(row):
        if esc:
            buf.append(ch)
            esc = False
            continue
        if ch == "\\" and not in_code:
            esc = True
            continue
        if ch == "`":
            in_code = not in_code
            buf.append(ch)
            continue
        if ch == "|" and not in_code:
            out.append("".join(buf).strip())
            buf = []
            continue
        buf.append(ch)
    out.append("".join(buf).strip())
    # Leading and trailing pipes produce empty sentinels.
    if out and out[0] == "":
        out = out[1:]
    if out and out[-1] == "":
        out = out[:-1]
    return out


def plain_text(s: str) -> str:
    s = re.sub(r"`([^`]+)`", r"\1", s)
    s = re.sub(r"\*\*([^*]+)\*\*", r"\1", s)
    s = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", s)
    return s


def parse_blocks(text: str):
    lines = text.splitlines()
    body_start = next(i for i, l in enumerate(lines) if l.startswith("## "))
    cover_meta: dict[str, str] = {}
    tagline = ""
    for l in lines[:body_start]:
        if l.startswith("|") and not re.match(r"^\|\s*---", l):
            cells = split_row(l)
            if len(cells) == 2 and cells[0] not in ("文档属性",):
                cover_meta[plain_text(cells[0])] = plain_text(cells[1])
        if l.startswith("> **设计主张**："):
            tagline = plain_text(l[len("> "):]).split("：", 1)[1]
    blocks = []
    i = body_start
    while i < len(lines):
        l = lines[i]
        if not l.strip():
            i += 1
            continue
        m = re.match(r"^```(\w*)\s*$", l)
        if m:
            start = i + 1
            lang = m.group(1)
            i += 1
            body = []
            while i < len(lines) and not lines[i].startswith("```"):
                body.append(lines[i])
                i += 1
            blocks.append({"kind": "code", "lang": lang, "text": "\n".join(body), "line": start})
            i += 1
            continue
        m = re.match(r"^(#{1,4}) (.+)$", l)
        if m:
            blocks.append({"kind": "heading", "level": len(m.group(1)), "text": m.group(2).strip(), "line": i + 1})
            i += 1
            continue
        if l.startswith("|"):
            start = i
            rows = []
            while i < len(lines) and lines[i].startswith("|"):
                if not re.match(r"^\|\s*:?-{3,}", lines[i]):
                    rows.append(split_row(lines[i]))
                i += 1
            blocks.append({"kind": "table", "rows": rows, "line": start + 1})
            continue
        m = re.match(r"^!\[([^\]]*)\]\(([^)]+)\)$", l)
        if m:
            blocks.append({"kind": "image", "alt": m.group(1), "path": m.group(2), "line": i + 1})
            i += 1
            continue
        if l.startswith("*图 ") and l.endswith("*"):
            blocks.append({"kind": "caption", "text": l[1:-1], "line": i + 1})
            i += 1
            continue
        if re.match(r"^---+\s*$", l):
            i += 1
            continue
        if l.startswith("> "):
            blocks.append({"kind": "quote", "text": l[2:], "line": i + 1})
            i += 1
            continue
        if l.startswith("- "):
            blocks.append({"kind": "bullet", "text": l[2:], "line": i + 1})
            i += 1
            continue
        m = re.match(r"^(\d+)\. (.+)$", l)
        if m:
            blocks.append({"kind": "ordered", "num": m.group(1), "text": m.group(2), "line": i + 1})
            i += 1
            continue
        m = re.fullmatch(r"\*\*([^*]+)\*\*", l)
        if m:
            blocks.append({"kind": "label", "text": l, "line": i + 1})
            i += 1
            continue
        blocks.append({"kind": "paragraph", "text": l, "line": i + 1})
        i += 1
    return cover_meta, tagline, blocks


# --------------------------------------------------------------------------- inline rendering
TOKEN_RE = re.compile(r"(`[^`\n]+`|\*\*.+?\*\*|\[[^\]\n]+\]\([^)\n]+\))")


def add_inline(paragraph, text: str, *, size=10.5, color=INK, bold=False, mono_color=BERRY, mono_shade="EFEFEF", mono_size: float | None = None):
    pos = 0
    for m in TOKEN_RE.finditer(text):
        if m.start() > pos:
            r = paragraph.add_run(text[pos:m.start()])
            run_font(r, BODY_FONT, size, color, bold, False)
        tok = m.group(0)
        if tok.startswith("`") and tok.endswith("`") and len(tok) >= 2:
            r = paragraph.add_run(tok[1:-1])
            run_font(r, MONO_FONT, mono_size or max(size - 0.75, 6.8), mono_color, bold, False)
            if mono_shade:
                shade_run(r, mono_shade)
        elif tok.startswith("**") and tok.endswith("**"):
            add_inline(paragraph, tok[2:-2], size=size, color=color, bold=True, mono_color=mono_color, mono_shade=mono_shade, mono_size=mono_size)
        else:
            mm = re.match(r"\[([^\]]+)\]\(([^)]+)\)", tok)
            label, url = mm.group(1), mm.group(2)
            r = paragraph.add_run(label)
            run_font(r, BODY_FONT, size, "111111", bold, False)
            r.font.underline = True
            if label != url:
                r2 = paragraph.add_run(f" ({url})")
                run_font(r2, BODY_FONT, max(size - 0.6, 7), "666666", False, False)
        pos = m.end()
    if pos < len(text):
        r = paragraph.add_run(text[pos:])
        run_font(r, BODY_FONT, size, color, bold, False)


# --------------------------------------------------------------------------- document scaffolding
def configure_styles(doc: Document):
    normal = doc.styles["Normal"]
    style_font(normal, BODY_FONT, 10.5, INK)
    pf = normal.paragraph_format
    pf.line_spacing = 1.5
    pf.space_before = Pt(0)
    pf.space_after = Pt(5)
    pf.widow_control = True
    rpr = normal.element.get_or_add_rPr()
    lang = OxmlElement("w:lang")
    lang.set(qn("w:val"), "en-US")
    lang.set(qn("w:eastAsia"), "zh-CN")
    rpr.append(lang)

    h1 = doc.styles["Heading 1"]
    style_font(h1, BODY_FONT, 20, DEEP, True)
    h1.paragraph_format.space_before = Pt(0)
    h1.paragraph_format.space_after = Pt(14)
    h1.paragraph_format.line_spacing = 1.18
    h1.paragraph_format.keep_with_next = True
    h1.paragraph_format.page_break_before = True
    h1.paragraph_format.widow_control = True

    h2 = doc.styles["Heading 2"]
    style_font(h2, BODY_FONT, 14, "111111", True)
    h2.paragraph_format.space_before = Pt(15)
    h2.paragraph_format.space_after = Pt(6)
    h2.paragraph_format.line_spacing = 1.22
    h2.paragraph_format.keep_with_next = True

    h3 = doc.styles["Heading 3"]
    style_font(h3, BODY_FONT, 11.3, "333333", True)
    h3.paragraph_format.space_before = Pt(10)
    h3.paragraph_format.space_after = Pt(4)
    h3.paragraph_format.line_spacing = 1.25
    h3.paragraph_format.keep_with_next = True
    for name in ("Heading 1", "Heading 2", "Heading 3"):
        rpr = doc.styles[name].element.get_or_add_rPr()
        for old in rpr.findall(qn("w:i")):
            rpr.remove(old)
        for old in rpr.findall(qn("w:iCs")):
            rpr.remove(old)


def spacer(doc: Document, pts: float):
    p = doc.add_paragraph()
    pf = p.paragraph_format
    pf.space_before = Pt(0)
    pf.space_after = Pt(0)
    pf.line_spacing_rule = WD_LINE_SPACING.EXACTLY
    pf.line_spacing = Pt(max(pts, 1))
    r = p.add_run(" ")
    run_font(r, BODY_FONT, 1, INK)
    return p


def configure_header_footer(section):
    section.different_first_page_header_footer = True
    section.header_distance = Cm(1.0)
    section.footer_distance = Cm(0.9)
    hp = section.header.paragraphs[0]
    hp.paragraph_format.space_after = Pt(3)
    hp.paragraph_format.line_spacing = 1.0
    hp.paragraph_format.tab_stops.add_tab_stop(Cm(CONTENT_CM), WD_TAB_ALIGNMENT.RIGHT)
    r = hp.add_run("益起来")
    run_font(r, BODY_FONT, 8.3, DEEP, True)
    r = hp.add_run("  ·  社区志愿服务管理助手  /  UI/UX 设计规范")
    run_font(r, BODY_FONT, 8.1, "595959", False)
    r = hp.add_run("\tV1.0  ·  2026-12-21")
    run_font(r, BODY_FONT, 8.1, "595959", False)
    add_p_border(hp, "bottom", color="DADADA", sz=5, space=4)

    fp = section.footer.paragraphs[0]
    fp.paragraph_format.space_before = Pt(3)
    fp.paragraph_format.line_spacing = 1.0
    fp.paragraph_format.tab_stops.add_tab_stop(Cm(CONTENT_CM), WD_TAB_ALIGNMENT.RIGHT)
    r = fp.add_run("益起来项目组  ·  设计基线")
    run_font(r, BODY_FONT, 8.0, "595959", False)
    r = fp.add_run("\t第 ")
    run_font(r, BODY_FONT, 8.0, "595959", False)
    add_field(fp, "PAGE", "1", 8.0, "111111", True)
    r = fp.add_run(" 页  /  共 ")
    run_font(r, BODY_FONT, 8.0, "595959", False)
    add_field(fp, "NUMPAGES", "1", 8.0, "111111", True)
    r = fp.add_run(" 页")
    run_font(r, BODY_FONT, 8.0, "595959", False)
    add_p_border(fp, "top", color="DADADA", sz=5, space=4)


# --------------------------------------------------------------------------- cover and TOC
def render_cover(doc: Document, meta: dict[str, str], tagline: str):
    # Paper & Ink cover: strictly neutral grayscale, no decorative imagery.
    bar = doc.add_table(rows=1, cols=4)
    bar.alignment = WD_TABLE_ALIGNMENT.CENTER
    no_table_borders(bar)
    set_table_fixed(bar, [10.6, 3.2, 1.9, 1.3])
    set_row_height(bar.rows[0], 0.28, "exact")
    for cell, fill in zip(bar.rows[0].cells, ["111111", "595959", "DADADA", "EFEFEF"]):
        set_cell_shading(cell, fill)
        set_cell_margins(cell, 0, 0, 0, 0)
        p = cell.paragraphs[0]
        p.paragraph_format.space_after = Pt(0)
        p.paragraph_format.line_spacing_rule = WD_LINE_SPACING.EXACTLY
        p.paragraph_format.line_spacing = Pt(1)
        r = p.add_run(" ")
        run_font(r, BODY_FONT, 1, fill)

    spacer(doc, 24)
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(14)
    r = p.add_run("YIQILAI PROJECT   /   UI/UX DESIGN SPECIFICATION")
    run_font(r, BODY_FONT, 8.6, "595959", True)

    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(0)
    p.paragraph_format.line_spacing = 1.0
    r = p.add_run("益起来")
    run_font(r, BODY_FONT, 46, "111111", True)

    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(4)
    p.paragraph_format.space_after = Pt(10)
    p.paragraph_format.line_spacing = 1.15
    r = p.add_run("社区志愿服务管理助手")
    run_font(r, BODY_FONT, 24, "111111", True)

    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(4)
    p.paragraph_format.line_spacing = 1.1
    r = p.add_run("UI/UX 设计规范")
    run_font(r, BODY_FONT, 31, "111111", True)

    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(0)
    r = p.add_run("PAPER & INK   /   志愿者端 · 管理工作区 · 志愿服务智能体")
    run_font(r, BODY_FONT, 8.2, "595959", False)

    spacer(doc, 22)
    box = doc.add_table(rows=1, cols=1)
    box.alignment = WD_TABLE_ALIGNMENT.CENTER
    set_table_fixed(box, [CONTENT_CM])
    cell = box.cell(0, 0)
    set_cell_shading(cell, "F7F7F7")
    set_cell_borders(cell, {"left": ("single", 32, "111111")})
    set_cell_margins(cell, top=145, bottom=150, left=230, right=200)
    p = cell.paragraphs[0]
    p.paragraph_format.space_after = Pt(5)
    p.paragraph_format.line_spacing = 1.05
    r = p.add_run("设计主张  /  DESIGN PRINCIPLE")
    run_font(r, BODY_FONT, 8.3, "595959", True)
    p2 = cell.add_paragraph()
    p2.paragraph_format.space_after = Pt(0)
    p2.paragraph_format.line_spacing = 1.55
    r = p2.add_run(tagline)
    run_font(r, BODY_FONT, 10.8, "111111", False)

    spacer(doc, 32)
    fields = [
        ("文档版本", meta.get("文档版本", "V1.0（设计基线）")),
        ("文档状态", "设计规范定稿，进入高保真设计与实现"),
        ("编制日期", "2026 年 12 月 21 日"),
        ("适用范围", meta.get("适用范围", "产品、设计、前端、AI 应用工程、测试、运营与内容维护")),
        ("规范对象", meta.get("规范对象", "志愿者端、组织者与管理员工作区、志愿服务智能体")),
        ("设计语言", "纸墨秩序 Paper & Ink · 严格中性灰阶 · 无 emoji"),
    ]
    mt = doc.add_table(rows=len(fields), cols=2)
    mt.alignment = WD_TABLE_ALIGNMENT.CENTER
    no_table_borders(mt)
    set_table_fixed(mt, [2.8, 14.2])
    for idx, (label, value) in enumerate(fields):
        row = mt.rows[idx]
        c0, c1 = row.cells
        for c in (c0, c1):
            set_cell_margins(c, top=58, bottom=58, left=30, right=60)
            set_cell_borders(c, {"bottom": ("single", 4, "DADADA")})
        p0 = c0.paragraphs[0]
        p0.paragraph_format.space_after = Pt(0)
        p0.paragraph_format.line_spacing = 1.25
        r = p0.add_run(label)
        run_font(r, BODY_FONT, 8.8, "595959", True)
        p1 = c1.paragraphs[0]
        p1.paragraph_format.space_after = Pt(0)
        p1.paragraph_format.line_spacing = 1.30
        r = p1.add_run(value)
        run_font(r, BODY_FONT, 9.2, "111111", False)

    spacer(doc, 20)
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(0)
    r = p.add_run("益起来项目组    ·    以纸为墨，让每一次善意清楚可见")
    run_font(r, BODY_FONT, 8.0, "595959", False)

    # End cover on a new page; TOC is the first body element and has no heading bookmark.
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(0)
    p.add_run().add_break(WD_BREAK.PAGE)


def render_toc(doc: Document, entries: list[dict], page_map: dict[str, int]):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(2)
    p.paragraph_format.space_after = Pt(2)
    p.paragraph_format.line_spacing = 1.0
    r = p.add_run("CONTENTS")
    run_font(r, BODY_FONT, 8.5, "595959", True)
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(0)
    p.paragraph_format.space_after = Pt(4)
    p.paragraph_format.line_spacing = 1.15
    r = p.add_run("目录")
    run_font(r, BODY_FONT, 23, DEEP, True)
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(9)
    add_p_border(p, "bottom", color="111111", sz=7, space=7)
    r = p.add_run("点击条目可跳转至对应章节")
    run_font(r, BODY_FONT, 8.3, "666666", False)

    for e in entries:
        level = e["level"]
        top = level == 1
        p = doc.add_paragraph()
        pf = p.paragraph_format
        pf.left_indent = Cm(0.0 if top else 0.62)
        pf.first_line_indent = Cm(0)
        pf.space_before = Pt(4.2 if top else 0)
        pf.space_after = Pt(0.6 if top else 0.2)
        pf.line_spacing_rule = WD_LINE_SPACING.EXACTLY
        pf.line_spacing = Pt(16.8 if top else 14.2)
        pf.tab_stops.add_tab_stop(Cm(CONTENT_CM), WD_TAB_ALIGNMENT.RIGHT, WD_TAB_LEADER.DOTS)
        pf.keep_with_next = False
        page_no = page_map.get(e["bookmark"], "00")
        h = OxmlElement("w:hyperlink")
        h.set(qn("w:anchor"), e["bookmark"])
        h.set(qn("w:history"), "1")
        r = p.add_run(e["plain"] + "\t" + str(page_no))
        run_font(r, BODY_FONT, 10.2 if top else 8.9, "111111" if top else "333333", top, False)
        h.append(r._r)
        p._p.append(h)


# --------------------------------------------------------------------------- tables and code
def compute_widths(rows: list[list[str]], ncols: int) -> list[float]:
    weights = []
    for c in range(ncols):
        vals = [display_width(plain_text(r[c])) for r in rows[1:] if c < len(r)] + [display_width(plain_text(rows[0][c]))]
        vals.sort()
        p80 = vals[min(len(vals) - 1, int(0.8 * (len(vals) - 1)))]
        weights.append(max(5.5, min(p80, 62)) ** 0.76)
    widths = [CONTENT_CM * w / sum(weights) for w in weights]
    min_w = 1.13 if ncols >= 5 else 1.45
    max_w = 9.2
    widths = [min(max(w, min_w), max_w) for w in widths]
    # Iteratively project onto the sum-to-content-width constraint.
    for _ in range(6):
        diff = CONTENT_CM - sum(widths)
        if abs(diff) < 1e-6:
            break
        adjustable = [i for i, w in enumerate(widths) if (diff > 0 and w < max_w) or (diff < 0 and w > min_w)]
        pool = sum(widths[i] for i in adjustable)
        if not adjustable:
            break
        for i in adjustable:
            widths[i] += diff * widths[i] / pool
            widths[i] = min(max(widths[i], min_w), max_w)
    widths[-1] += CONTENT_CM - sum(widths)
    return [round(w, 3) for w in widths]


def render_table(doc: Document, rows: list[list[str]]):
    ncols = len(rows[0])
    widths = compute_widths(rows, ncols)
    size = {2: 8.8, 3: 8.4, 4: 8.0, 5: 7.6, 6: 7.25}.get(ncols, 7.1)
    table = doc.add_table(rows=len(rows), cols=ncols)
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    set_table_fixed(table, widths)
    set_table_borders(table, GRID, 4)
    for ri, rowvals in enumerate(rows):
        row = table.rows[ri]
        is_header = ri == 0
        set_row_flags(row, header=is_header, cant_split=True)
        for ci in range(ncols):
            cell = row.cells[ci]
            cell.vertical_alignment = WD_ALIGN_VERTICAL.CENTER
            if is_header:
                set_cell_shading(cell, "EFEFEF")
                set_cell_margins(cell, top=78, bottom=78, left=90, right=85)
            else:
                set_cell_shading(cell, "FFFFFF")
                set_cell_margins(cell, top=62, bottom=62, left=90, right=85)
            p = cell.paragraphs[0]
            pf = p.paragraph_format
            pf.space_before = Pt(0)
            pf.space_after = Pt(0)
            pf.first_line_indent = Cm(0)
            pf.line_spacing = 1.19 if not is_header else 1.12
            pf.widow_control = False
            text = rowvals[ci] if ci < len(rowvals) else ""
            if is_header:
                add_inline(p, text, size=size + 0.15, color="111111", bold=True, mono_color="111111", mono_shade="", mono_size=size - 0.15)
            elif ncols == 2 and ci == 0:
                # Two-column reference tables: highlight the term/key.
                if "`" in text:
                    add_inline(p, text, size=size + 0.05, color="111111", bold=False, mono_color="333333", mono_shade="EFEFEF", mono_size=size - 0.15)
                else:
                    add_inline(p, text, size=size + 0.05, color="111111", bold=True)
            else:
                add_inline(p, text, size=size, color="111111", bold=False, mono_color=BERRY, mono_shade="EFEFEF", mono_size=size - 0.35)
    spacer(doc, 5)


def render_code(doc: Document, lang: str, text: str):
    lines = [l.expandtabs(4) for l in text.split("\n")]
    ws = sorted(display_width(l) for l in lines if l.strip()) or [1]
    p95 = ws[min(len(ws) - 1, int(0.95 * (len(ws) - 1)))]
    if p95 <= 85:
        fs = 8.2
    elif p95 <= 100:
        fs = 7.9
    elif p95 <= 120:
        fs = 7.55
    else:
        fs = 7.25
    # Dense SQL schema: keep the type readable while controlling the line count.
    if lang == "sql" and len(lines) > 300:
        fs = 7.65
    table = doc.add_table(rows=1, cols=1)
    table.alignment = WD_TABLE_ALIGNMENT.CENTER
    set_table_fixed(table, [CONTENT_CM])
    cell = table.cell(0, 0)
    set_cell_shading(cell, CODE_BG)
    set_cell_borders(cell, {"top": ("single", 4, "DADADA"), "bottom": ("single", 4, "DADADA"), "right": ("single", 4, "DADADA"), "left": ("single", 20, "595959")})
    set_cell_margins(cell, top=115, bottom=110, left=155, right=115)
    for idx, line in enumerate(lines):
        p = cell.paragraphs[0] if idx == 0 else cell.add_paragraph()
        pf = p.paragraph_format
        pf.space_before = Pt(0)
        pf.space_after = Pt(0)
        pf.first_line_indent = Cm(0)
        pf.left_indent = Cm(0)
        pf.line_spacing_rule = WD_LINE_SPACING.EXACTLY
        pf.line_spacing = Pt(fs * (1.30 if lang == "sql" and len(lines) > 300 else 1.34))
        pf.widow_control = False
        # Comment-only lines get a quieter colour; code/diagrams stay high-contrast.
        stripped = line.lstrip()
        is_comment = stripped.startswith(("-- ", "// ", "# ")) or stripped in ("--", "//", "#")
        color = "666666" if is_comment else CODE_INK
        r = p.add_run(line if line else " ")
        run_font(r, MONO_FONT, fs, color, False, False)
    # Short snippets are kept on one page; the long DDL may flow across pages.
    if len(lines) <= 36:
        set_row_flags(table.rows[0], cant_split=True)
    spacer(doc, 6)


# --------------------------------------------------------------------------- renderer
def render_image(doc: Document, path: Path, alt: str):
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.space_before = Pt(5)
    p.paragraph_format.space_after = Pt(1)
    p.paragraph_format.keep_with_next = True
    run = p.add_run()
    shape = run.add_picture(str(path), width=Cm(16.45))
    try:
        shape._inline.docPr.set("descr", alt)
        shape._inline.docPr.set("title", alt)
    except Exception:
        pass


def neutralize_default_palette(path: Path):
    """Make even unused built-in styles and theme colors strictly neutral gray.

    python-docx starts from a template that carries Office's blue palette in
    styles.xml and theme1.xml. Visible UI/UX styling is already grayscale, but
    removing the latent palette keeps the package itself consistent with the
    Paper & Ink specification (R = G = B for every explicit color).
    """
    hex6 = re.compile(r"^[0-9A-Fa-f]{6}$")
    drawingml = "http://schemas.openxmlformats.org/drawingml/2006/main"

    def gray(value: str) -> str:
        r, g, b = (int(value[i:i + 2], 16) for i in (0, 2, 4))
        y = round(0.2126 * r + 0.7152 * g + 0.0722 * b)
        return f"{y:02X}" * 3

    def convert(name: str, data: bytes) -> bytes:
        root = etree.fromstring(data)
        is_theme = name.startswith("word/theme/")
        for el in root.iter():
            for key, value in list(el.attrib.items()):
                local = etree.QName(key).localname
                if is_theme:
                    if el.tag == f"{{{drawingml}}}srgbClr" and local == "val":
                        pass
                    elif el.tag == f"{{{drawingml}}}sysClr" and local == "lastClr":
                        pass
                    else:
                        continue
                elif local not in {"val", "fill", "color"}:
                    continue
                if hex6.match(value):
                    el.set(key, gray(value))
        return etree.tostring(root, xml_declaration=True, encoding="UTF-8", standalone=True)

    targets = {"word/styles.xml", "word/stylesWithEffects.xml"}
    tmp = path.with_name(path.stem + "-neutralizing.tmp")
    with ZipFile(path, "r") as src, ZipFile(tmp, "w", compression=ZIP_DEFLATED) as dst:
        for info in src.infolist():
            data = src.read(info.filename)
            if info.filename in targets or info.filename.startswith("word/theme/"):
                data = convert(info.filename, data)
            dst.writestr(info, data)
    os.replace(tmp, path)


def build(md_path: Path, out_path: Path, pages: dict[str, int], draft: bool = False):
    text = md_path.read_text(encoding="utf-8")
    meta, tagline, blocks = parse_blocks(text)
    entries = []
    for b in blocks:
        if b["kind"] == "heading" and b["level"] in (2, 3):
            entries.append({"level": b["level"] - 1, "text": b["text"], "plain": plain_text(b["text"]), "bookmark": f"_Toc_yiqilai_{len(entries) + 1:04d}"})

    doc = Document()
    sec = doc.sections[0]
    sec.orientation = WD_ORIENT.PORTRAIT
    sec.page_width = Cm(21.0)
    sec.page_height = Cm(29.7)
    sec.top_margin = Cm(2.35)
    sec.bottom_margin = Cm(2.05)
    sec.left_margin = Cm(2.1)
    sec.right_margin = Cm(1.9)
    sec.header_distance = Cm(1.0)
    sec.footer_distance = Cm(0.9)
    configure_styles(doc)
    configure_header_footer(sec)

    cp = doc.core_properties
    cp.title = "益起来 · 社区志愿服务管理助手 UI/UX 设计规范"
    cp.subject = "纸墨秩序：黑白视觉系统、组件、关键页面、智能体交互与无障碍验收"
    cp.author = "益起来项目组"
    cp.last_modified_by = "益起来项目组"
    cp.category = "UI/UX 设计规范"
    cp.keywords = "益起来; 社区志愿服务; UI/UX; 黑白设计; 设计系统; 无障碍; 两阶段确认; 志愿服务智能体"
    cp.comments = "V1.0 设计基线。严格中性灰阶、无 emoji；根据项目 Markdown 源稿生成。"
    cp.created = datetime(2026, 12, 21, 8, 0, 0)
    cp.modified = datetime(2026, 12, 21, 8, 30, 0)
    cp.revision = 1

    render_cover(doc, meta, tagline)
    render_toc(doc, entries, {} if draft else pages)

    eidx = 0
    bid = 100
    first_chapter = True
    for b in blocks:
        kind = b["kind"]
        if kind == "heading":
            level = b["level"]
            if level == 1:
                # Document H1 is represented by the cover; it is intentionally not repeated.
                continue
            p = doc.add_paragraph(style=f"Heading {level - 1}")
            if level == 2:
                if first_chapter:
                    first_chapter = False
                add_bookmark(p, entries[eidx]["bookmark"], bid)
                eidx += 1
                bid += 1
                add_inline(p, b["text"], size=20, color="111111", bold=True, mono_color="111111", mono_shade="", mono_size=18.4)
                add_p_border(p, "bottom", color="111111", sz=9, space=6)
            elif level == 3:
                add_bookmark(p, entries[eidx]["bookmark"], bid)
                eidx += 1
                bid += 1
                add_inline(p, b["text"], size=14, color="111111", bold=True, mono_color="111111", mono_shade="", mono_size=13.3)
            else:
                # Several H4 labels name a concrete state column, e.g. `registration.status`.
                # Render the code span in mono without exposing Markdown backticks in print.
                add_inline(p, b["text"], size=11.3, color="333333", bold=True, mono_color="333333", mono_shade="", mono_size=10.45)
            continue
        if kind == "paragraph":
            p = doc.add_paragraph()
            p.paragraph_format.first_line_indent = Pt(21)
            p.alignment = WD_ALIGN_PARAGRAPH.LEFT
            add_inline(p, b["text"])
        elif kind == "label":
            p = doc.add_paragraph()
            p.paragraph_format.first_line_indent = Cm(0)
            p.paragraph_format.space_before = Pt(8)
            p.paragraph_format.space_after = Pt(4)
            p.paragraph_format.keep_with_next = True
            p.paragraph_format.line_spacing = 1.35
            add_inline(p, b["text"], size=10.5, color="111111", bold=True)
        elif kind == "bullet":
            p = doc.add_paragraph()
            pf = p.paragraph_format
            pf.left_indent = Cm(0.76)
            pf.first_line_indent = Cm(-0.46)
            pf.space_before = Pt(0)
            pf.space_after = Pt(2.7)
            pf.line_spacing = 1.46
            pf.tab_stops.add_tab_stop(Cm(0.76), WD_TAB_ALIGNMENT.LEFT)
            r = p.add_run("•")
            run_font(r, BODY_FONT, 10.5, "333333", True, False)
            r = p.add_run("\t")
            run_font(r, BODY_FONT, 10.5, INK, False, False)
            add_inline(p, b["text"])
        elif kind == "ordered":
            p = doc.add_paragraph()
            pf = p.paragraph_format
            pf.left_indent = Cm(0.82)
            pf.first_line_indent = Cm(-0.62)
            pf.space_before = Pt(0)
            pf.space_after = Pt(3.0)
            pf.line_spacing = 1.46
            pf.tab_stops.add_tab_stop(Cm(0.82), WD_TAB_ALIGNMENT.LEFT)
            r = p.add_run(b["num"] + ".")
            run_font(r, BODY_FONT, 10.2, "333333", True, False)
            r = p.add_run("\t")
            run_font(r, BODY_FONT, 10.5, INK, False, False)
            add_inline(p, b["text"])
        elif kind == "quote":
            p = doc.add_paragraph()
            pf = p.paragraph_format
            pf.left_indent = Cm(0.32)
            pf.right_indent = Cm(0.18)
            pf.first_line_indent = Cm(0)
            pf.space_before = Pt(5)
            pf.space_after = Pt(7)
            pf.line_spacing = 1.42
            shade_paragraph(p, "F7F7F7")
            add_p_border(p, edges={"left": ("111111", 24, 8)})
            add_inline(p, b["text"], color="111111")
        elif kind == "table":
            render_table(doc, b["rows"])
        elif kind == "code":
            render_code(doc, b["lang"], b["text"])
        elif kind == "image":
            render_image(doc, (md_path.parent / b["path"]).resolve(), b["alt"])
        elif kind == "caption":
            p = doc.add_paragraph()
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.first_line_indent = Cm(0)
            p.paragraph_format.space_before = Pt(1)
            p.paragraph_format.space_after = Pt(9)
            p.paragraph_format.line_spacing = 1.25
            r = p.add_run(b["text"])
            run_font(r, BODY_FONT, 8.8, "595959", False, False)
        else:
            raise ValueError(f"Unhandled block kind {kind} at line {b.get('line')}")

    if eidx != len(entries):
        raise RuntimeError(f"TOC entries consumed {eidx}, expected {len(entries)}")
    if draft:
        # Coloured review marker only in draft builds.
        pass
    out_path.parent.mkdir(parents=True, exist_ok=True)
    doc.save(str(out_path))
    neutralize_default_palette(out_path)
    toc_file = out_path.with_suffix(".toc.json")
    toc_file.write_text(json.dumps(entries, ensure_ascii=False, indent=2), encoding="utf-8")
    return len(entries), len(blocks)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--markdown", type=Path, default=DEFAULT_MD)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--pages-json", type=Path)
    ap.add_argument("--draft", action="store_true")
    args = ap.parse_args()
    pages = {}
    if args.pages_json and args.pages_json.is_file():
        pages = {k: int(v) for k, v in json.loads(args.pages_json.read_text(encoding="utf-8")).items()}
    n, m = build(args.markdown, args.out, pages, draft=args.draft)
    print(f"Built {args.out} ({args.out.stat().st_size:,} bytes), {n} TOC entries, {m} Markdown blocks; page numbers={'from ' + str(args.pages_json) if pages else 'placeholders'}")
    if not args.draft and not pages:
        print("WARNING: final build without pagination map; TOC still contains placeholders.", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
