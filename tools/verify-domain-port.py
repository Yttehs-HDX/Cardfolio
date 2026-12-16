#!/usr/bin/env python3
"""Verify the wallet/domain KMP port without running Gradle."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = Path("app/src") / "{source}" / "kotlin/com/shettydev/cardfolio"
OLD_FILES = [
    "WalletModels.kt",
    "CardBalanceAggregation.kt",
    "finance/AccountBindingRepository.kt",
    "finance/BalanceCalculator.kt",
    "finance/BalanceEventRepository.kt",
    "finance/BalanceManagement.kt",
    "finance/BalanceProvider.kt",
    "finance/BindingConflicts.kt",
    "finance/FinanceExceptions.kt",
    "finance/FinanceModels.kt",
    "finance/FinancialAccountRepository.kt",
    "finance/ManualBalanceProvider.kt",
    "finance/Money.kt",
    "finance/ProfileBalanceSummary.kt",
    "finance/data/FinanceDao.kt",
    "finance/data/FinanceEntities.kt",
    "finance/data/FinanceMappers.kt",
    "finance/data/ProfileGuard.kt",
    "finance/data/RoomAccountBindingRepository.kt",
    "finance/data/RoomBalanceEventRepository.kt",
    "finance/data/RoomFinancialAccountRepository.kt",
]
FORBIDDEN_IMPORT = re.compile(
    r"^(?:import|package)\s+(?:android\.|java\.|javax\.|com\.google\.gson)", re.MULTILINE
)
OLD_RESOURCE = re.compile(r"\bR\.(?:string|plurals)\b")


def source_path(source: str, relative: str) -> Path:
    return ROOT / str(PACKAGE).format(source=source) / relative


def exec_sql(source: str) -> list[str]:
    statements: list[str] = []
    marker = "db.execSQL("
    cursor = 0
    while True:
        start = source.find(marker, cursor)
        if start < 0:
            return statements
        index = start + len(marker)
        depth = 1
        quoted = False
        escaped = False
        while index < len(source) and depth:
            char = source[index]
            if quoted:
                if escaped:
                    escaped = False
                elif char == "\\":
                    escaped = True
                elif char == '"':
                    quoted = False
            elif char == '"':
                quoted = True
            elif char == "(":
                depth += 1
            elif char == ")":
                depth -= 1
            index += 1
        if depth:
            raise ValueError("unterminated db.execSQL call")
        expression = source[start + len(marker) : index - 1]
        literals = re.findall(r'"(?:\\.|[^"\\])*"', expression)
        statements.append("".join(json.loads(literal) for literal in literals))
        cursor = index


def verify() -> list[str]:
    checks: list[str] = []
    for relative in OLD_FILES:
        common = source_path("commonMain", relative)
        android = source_path("androidMain", relative)
        if not common.is_file():
            raise AssertionError(f"missing common source: {common.relative_to(ROOT)}")
        if android.exists():
            raise AssertionError(f"legacy Android source remains: {android.relative_to(ROOT)}")
        text = common.read_text()
        if FORBIDDEN_IMPORT.search(text):
            raise AssertionError(f"forbidden platform import in {relative}")
        if OLD_RESOURCE.search(text):
            raise AssertionError(f"legacy resource bridge in {relative}")
        checks.append(f"common source clean: {relative}")

    baseline = json.loads(Path(__file__).with_name("wallet-schema-22-baseline.json").read_text())
    new_database = source_path("commonMain", "WalletData.kt").read_text()
    if "internal const val WALLET_SCHEMA_VERSION = 23" not in new_database:
        raise AssertionError("wallet schema version changed")
    if "@ConstructedBy(WalletDatabaseConstructor::class)" not in new_database:
        raise AssertionError("Room KMP constructor annotation missing")
    if "expect object WalletDatabaseConstructor : RoomDatabaseConstructor<WalletDatabase>" not in new_database:
        raise AssertionError("Room KMP constructor expectation missing")
    old_sql = baseline["sql"]
    new_sql = exec_sql(new_database.split("val MIGRATION_22_23", 1)[0])
    if old_sql != new_sql:
        for index, (old, new) in enumerate(zip(old_sql, new_sql), start=1):
            if old != new:
                raise AssertionError(f"migration SQL {index} changed:\nold={old}\nnew={new}")
        raise AssertionError(f"migration SQL count changed: {len(old_sql)} -> {len(new_sql)}")
    old_tables = baseline["tables"]
    new_tables = re.findall(r'@Entity\(tableName = "([^"]+)"', new_database)
    exclusions = {"account_total_exclusions", "remote_total_exclusions"}
    if old_tables != [table for table in new_tables if table not in exclusions]:
        raise AssertionError(f"wallet entity tables changed: {old_tables} -> {new_tables}")
    schemas = ROOT / "app/schemas/com.shettydev.cardfolio.WalletDatabase"
    previous = json.loads((schemas / "22.json").read_text())["database"]
    current = json.loads((schemas / "23.json").read_text())["database"]
    if current["version"] != 23:
        raise AssertionError("checked-in schema is not version 23")
    tables = {entity["tableName"]: entity for entity in current["entities"]}
    for entity in previous["entities"]:
        if tables.pop(entity["tableName"]) != entity:
            raise AssertionError(f"existing table changed: {entity['tableName']}")
    if set(tables) != exclusions:
        raise AssertionError(f"unexpected new tables: {set(tables)}")
    checks.extend(
        [
            f"migration SQL unchanged: {len(new_sql)} statements",
            "wallet entity tables unchanged",
            "Room schema 23 adds only account exclusions",
        ]
    )
    return checks


def self_test() -> None:
    sample = 'db.execSQL("ALTER TABLE x ADD COLUMN y TEXT")\n'
    assert exec_sql(sample) == ["ALTER TABLE x ADD COLUMN y TEXT"]
    assert FORBIDDEN_IMPORT.search("import java.util.Locale")
    assert OLD_RESOURCE.search("R.string.error")
    assert exec_sql(sample) != exec_sql('db.execSQL("ALTER TABLE x ADD COLUMN z TEXT")')
    print("self-test passed: SQL parser and forbidden-pattern controls detect seeded mismatches")


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        self_test()
    for result in verify():
        print(f"PASS {result}")
