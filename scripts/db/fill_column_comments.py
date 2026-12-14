#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
补齐 interviewmaster 库的字段中文注释 / 会话运行状态字段。

执行 sql/2026-12-12_add_runtime_state_and_column_comments.sql（幂等），
并在执行前后打印一份「字段注释体检报告」。

用法：
  export SPRING_DATASOURCE_PASSWORD='***'
  python scripts/db/fill_column_comments.py

  # 或显式传参
  python scripts/db/fill_column_comments.py --password '***' --host 106.53.9.56

  # 不连库，只检查脚本解析是否正确
  python scripts/db/fill_column_comments.py --dry-run
"""
from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

try:
    import pymysql
except ImportError:  # pragma: no cover
    sys.exit("缺少依赖：pip install pymysql")

SQL_FILE = Path(__file__).resolve().parents[2] / "sql" / "2026-12-12_add_runtime_state_and_column_comments.sql"
TARGET_COLUMNS = ("runtime_state_json", "report_advice_json")
TARGET_TABLE = "im_interview_session"


def split_statements(text: str) -> list[str]:
    """按 DELIMITER 切分 MySQL 脚本。

    字符级状态机：正确跳过字符串、反引号标识符、-- / # 行注释与 /* */ 块注释，
    因此同一行的多条语句（如 PREPARE/EXECUTE/DEALLOCATE）也能切开，
    而 DELIMITER $$ 包裹的存储过程体会被整体保留。
    """
    stmts: list[str] = []
    buf: list[str] = []
    delim = ";"
    i, n = 0, len(text)
    quote = ""          # ' " ` 之一
    line_comment = False
    block_comment = False
    line_start = True   # 用于识别行首的 DELIMITER 指令

    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""

        # 行首的 DELIMITER 指令（不进入 buffer）
        if line_start and not quote and not block_comment:
            j = i
            while j < n and text[j] in " \t":
                j += 1
            if text[j:j + 9].upper() == "DELIMITER":
                k = text.find("\n", j)
                if k == -1:
                    k = n
                token = text[j + 9:k].strip()
                if token:
                    delim = token
                buf.clear()          # 丢弃已经积累的空行/注释
                i = k + 1
                line_start = True
                line_comment = False
                continue

        if line_comment:
            buf.append(ch)
            if ch == "\n":
                line_comment = False
                line_start = True
            i += 1
            continue

        if block_comment:
            buf.append(ch)
            if ch == "*" and nxt == "/":
                buf.append(nxt)
                i += 2
                block_comment = False
                continue
            i += 1
            continue

        if quote:
            buf.append(ch)
            if ch == "\\" and quote != "`" and i + 1 < n:
                buf.append(nxt)
                i += 2
                continue
            if ch == quote:
                if nxt == quote:          # '' / "" 转义
                    buf.append(nxt)
                    i += 2
                    continue
                quote = ""
            i += 1
            continue

        # 非引用、非注释状态
        if ch in "'\"`":
            quote = ch
            buf.append(ch)
            i += 1
            line_start = False
            continue
        if ch == "-" and nxt == "-" and (i + 2 >= n or text[i + 2] in " \t\r\n"):
            line_comment = True
            buf.append(ch)
            i += 1
            continue
        if ch == "#":
            line_comment = True
            buf.append(ch)
            i += 1
            continue
        if ch == "/" and nxt == "*":
            block_comment = True
            buf.append(ch)
            i += 1
            continue

        if text.startswith(delim, i):
            _push(stmts, "".join(buf))
            buf.clear()
            i += len(delim)
            line_start = False
            continue

        buf.append(ch)
        line_start = ch == "\n"
        i += 1

    _push(stmts, "".join(buf))
    return stmts


def _push(stmts: list[str], raw: str) -> None:
    stmt = raw.strip()
    if not stmt:
        return
    for line in stmt.splitlines():
        s = line.strip()
        if s and not s.startswith("--") and not s.startswith("#") and not s.startswith("/*"):
            stmts.append(stmt)
            return


def collect_stats(cur) -> dict:
    cur.execute(
        """
        SELECT TABLE_NAME, COLUMN_NAME
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME NOT LIKE '%%tmp%%'
           AND (COLUMN_COMMENT IS NULL OR COLUMN_COMMENT = '')
           AND EXTRA NOT LIKE '%%GENERATED%%'
         ORDER BY TABLE_NAME, ORDINAL_POSITION
        """
    )
    missing = cur.fetchall()

    cur.execute(
        """
        SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = %s
           AND COLUMN_NAME IN (%s, %s)
         ORDER BY ORDINAL_POSITION
        """,
        (TARGET_TABLE,) + TARGET_COLUMNS,
    )
    targets = cur.fetchall()

    cur.execute(
        "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
    )
    total = cur.fetchone()[0]
    return {"missing": missing, "targets": targets, "total": total}


def print_stats(title: str, stats: dict) -> None:
    print(f"\n== {title} ==")
    print(f"字段总数：{stats['total']}，缺注释：{len(stats['missing'])}")
    for name, col_type, nullable, comment in stats["targets"]:
        state = "存在" if comment is not None else "缺失"
        print(f"  {name:<20} {col_type:<10} NULL={nullable:<3} [{state}] {comment or ''}")
    if stats["missing"]:
        by_table: dict[str, list[str]] = {}
        for table, col in stats["missing"]:
            by_table.setdefault(table, []).append(col)
        for table, cols in sorted(by_table.items()):
            print(f"  - {table}: {', '.join(cols)}")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="106.53.9.56")
    ap.add_argument("--port", type=int, default=3306)
    ap.add_argument("--user", default="InterviewMaster")
    ap.add_argument("--password", default=os.getenv("SPRING_DATASOURCE_PASSWORD"))
    ap.add_argument("--database", default="interviewmaster")
    ap.add_argument("--sql", default=str(SQL_FILE))
    ap.add_argument("--dry-run", action="store_true", help="只解析脚本，不连接数据库")
    args = ap.parse_args()

    script = Path(args.sql)
    if not script.is_file():
        return f"找不到脚本：{script}"  # type: ignore[return-value]
    statements = split_statements(script.read_text(encoding="utf-8"))
    print(f"脚本解析：{len(statements)} 条语句（含存储过程 1 条）")

    if args.dry_run:
        for i, stmt in enumerate(statements, 1):
            head = " ".join(stmt.split())[:90]
            print(f"  [{i:02d}] {head}")
        return 0

    if not args.password:
        return "未提供密码：设置 SPRING_DATASOURCE_PASSWORD 或传 --password"  # type: ignore[return-value]

    conn = pymysql.connect(
        host=args.host,
        port=args.port,
        user=args.user,
        password=args.password,
        database=args.database,
        charset="utf8mb4",
        autocommit=True,
        connect_timeout=25,
    )
    try:
        with conn.cursor() as cur:
            print_stats("执行前", collect_stats(cur))

            for i, stmt in enumerate(statements, 1):
                try:
                    cur.execute(stmt)
                    while cur.nextset():
                        pass
                except Exception as exc:  # noqa: BLE001
                    head = " ".join(stmt.split())[:120]
                    print(f"\n[{i}/{len(statements)}] 失败：{head}\n  -> {exc}")
                    return 1
                print(f"[{i}/{len(statements)}] OK")

            stats = collect_stats(cur)
            print_stats("执行后", stats)
            if stats["missing"]:
                print("\n提示：仍缺注释的字段命中兜底规则，可补充到字典后重跑。")
            else:
                print("\n全部字段均已具备中文注释。")
    finally:
        conn.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
