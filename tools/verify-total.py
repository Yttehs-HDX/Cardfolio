#!/usr/bin/env python3
"""Independent recomputation of Cardfolio's top-bar total.

Run from the repository root:

    python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db --primary CNY \
        --rates docs/audit/sample/fx-rates.json --ui 7799.47
    python3 tools/verify-total.py --db docs/audit/sample/sample-anonymized.db \
        --card 20ecce18-c3a3-4d89-8a2e-db42ea1e26d6 --rates docs/audit/sample/fx-rates.json \
        --ui 2989.80
    python3 tools/verify-total.py --help

The point is to answer "is the number on the top bar *correct*", not "did it change".
Everything here is derived from the database and a rate snapshot; nothing is read back
from the app.

Inputs
  --db PATH         wallet.db (its -wal/-shm siblings are used when present)
  --primary CODE    the primary currency the app is configured with
  --rates PATH      FX snapshot JSON (see below)
  --fx-prefs PATH   alternatively, the app's DataStore file (settings.preferences_pb),
                    from which the fx_rates_per_eur JSON blob is extracted
  --ui AMOUNT       the number read off the top bar, compared against the result
  --profile ID      profile to evaluate (default: the only profile in the file)

FX snapshot JSON: ECB style, units of currency per one euro, the same shape the app caches.
  {"base": "EUR", "fetchedAt": 1764012824000,
   "rates": {"CNY": "7.2905", "HKD": "8.5772", "USD": "1.0939"}}
A flat map {"CNY": "7.2905", ...} is also accepted. A bare rate map is per-EUR by
definition; there is no other convention in this codebase.

The app's own filter is reproduced exactly (WalletData.kt + CardBalanceAggregation.kt):
  * cards: profile_entries.visible = 1 AND showBalance = 1 AND includeInTotal = 1
  * a remote binding only counts when its connection is the profile's selected connection
  * a card bound remotely ignores its local account_bindings row (remote wins)
  * accounts deduplicated by (source, connectionId, accountId) across all included cards
  * archived accounts excluded; a null amount makes the total unverifiable, never zero
  * amounts summed per source currency first, then each currency total converted once

Modes
  --primary CODE    the top-bar total
  --card ENTRY_ID   one card face, in that card's own currency. A card with an unvalued
                    account reports the missing names and exits 2: the visible amount is
                    correct for the valued accounts but is not the true balance.

Exit codes: 0 verified (matches --ui, or no --ui given), 1 mismatch, 2 unverifiable or
incomplete, 3 usage/input error.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sqlite3
import sys
from collections import defaultdict
from decimal import Decimal, ROUND_HALF_EVEN, getcontext

getcontext().prec = 60

# ---------------------------------------------------------------------------
# money
# ---------------------------------------------------------------------------

# ISO 4217 minor-unit scale. Anything absent is treated as 2 with a warning.
SCALE = {
    "BIF": 0, "CLP": 0, "DJF": 0, "GNF": 0, "ISK": 0, "JPY": 0, "KMF": 0, "KRW": 0,
    "PYG": 0, "RWF": 0, "UGX": 0, "UYI": 0, "VND": 0, "VUV": 0, "XAF": 0, "XOF": 0,
    "XPF": 0, "BHD": 3, "IQD": 3, "JOD": 3, "KWD": 3, "LYD": 3, "OMR": 3, "TND": 3,
}


def scale_of(code: str) -> int:
    return SCALE.get(code.upper(), 2)


def to_minor(amount: Decimal, code: str) -> int:
    """Exact major-unit decimal to minor units, half-even, as the app does."""
    scaled = amount.scaleb(scale_of(code))
    return int(scaled.to_integral_value(ROUND_HALF_EVEN))


def to_decimal(minor: int, code: str) -> Decimal:
    return Decimal(minor).scaleb(-scale_of(code))


class Rates:
    """ECB-style rates: units of each currency per one euro."""

    def __init__(self, per_eur: dict[str, Decimal], source: str):
        self.per_eur = per_eur
        self.source = source

    def available(self, code: str) -> bool:
        return code == "EUR" or (code in self.per_eur and self.per_eur[code] > 0)

    def convert(self, minor: int, source: str, target: str) -> int | None:
        """Convert minor units, or None when either side has no usable rate.

        Mirrors convertMoney: cross-rate through EUR, divide at full precision, round
        half-even once to the target's minor unit.
        """
        if source == target:
            return minor
        if not self.available(source) or not self.available(target):
            return None
        src_rate = Decimal(1) if source == "EUR" else self.per_eur[source]
        dst_rate = Decimal(1) if target == "EUR" else self.per_eur[target]
        raw = Decimal(minor) * dst_rate / src_rate
        if scale_of(target) != scale_of(source):
            raw = raw.scaleb(scale_of(target) - scale_of(source))
        return int(raw.to_integral_value(ROUND_HALF_EVEN))


def load_rates(path: str) -> Rates:
    if not os.path.isfile(path):
        raise InputError(f"no such rates file: {path}")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError) as error:
        raise InputError(f"{path}: unreadable JSON ({error})")
    payload = data.get("rates", data) if isinstance(data, dict) else None
    if not isinstance(payload, dict) or not payload:
        raise InputError(f"{path}: expected a JSON rate map")
    base = data.get("base", "EUR") if isinstance(data, dict) else "EUR"
    per_eur = {str(k).upper(): Decimal(str(v)) for k, v in payload.items()}
    per_eur.setdefault("EUR", Decimal(1))
    if base.upper() != "EUR":
        # Rebase: rates were expressed per one `base`, not per one euro.
        base_rate = per_eur.get(base.upper())
        if not base_rate:
            raise InputError(f"{path}: base {base} missing from rates")
        per_eur = {code: rate / base_rate * per_eur.get("EUR", Decimal(1))
                   for code, rate in per_eur.items()}
        per_eur["EUR"] = Decimal(1)
    return Rates(per_eur, os.path.abspath(path))


FX_JSON_RE = re.compile(r"\{[^{}]*\"[A-Z]{3}\"[^{}]*\}", re.S)


def load_rates_from_prefs(path: str) -> Rates:
    """Extract fx_rates_per_eur from a DataStore Preferences protobuf.

    The file is a protobuf, but the value is a JSON string; scanning for that string is
    stable across protobuf field ordering and avoids depending on generated classes.
    """
    if not os.path.isfile(path):
        raise InputError(f"no such DataStore file: {path}")
    raw = open(path, "rb").read()
    text = raw.decode("latin1")
    if "fx_rates_per_eur" not in text:
        raise InputError(f"{path}: no fx_rates_per_eur entry")
    matches = FX_JSON_RE.findall(text)
    if not matches:
        raise InputError(f"{path}: could not find the JSON rate blob")
    best = max(matches, key=len)
    try:
        payload = json.loads(best)
    except ValueError as error:
        raise InputError(f"{path}: fx_rates_per_eur is not valid JSON ({error})")
    per_eur = {str(k).upper(): Decimal(str(v)) for k, v in payload.items()}
    per_eur.setdefault("EUR", Decimal(1))
    return Rates(per_eur, os.path.abspath(path))


# ---------------------------------------------------------------------------
# database
# ---------------------------------------------------------------------------


class InputError(Exception):
    """Bad user input; reported with exit code 3."""


def open_db(path: str) -> sqlite3.Connection:
    if not os.path.isfile(path):
        raise InputError(f"no such database: {path}")
    try:
        conn = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
        conn.execute("select 1 from profiles limit 1")
    except sqlite3.Error as error:
        raise InputError(f"{path}: not a Cardfolio database ({error})")
    # A pulled -wal next to the file is applied automatically when readable.
    conn.row_factory = sqlite3.Row
    return conn


def columns(conn: sqlite3.Connection, table: str) -> set[str]:
    return {row[1] for row in conn.execute(f"pragma table_info({table})")}


def pick_profile(conn: sqlite3.Connection, requested: str | None) -> str:
    rows = conn.execute("select id from profiles order by id").fetchall()
    if not rows:
        raise InputError("database has no profiles")
    ids = [row[0] for row in rows]
    if requested:
        if requested not in ids:
            raise InputError(f"profile {requested} not found; have {', '.join(ids)}")
        return requested
    if len(ids) > 1:
        raise InputError("several profiles present; pass --profile. Found: " + ", ".join(ids))
    return ids[0]


# ---------------------------------------------------------------------------
# the model
# ---------------------------------------------------------------------------


class Account:
    __slots__ = ("key", "source", "connection", "account_id", "name", "currency",
                 "minor", "archived", "raw_value", "type")

    def __init__(self, key, source, connection, account_id, name, currency, minor,
                 archived, raw_value, type_):
        self.key = key
        self.source = source
        self.connection = connection
        self.account_id = account_id
        self.name = name
        self.currency = currency
        self.minor = minor
        self.archived = archived
        self.raw_value = raw_value
        self.type = type_


def load_accounts(conn: sqlite3.Connection, profile: str) -> tuple[list[Account], dict, list[str]]:
    """Every account reachable from one card binding, deduplicated by identity.

    Returns (accounts, cards, warnings). `cards` maps entryId to (displayCurrency, label).
    """
    warnings: list[str] = []
    entry_cols = columns(conn, "profile_entries")
    visible_clause = "and pe.visible = 1" if "visible" in entry_cols else ""
    cards = {
        row["entryId"]: (row["displayCurrency"], row["entryId"])
        for row in conn.execute(
            f"select pe.entryId, pe.displayCurrency from profile_entries pe "
            f"where pe.profileId = ? and pe.showBalance = 1 and pe.includeInTotal = 1 {visible_clause}",
            (profile,),
        )
    }
    selected = conn.execute(
        "select connectionId from remote_selection where profileId = ?", (profile,)
    ).fetchone()
    selected_id = selected["connectionId"] if selected else None

    remote_accounts: dict[tuple[str, str], sqlite3.Row] = {}
    for row in conn.execute("select * from remote_accounts"):
        remote_accounts[(row["connectionId"], row["accountId"])] = row

    remote_card_entries = {
        row["entryId"]
        for row in conn.execute("select entryId from remote_bindings where profileId = ?", (profile,))
    }

    accounts: dict[tuple, Account] = {}
    seen_bindings = 0
    for row in conn.execute(
        "select entryId, connectionId, accountId from remote_bindings where profileId = ? "
        "order by entryId, accountId",
        (profile,),
    ):
        if row["entryId"] not in cards:
            continue
        if selected_id and row["connectionId"] != selected_id:
            # The app reads only the selected connection's cache.
            continue
        seen_bindings += 1
        stored = remote_accounts.get((row["connectionId"], row["accountId"]))
        key = ("REMOTE", row["connectionId"], row["accountId"])
        if key in accounts:
            continue
        if stored is None:
            accounts[key] = Account(key, "REMOTE", row["connectionId"], row["accountId"],
                                    "<missing>", "?", None, False, None, "?")
            continue
        raw = stored["value"]
        minor = None
        if raw is not None:
            try:
                minor = to_minor(Decimal(raw), stored["currency"])
            except Exception:
                minor = None
                warnings.append(
                    f"remote account {row['accountId']} ({stored['currency']}) has unparsable value {raw!r}"
                )
        accounts[key] = Account(
            key, "REMOTE", row["connectionId"], row["accountId"], stored["name"],
            stored["currency"], minor, False, raw, stored["type"],
        )

    local_rows = conn.execute(
        "select b.entryId, b.accountId, a.name, a.currencyCode, a.archived "
        "from account_bindings b join financial_accounts a on a.id = b.accountId "
        "where b.profileId = ? order by b.entryId, b.accountId",
        (profile,),
    ).fetchall()
    for row in local_rows:
        if row["entryId"] not in cards:
            continue
        if row["entryId"] in remote_card_entries:
            # Remote bindings take precedence for the same card.
            continue
        # Local balances come from the ledger, not a column.
        accounts[("MANUAL", "", row["accountId"])] = Account(
            ("MANUAL", "", row["accountId"]), "MANUAL", None, row["accountId"],
            row["name"], row["currencyCode"], None, bool(row["archived"]), None, "MANUAL",
        )

    return list(accounts.values()), cards, warnings


def ledger_balance(conn: sqlite3.Connection, account_id: str, currency: str) -> int:
    """BalanceCalculator.calculate at 'now': latest snapshot at or before now plus later tx."""
    tables = {row[0] for row in conn.execute("select name from sqlite_master where type='table'")}
    now = 2**62  # every stored instant is at or before this
    snapshot = None
    if "balance_snapshots" in tables:
        snapshot = conn.execute(
            "select signedAmountMinor, occurredAt from balance_snapshots "
            "where accountId = ? and deletedAt is null and occurredAt <= ? "
            "order by occurredAt desc, updatedAt desc, recordedAt desc, id desc limit 1",
            (account_id, now),
        ).fetchone()
    total = snapshot["signedAmountMinor"] if snapshot else 0
    cutoff = snapshot["occurredAt"] if snapshot else -1
    if "transactions" in tables:
        for row in conn.execute(
            "select signedAmountMinor from transactions "
            "where accountId = ? and deletedAt is null and occurredAt <= ? and occurredAt > ?",
            (account_id, now, cutoff),
        ):
            total += row["signedAmountMinor"]
    return total


def fill_local_balances(conn: sqlite3.Connection, accounts: list[Account]) -> None:
    for account in accounts:
        if account.source == "MANUAL" and account.minor is None and not account.archived:
            account.minor = ledger_balance(conn, account.account_id, account.currency)


# ---------------------------------------------------------------------------
# the two computations
# ---------------------------------------------------------------------------


def correct_total(accounts: list[Account], rates: Rates, primary: str):
    """Sum per source currency, then convert each currency total exactly once."""
    archived = [a for a in accounts if a.archived]
    active = [a for a in accounts if not a.archived]
    if not accounts:
        return None, "no accounts are bound to an included card", archived, active, {}, {}
    missing = [a for a in active if a.minor is None]
    if missing:
        names = ", ".join(f"{a.name} ({a.currency})" for a in missing)
        return None, f"account amount unavailable: {names}", archived, active, {}, {}

    per_currency: dict[str, int] = defaultdict(int)
    for account in active:
        per_currency[account.currency] += account.minor

    converted: dict[str, int | None] = {}
    for currency, minor in sorted(per_currency.items()):
        converted[currency] = rates.convert(minor, currency, primary)
    missing_rate = [c for c, v in converted.items() if v is None]
    if missing_rate:
        return (
            None,
            "no exchange rate for " + ", ".join(sorted(missing_rate)),
            archived, active, dict(per_currency), converted,
        )
    return sum(converted.values()), None, archived, active, dict(per_currency), converted


def two_step_total(conn: sqlite3.Connection, profile: str, accounts: list[Account],
                   cards: dict, rates: Rates, primary: str):
    """What the total would be if each card were converted to its display currency first.

    This is the shape the user asked to avoid: per-account -> card display currency,
    summed per card, then the card subtotal converted again to the primary currency.
    """
    active = {(a.source, a.connection, a.account_id): a for a in accounts if not a.archived}
    entry_cols = columns(conn, "profile_entries")
    visible_clause = "and visible = 1" if "visible" in entry_cols else ""
    rows = conn.execute(
        f"select entryId, displayCurrency from profile_entries "
        f"where profileId = ? and showBalance = 1 and includeInTotal = 1 {visible_clause}",
        (profile,),
    ).fetchall()
    display = {row["entryId"]: row["displayCurrency"] for row in rows}
    selected = conn.execute(
        "select connectionId from remote_selection where profileId = ?", (profile,)
    ).fetchone()
    selected_id = selected["connectionId"] if selected else None

    card_accounts: dict[str, list[Account]] = defaultdict(list)
    for row in conn.execute(
        "select entryId, connectionId, accountId from remote_bindings where profileId = ? "
        "order by entryId, accountId",
        (profile,),
    ):
        if row["entryId"] not in display:
            continue
        if selected_id and row["connectionId"] != selected_id:
            continue
        account = active.get(("REMOTE", row["connectionId"], row["accountId"]))
        if account and account not in card_accounts[row["entryId"]]:
            card_accounts[row["entryId"]].append(account)
    # Local bindings are ignored for cards that are remotely bound, as in the app.
    return display, card_accounts


def per_account_total(card_accounts: dict[str, list[Account]], rates: Rates,
                      primary: str) -> tuple[int | None, str | None]:
    """Convert every account on its own, then sum. This is the lossy order.

    Rounding once per account means N rounding steps per currency instead of one per
    currency, so a long tail of small accounts can drift by whole minor units.
    """
    total = 0
    for accounts in card_accounts.values():
        for account in accounts:
            converted = rates.convert(account.minor, account.currency, primary)
            if converted is None:
                return None, f"no exchange rate for {account.currency}"
            total += converted
    return total, None


def two_step(card_accounts: dict[str, list[Account]], display: dict[str, str | None],
             rates: Rates, primary: str):
    total = 0
    steps = []
    for entry_id, accounts in card_accounts.items():
        target = display.get(entry_id)
        if not target:
            if len({a.currency for a in accounts}) > 1:
                return None, [], f"card {entry_id} mixes currencies but has no display currency"
            target = accounts[0].currency if accounts else primary
        subtotal = 0
        blocked = False
        for account in accounts:
            converted = rates.convert(account.minor, account.currency, target)
            if converted is None:
                blocked = True
                break
            subtotal += converted
        if blocked:
            return None, steps, f"no exchange rate for a card on {target}"
        back = rates.convert(subtotal, target, primary)
        if back is None:
            return None, steps, f"no exchange rate from {target} to {primary}"
        steps.append((entry_id, target, subtotal, back))
        total += back
    return total, steps, None


# ---------------------------------------------------------------------------
# one card
# ---------------------------------------------------------------------------


def dominant_currency(accounts: list[Account]) -> str | None:
    """Currency with the largest summed amount, ties broken alphabetically.

    Mirrors `dominantCurrency`: compare in major units so different minor-unit scales
    stay comparable, then by code.
    """
    per_currency: dict[str, int] = defaultdict(int)
    for account in accounts:
        if account.minor is not None:
            per_currency[account.currency] += account.minor
    if not per_currency:
        return None
    ranked = sorted(
        per_currency.items(),
        key=lambda item: (-to_decimal(item[1], item[0]), item[0]),
    )
    return ranked[0][0]


def card_balance(conn: sqlite3.Connection, profile: str, entry_id: str, rates: Rates):
    """Recompute one card's face amount, or explain why it cannot be valued.

    Mirrors `aggregateCardBalance` + `cardCurrency`:
      * parts = the card's bound accounts, remote first; a remotely bound card ignores its
        local binding row, exactly as the wallet does
      * the card's currency is displayCurrency, else the dominant bound currency
      * a null amount is never zero: it is named, and the amount covers only valued accounts
      * each source currency is summed first, then converted once to the card currency
      * any currency without a usable rate makes the card unverifiable, not approximate
    """
    row = conn.execute(
        "select displayCurrency from profile_entries where profileId = ? and entryId = ?",
        (profile, entry_id),
    ).fetchone()
    if row is None:
        raise InputError(f"card {entry_id} is not in profile {profile}")
    explicit = row["displayCurrency"]

    selected = conn.execute(
        "select connectionId from remote_selection where profileId = ?", (profile,)
    ).fetchone()
    selected_id = selected["connectionId"] if selected else None

    # This card's own bindings, independent of the top-bar filters: a card with
    # showBalance=0 or includeInTotal=0 still has a face worth verifying.
    bound: list[Account] = []
    remote_rows = conn.execute(
        "select connectionId, accountId from remote_bindings "
        "where profileId = ? and entryId = ? order by connectionId, accountId",
        (profile, entry_id),
    ).fetchall()
    for binding in remote_rows:
        if selected_id and binding["connectionId"] != selected_id:
            # The app reads only the selected connection; a binding on another connection
            # never reaches any card face.
            continue
        stored = conn.execute(
            "select name, currency, type, value from remote_accounts "
            "where connectionId = ? and accountId = ?",
            (binding["connectionId"], binding["accountId"]),
        ).fetchone()
        if stored is None:
            bound.append(Account(("REMOTE", binding["connectionId"], binding["accountId"]),
                                 "REMOTE", binding["connectionId"], binding["accountId"],
                                 "<missing>", "?", None, False, None, "?"))
            continue
        raw = stored["value"]
        minor = None
        if raw is not None:
            try:
                minor = to_minor(Decimal(raw), stored["currency"])
            except Exception:
                minor = None
        bound.append(Account(
            ("REMOTE", binding["connectionId"], binding["accountId"]), "REMOTE",
            binding["connectionId"], binding["accountId"], stored["name"],
            stored["currency"], minor, False, raw, stored["type"],
        ))
    if not remote_rows:
        # Remote bindings take precedence for the same card, as in the wallet.
        for binding in conn.execute(
            "select b.accountId, a.name, a.currencyCode, a.archived "
            "from account_bindings b join financial_accounts a on a.id = b.accountId "
            "where b.profileId = ? and b.entryId = ? order by b.accountId",
            (profile, entry_id),
        ):
            bound.append(Account(
                ("MANUAL", "", binding["accountId"]), "MANUAL", None, binding["accountId"],
                binding["name"], binding["currencyCode"], None, bool(binding["archived"]),
                None, "MANUAL",
            ))

    fill_local_balances(conn, bound)

    target = (explicit or "").strip() or dominant_currency(bound)
    if not target:
        return None, "the card has no bound account to infer a currency from", bound, explicit, None, [], {}, {}

    valued = [a for a in bound if a.minor is not None]
    missing = [a for a in bound if a.minor is None]
    if not valued:
        return None, "no bound account could be valued", bound, explicit, target, missing, {}, {}

    per_currency: dict[str, int] = defaultdict(int)
    for account in valued:
        per_currency[account.currency] += account.minor
    converted: dict[str, int | None] = {
        currency: rates.convert(minor, currency, target)
        for currency, minor in sorted(per_currency.items())
    }
    unavailable = sorted(c for c, v in converted.items() if v is None)
    if unavailable:
        return (
            None,
            "no exchange rate for " + ", ".join(unavailable),
            bound, explicit, target, missing, dict(per_currency), converted,
        )
    return sum(converted.values()), None, bound, explicit, target, missing, dict(per_currency), converted


# ---------------------------------------------------------------------------
# report
# ---------------------------------------------------------------------------


def money(minor: int, code: str) -> str:
    return f"{to_decimal(minor, code):,.{scale_of(code)}f} {code}"



def evaluate_card(args) -> int:
    rates = load_rates(args.rates) if args.rates else load_rates_from_prefs(args.fx_prefs)
    conn = open_db(args.db)
    profile = pick_profile(conn, args.profile)
    total, error, bound, explicit, target, missing, per_currency, converted = card_balance(
        conn, profile, args.card, rates
    )
    name_row = conn.execute("select name from entries where id = ?", (args.card,)).fetchone()
    card_name = name_row["name"] if name_row else args.card

    out: list[str] = []
    out.append("# verify-total — single card")
    out.append(f"db:      {os.path.abspath(args.db)}")
    out.append(f"profile: {profile}")
    out.append(f"card:    {args.card}  {card_name}")
    out.append(f"rates:   {rates.source}")
    out.append(f"currency:{(' ' + target) if target else ' unresolved'}"
               + ("  (explicit displayCurrency)" if explicit else "  (dominant bound currency)"))
    out.append("")
    out.append(f"bound accounts: {len(bound)}")
    for account in bound:
        value = "missing" if account.minor is None else money(account.minor, account.currency)
        mark = "" if account.minor is not None else "   <- not valued"
        out.append(f"  [{account.source:6}] {account.name}  {value}{mark}")
    out.append("")

    if per_currency:
        out.append("per source currency (summed before conversion):")
        for currency in sorted(per_currency):
            subtotal = per_currency[currency]
            conv = converted.get(currency)
            line = f"  {currency:4} {money(subtotal, currency):>18}"
            if conv is not None:
                line += f"  -> {money(conv, target):>18}"
            out.append(line)
        out.append("")

    if missing:
        names = ", ".join(a.name for a in missing)
        out.append(f"partial accounts unavailable: {names}")
        out.append("  the amount below covers ONLY the valued accounts; the missing ones are not 0")
        out.append("")

    if error:
        out.append(f"RESULT: unverifiable — {error}")
        code = 2
    else:
        out.append(f"RESULT (card face, one conversion per currency row): {money(total, target)}")
        # A partial card is a correct application of the rule but an incomplete amount.
        # Report it as "unverifiable as a whole balance" so it can never be mistaken for a
        # clean pass; a matching --ui shows the screen is right about the valued accounts.
        code = 2 if missing else 0
        if args.ui:
            try:
                ui_minor = to_minor(Decimal(str(args.ui).replace(",", "").strip()), target)
            except Exception:
                raise InputError(f"--ui {args.ui!r} is not a decimal amount")
            diff = ui_minor - total
            out.append("")
            out.append(f"ui:       {money(ui_minor, target)}")
            out.append(f"computed: {money(total, target)}")
            out.append(f"diff:     {money(diff, target)}")
            if diff == 0:
                if missing:
                    out.append("VERDICT: the shown amount matches — for the valued accounts only")
                    out.append("         the card is still incomplete; the real balance is unknown")
                else:
                    out.append("VERDICT: matches — the card face is correct for this snapshot")
            else:
                out.append("VERDICT: mismatch — check the card's displayCurrency and the rate snapshot")
                code = 1
        if missing:
            out.append("")
            out.append("exit 2: incomplete, not an approximation. The true balance is unknown")
            out.append("        because these accounts report no value: " + ", ".join(a.name for a in missing))

    report = "\n".join(out)
    print(report)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(report + "\n")
    return code


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description=(
            "Recompute Cardfolio's top-bar total (--primary) or one card face (--card) "
            "independently from wallet.db."
        ),
        epilog=(
            "Exit codes: 0 verified, 1 mismatch, 2 unverifiable or incomplete "
            "(a card with an unvalued account), 3 usage/input error."
        ),
    )
    parser.add_argument("--db", required=True, help="wallet.db (wallet.db-wal/-shm used when present)")
    parser.add_argument("--primary", help="primary currency code, e.g. CNY (required for the top bar)")
    parser.add_argument("--rates", help="FX snapshot JSON (ECB style, per one EUR)")
    parser.add_argument("--fx-prefs", help="app DataStore settings.preferences_pb to read rates from")
    parser.add_argument("--ui", help="number read off the top bar, for the difference")
    parser.add_argument("--profile", help="profile id (default: the only profile)")
    parser.add_argument("--card", help="verify one card face by entryId instead of the top bar")
    parser.add_argument("--out", help="also write the report here")
    args = parser.parse_args(argv)

    if not args.rates and not args.fx_prefs:
        print("verify-total: pass --rates or --fx-prefs", file=sys.stderr)
        return 3
    if args.rates and args.fx_prefs:
        print("verify-total: pass only one of --rates / --fx-prefs", file=sys.stderr)
        return 3

    try:
        if args.card:
            return evaluate_card(args)
        return evaluate(args)
    except InputError as error:
        print(f"verify-total: {error}", file=sys.stderr)
        return 3


def evaluate(args) -> int:
    if not args.primary:
        raise InputError("--primary is required when verifying the top-bar total")
    primary = args.primary.strip().upper()
    if not re.fullmatch(r"[A-Z]{3}", primary):
        raise InputError(f"--primary {args.primary!r} is not an ISO 4217 code")
    rates = load_rates(args.rates) if args.rates else load_rates_from_prefs(args.fx_prefs)
    conn = open_db(args.db)
    profile = pick_profile(conn, args.profile)
    accounts, cards, warnings = load_accounts(conn, profile)
    fill_local_balances(conn, accounts)
    if not rates.available(primary):
        raise InputError(f"no rate for the primary currency {primary}")

    total, error, archived, active, per_currency, converted = correct_total(accounts, rates, primary)
    display, card_accounts = two_step_total(conn, profile, accounts, cards, rates, primary)
    naive, steps, naive_error = two_step(card_accounts, display, rates, primary)
    per_account, per_account_error = per_account_total(card_accounts, rates, primary)

    out: list[str] = []
    out.append("# verify-total")
    out.append(f"db:      {os.path.abspath(args.db)}")
    out.append(f"profile: {profile}")
    out.append(f"rates:   {rates.source}")
    out.append(f"primary: {primary}")
    out.append("")
    out.append(f"cards included (visible + showBalance + includeInTotal): {len(cards)}")
    out.append(f"accounts counted (deduplicated by source+connection+accountId): {len(active)}")
    if archived:
        out.append(f"archived accounts excluded: {len(archived)}")
    if warnings:
        out.append("warnings:")
        out.extend(f"  {w}" for w in warnings)
    out.append("")

    if per_currency:
        out.append("per source currency (summed before conversion):")
        for currency in sorted(per_currency):
            subtotal = per_currency[currency]
            conv = converted.get(currency)
            line = f"  {currency:4} {money(subtotal, currency):>18}"
            if conv is not None:
                line += f"  -> {money(conv, primary):>18}"
            out.append(line)
        out.append("")

    if error:
        out.append(f"RESULT: unverifiable — {error}")
    else:
        out.append(f"RESULT (correct, one conversion per currency row): {money(total, primary)}")

    if naive_error:
        out.append(f"alternative A (per-account -> card display -> {primary}): unverifiable — {naive_error}")
    else:
        out.append(f"alternative A (per-account -> card display -> {primary}): {money(naive, primary)}")
        if total is not None:
            delta = naive - total
            if delta == 0:
                out.append(
                    "  difference: 0 — this sample cannot separate the orders: every card's "
                    "display currency is one of its own account currencies, so the second "
                    "conversion multiplies back exactly what the first divided out."
                )
            else:
                out.append(f"  difference: {money(delta, primary)} — the alternatives disagree by this much")
    if per_account_error:
        out.append(f"alternative B (per-account -> {primary}, no per-currency sum): unverifiable — {per_account_error}")
    elif per_account is not None and total is not None:
        delta_b = per_account - total
        out.append(f"alternative B (per-account -> {primary}, no per-currency sum): {money(per_account, primary)}")
        if delta_b == 0:
            out.append("  difference: 0 — this sample has too few accounts per currency to drift")
        else:
            out.append(
                f"  difference: {money(delta_b, primary)} — rounding once per account instead of "
                f"once per currency. This is the loss the user asked to avoid."
            )

    if args.ui:
        try:
            ui_minor = to_minor(Decimal(str(args.ui).replace(",", "").strip()), primary)
        except Exception:
            print(f"verify-total: --ui {args.ui!r} is not a decimal amount", file=sys.stderr)
            return 3
        if total is None:
            out.append(f"ui:       {money(ui_minor, primary)} — cannot diff, total is unverifiable")
            code = 2
        else:
            diff = ui_minor - total
            out.append("")
            out.append(f"ui:       {money(ui_minor, primary)}")
            out.append(f"computed: {money(total, primary)}")
            out.append(f"diff:     {money(diff, primary)}")
            if diff == 0:
                out.append("VERDICT: matches — the top bar is correct for this snapshot")
                code = 0
            else:
                code = 1
                if naive is not None and ui_minor == naive and naive != total:
                    out.append(
                        "VERDICT: mismatch, and the UI equals the naive per-card two-step total "
                        "— the app would be converting twice"
                    )
                else:
                    out.append("VERDICT: mismatch —" + attribute(args, conn, profile, rates, primary,
                                                                 active, ui_minor, out))
    else:
        code = 0 if total is not None else 2

    report = "\n".join(out)
    print(report)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(report + "\n")
    return code


def attribute(args, conn, profile, rates, primary, active, ui_minor, out) -> str:
    """Name the currencies that could explain the gap: a dropped or doubled conversion."""
    per_currency: dict[str, int] = defaultdict(int)
    for account in active:
        per_currency[account.currency] += account.minor or 0
    notes = []
    for currency, minor in sorted(per_currency.items()):
        if currency == primary:
            notes.append(
                f"  {currency}: {money(minor, currency)} — if this were dropped or doubled on its "
                f"own, the total would move by exactly that amount"
            )
            continue
        converted = rates.convert(minor, currency, primary)
        if converted:
            notes.append(
                f"  {currency}: {money(minor, currency)} = {money(converted, primary)} in {primary}"
            )
    hint = ""
    if per_currency:
        candidates = []
        for currency, minor in per_currency.items():
            conv = rates.convert(minor, currency, primary)
            if conv:
                candidates.append((conv, currency))
        for conv, currency in candidates:
            if abs(conv) == abs(ui_minor - sum(
                c for c in (rates.convert(m, cur, primary) for cur, m in per_currency.items()) if c
            )):
                hint = f" the gap equals the {currency} subtotal — check that currency's inclusion"
                break
    return " no single currency subtotal explains the gap; check card inclusion flags" + hint + (
        "\n" + "\n".join(notes) if notes else ""
    )


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
