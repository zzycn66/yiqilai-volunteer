"""Static QA for the Yiqilai development document and its extraction of DDL."""
from __future__ import annotations

import argparse
import re
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_MD = ROOT / "docs" / "益起来-社区志愿服务管理助手-开发文档.md"
EXPECTED_TABLES = {
    "sys_user", "sys_role", "sys_user_role", "auth_refresh_token", "volunteer_profile",
    "community_activity", "registration", "attendance_record", "service_record",
    "attendance_correction", "service_minutes_ledger", "certificate_application",
    "audit_log", "ai_chat_session", "ai_pending_action", "ai_chat_message", "ai_tool_invocation",
}
EXPECTED_TOOLS = {
    "query_activities", "query_service_records", "register_activity", "withdraw_registration",
    "check_in_activity", "check_out_activity", "apply_service_certificate",
}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--markdown", type=Path, default=DEFAULT_MD)
    ap.add_argument("--extract-ddl", type=Path)
    args = ap.parse_args()
    text = args.markdown.read_text(encoding="utf-8")
    lines = text.splitlines()
    problems: list[str] = []

    # Split into fenced code blocks and prose; also keep start line for reporting.
    blocks: list[tuple[int, str, str]] = []
    prose: list[tuple[int, str]] = []
    i = 0
    while i < len(lines):
        m = re.match(r"^```(\w*)\s*$", lines[i])
        if m:
            start = i + 1
            lang = m.group(1)
            i += 1
            body = []
            while i < len(lines) and not lines[i].startswith("```"):
                body.append(lines[i])
                i += 1
            if i >= len(lines):
                problems.append(f"unclosed fence at line {start}")
                break
            if lines[i].strip() != "```":
                problems.append(f"unexpected closing fence at line {i + 1}")
            blocks.append((start, lang, "\n".join(body)))
            i += 1
        else:
            if lines[i].startswith("```"):
                problems.append(f"malformed fence at line {i + 1}: {lines[i]!r}")
            prose.append((i + 1, lines[i]))
            i += 1

    # Images and captions.
    images = []
    for ln, s in prose:
        for alt, target in re.findall(r"!\[([^\]]*)\]\(([^)]+)\)", s):
            path = (args.markdown.parent / target).resolve()
            images.append((ln, alt, target))
            if not path.is_file():
                problems.append(f"line {ln}: missing image {target}")
    actual_assets = {p.name for p in (args.markdown.parent / "assets").glob("*.png")}
    referenced_assets = {Path(t).name for _, _, t in images}
    if actual_assets != referenced_assets:
        problems.append(f"diagram assets mismatch: only on disk={actual_assets - referenced_assets}, only referenced={referenced_assets - actual_assets}")

    # Headings: one title, no level jumps, unique numbered headings.
    headings = []
    for ln, s in prose:
        m = re.match(r"^(#{1,4}) (.+)$", s)
        if m:
            headings.append((ln, len(m.group(1)), m.group(2).strip()))
    if sum(1 for _, lvl, _ in headings if lvl == 1) != 1:
        problems.append("document must contain exactly one H1 title")
    for prev, cur in zip(headings, headings[1:]):
        if cur[1] > prev[1] + 1:
            problems.append(f"line {cur[0]}: heading level jumps from {prev[1]} to {cur[1]}")
    numbered = [re.match(r"^(\d+(?:\.\d+)*)[. ]", title) for _, _, title in headings]
    nums = [m.group(1) for m in numbered if m]
    dup = [n for n, c in Counter(nums).items() if c > 1]
    if dup:
        problems.append(f"duplicate numbered headings: {dup}")

    # Markdown tables: consistent column count; separator present.
    tables: list[list[tuple[int, str]]] = []
    cur: list[tuple[int, str]] = []
    for ln, s in prose:
        if s.startswith("|"):
            cur.append((ln, s))
        elif cur:
            tables.append(cur)
            cur = []
    if cur:
        tables.append(cur)

    def cells(row: str) -> list[str]:
        # Keep pipes inside inline code from splitting this project's tables.
        row = re.sub(r"`[^`]*`", lambda m: m.group(0).replace("|", "¦"), row.strip())
        return [c.strip() for c in re.split(r"(?<!\\)\|", row)[1:-1]]

    for tb in tables:
        first = tb[0]
        if len(tb) < 2 or not re.match(r"^\|\s*:?-{3,}", tb[1][1]):
            problems.append(f"line {first[0]}: table missing separator row")
        width = len(cells(first[1]))
        if width < 2:
            problems.append(f"line {first[0]}: malformed table header")
        for ln, row in tb:
            if len(cells(row)) != width:
                problems.append(f"line {ln}: table has {len(cells(row))} cells, expected {width}")

    # Terminology / status-code consistency regressions.
    banned = [
        r"八张业务", r"八张.*审计", r"共\s*16\s*张", r"共 8 个工具", r"共八个工具",
        r"PII_AES_KEY_B64", r"PII_BLIND_INDEX_KEY_B64", r"expectedIdemKey", r"HTTP 202",
        r"99\.5%", r"CHECKOUT_BEFORE_EFFECTIVE_START", r"yiqilai\.(?:ai|certificate|pending)",
        r"stick(?:y|iness)", r"TBD", r"TODO", r"待补充",
    ]
    for pattern in banned:
        for ln, s in prose:
            if re.search(pattern, s, re.I):
                problems.append(f"line {ln}: residual pattern /{pattern}/: {s[:120]}")
    for ln, s in prose:
        if "spring.ai.openai.chat.options." in s and "已弃用" not in s:
            problems.append(f"line {ln}: deprecated Spring AI options prefix used outside a migration note")
    required = ["Spring Boot 4.1.4", "Spring AI 2.0.4", "MyBatis-Plus 3.5.19", "MySQL 8.4"]
    for marker in required:
        if marker not in text:
            problems.append(f"missing version baseline marker: {marker}")

    # SQL extraction and lexical/structural checks (real server execution is a separate script).
    sql_blocks = [(ln, body) for ln, lang, body in blocks if lang == "sql"]
    ddl_blocks = [(ln, body) for ln, body in sql_blocks if "CREATE TABLE sys_user" in body]
    if len(ddl_blocks) != 1:
        problems.append(f"expected one DDL block, found {len(ddl_blocks)}")
    table_names: list[str] = []
    if len(ddl_blocks) == 1:
        ddl = ddl_blocks[0][1]
        table_names = re.findall(r"CREATE TABLE\s+(?:IF NOT EXISTS\s+)?`?(\w+)`?", ddl, re.I)
        if set(table_names) != EXPECTED_TABLES or len(table_names) != len(EXPECTED_TABLES):
            problems.append(f"DDL table set mismatch: missing={EXPECTED_TABLES - set(table_names)}, extra={set(table_names) - EXPECTED_TABLES}, count={len(table_names)}")
        if "CREATE DATABASE IF NOT EXISTS yiqilai_volunteer" not in ddl:
            problems.append("DDL does not create expected isolated database yiqilai_volunteer")
        # Remove comments and quoted strings, then check delimiter pairing.
        stripped = re.sub(r"/\*.*?\*/", "", ddl, flags=re.S)
        stripped = re.sub(r"--[^\n]*", "", stripped)
        stripped = re.sub(r"'(?:''|\\.|[^'])*'", "''", stripped)
        for a, b in [("(", ")"), ("{", "}")]:
            if stripped.count(a) != stripped.count(b):
                problems.append(f"DDL unbalanced {a}{b}: {stripped.count(a)} vs {stripped.count(b)}")
        if args.extract_ddl:
            args.extract_ddl.write_text(ddl + "\n", encoding="utf-8")
    for ln, s in prose:
        if "CREATE TABLE" in s and not s.lstrip().startswith("|"):
            problems.append(f"line {ln}: CREATE TABLE outside SQL fence")

    # Tool count / names from backticked tool names across prose and code.
    found_tools = {name for name in EXPECTED_TOOLS if re.search(rf"\b{name}\b", text)}
    if found_tools != EXPECTED_TOOLS:
        problems.append(f"missing tool names: {EXPECTED_TOOLS - found_tools}")

    # Report.
    langs = Counter(lang for _, lang, _ in blocks)
    print(f"Markdown: {args.markdown}")
    print(f"Lines: {len(lines)}; characters: {len(text)}; H1-H4 headings: {len(headings)}; code blocks: {len(blocks)} {dict(langs)}")
    print(f"Markdown tables: {len(tables)}; rows checked: {sum(len(t) for t in tables)}; images: {len(images)}; SQL blocks: {len(sql_blocks)}")
    if table_names:
        print(f"DDL tables ({len(table_names)}): {', '.join(table_names)}")
    for ln, alt, target in images:
        print(f"  image line {ln}: {alt} -> {target}")
    if problems:
        print(f"FAILED: {len(problems)} issue(s)")
        for p in problems:
            print("  -", p)
        return 1
    print("PASS: fences/headings/tables/images/tool names/terminology/DDL structure are consistent.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
