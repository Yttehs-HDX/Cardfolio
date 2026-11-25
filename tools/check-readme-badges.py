#!/usr/bin/env python3
"""Check README badge and screenshot rows. Exit 1 on any regression.

Run from any directory:

    python3 tools/check-readme-badges.py
    python3 tools/check-readme-badges.py --root /path/to/Cardfolio

Centered HTML blocks are parsed with the standard-library HTMLParser. Failures include
the source file and line. The release workflow template is checked separately because
the URL is embedded in a Python heredoc.
"""

from __future__ import annotations

import argparse
import re
import sys
from dataclasses import dataclass
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import parse_qs, urlparse

README_FILES = ("README.md", "README.en.md")
RELEASE_WORKFLOW = Path(".github/workflows/release.yml")
SCREENSHOTS = (
    "docs/assets/screenshots/layouts.webp",
    "docs/assets/screenshots/detail.webp",
    "docs/assets/screenshots/editor.webp",
    "docs/assets/screenshots/balance-back.webp",
)
CI_URL = (
    "https://img.shields.io/github/actions/workflow/status/"
    "Yttehs-HDX/Cardfolio/ci.yml?branch=main&label=CI&style=for-the-badge"
)
VOID_TAGS = {"br", "hr", "img", "input", "link", "meta"}


@dataclass(frozen=True)
class Element:
    tag: str
    attrs: dict[str, str | None]
    line: int


@dataclass(frozen=True)
class CenteredBlock:
    line: int
    end_line: int
    elements: tuple[Element, ...]

    def images(self) -> list[Element]:
        return [element for element in self.elements if element.tag == "img"]


class CenteredBlockParser(HTMLParser):
    """Collect complete top-level ``<p align="center">`` blocks."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.blocks: list[CenteredBlock] = []
        self.errors: list[tuple[int, str]] = []
        self._depth = 0
        self._start_line = 0
        self._elements: list[Element] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if self._depth:
            self._elements.append(Element(tag, dict(attrs), self.getpos()[0]))
            if tag not in VOID_TAGS:
                self._depth += 1
        elif tag == "p" and dict(attrs).get("align") == "center":
            self._depth = 1
            self._start_line = self.getpos()[0]
            self._elements = [Element(tag, dict(attrs), self._start_line)]

    def handle_endtag(self, tag: str) -> None:
        if not self._depth:
            return
        if tag == "p" and self._depth == 1:
            self.blocks.append(CenteredBlock(self._start_line, self.getpos()[0], tuple(self._elements)))
        self._depth -= 1

    def feed_source(self, source: str) -> None:
        self.feed(source)
        self.close()
        if self._depth:
            self.errors.append((self._start_line, "unclosed centered paragraph"))


class Checker:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.count = 0

    def require(self, condition: bool, location: str, reason: str) -> None:
        self.count += 1
        if not condition:
            self.errors.append(f"{location}: {reason}")


def parse_centered_blocks(path: Path) -> tuple[list[CenteredBlock], list[tuple[int, str]]]:
    parser = CenteredBlockParser()
    parser.feed_source(path.read_text(encoding="utf-8"))
    return parser.blocks, parser.errors


def find_badge_block(blocks: list[CenteredBlock]) -> CenteredBlock | None:
    candidates = [
        block for block in blocks
        if any(
            str(image.attrs.get("alt", "")).lower() in {"ci", "release", "download apk"}
            for image in block.images()
        )
    ]
    return candidates[0] if len(candidates) == 1 else None


def check_badges(path: Path, checker: Checker) -> CenteredBlock | None:
    blocks, parse_errors = parse_centered_blocks(path)
    for line, error in parse_errors:
        checker.require(False, f"{path}:{line}", error)
    block = find_badge_block(blocks)
    checker.require(block is not None, f"{path}:1", "expected exactly one badge block")
    if block is None:
        return None

    images = block.images()
    checker.require(len(images) == 5, f"{path}:{block.line}", "expected five badge images")
    for image in images:
        location = f"{path}:{image.line}"
        src = str(image.attrs.get("src", ""))
        checker.require(image.attrs.get("height") == "28", location, "badge height must be 28")
        checker.require(src.startswith("https://img.shields.io/"), location, "badge must use a Shields URL")
        checker.require(
            parse_qs(urlparse(src).query).get("style") == ["for-the-badge"],
            location,
            "Shields URL must contain style=for-the-badge",
        )

    ci = [image for image in images if str(image.attrs.get("alt", "")).lower() == "ci"]
    checker.require(len(ci) == 1, f"{path}:{block.line}", "expected exactly one CI badge")
    if len(ci) == 1:
        checker.require(ci[0].attrs.get("src") == CI_URL, f"{path}:{ci[0].line}", "CI badge must use the Shields workflow status URL")
        checker.require("/badge.svg" not in str(ci[0].attrs.get("src", "")), f"{path}:{ci[0].line}", "CI badge must not use GitHub's native badge.svg")

    release = [image for image in images if str(image.attrs.get("alt", "")).lower() == "release"]
    checker.require(len(release) == 1, f"{path}:{block.line}", "expected exactly one Release badge")
    if len(release) == 1:
        checker.require(
            "Release-v0.1.6-" in str(release[0].attrs.get("src", "")),
            f"{path}:{release[0].line}",
            "Release badge must still point to v0.1.6",
        )
    return block


def check_screenshots(path: Path, checker: Checker) -> None:
    blocks, _ = parse_centered_blocks(path)
    detail_rows = [
        block for block in blocks
        if any(str(image.attrs.get("src", "")) in SCREENSHOTS[1:] for image in block.images())
    ]
    checker.require(len(detail_rows) == 1, f"{path}:1", "expected one detail screenshot row")
    if len(detail_rows) == 1:
        row = detail_rows[0]
        srcs = [str(image.attrs.get("src", "")) for image in row.images()]
        checker.require(srcs == list(SCREENSHOTS[1:]), f"{path}:{row.line}", "detail, editor and balance-back must share one row")

    layout_rows = [
        block for block in blocks
        if any(str(image.attrs.get("src", "")) == SCREENSHOTS[0] for image in block.images())
    ]
    checker.require(len(layout_rows) == 1, f"{path}:1", "expected one layouts screenshot block")
    screenshot_count = sum(len(block.images()) for block in layout_rows)
    if len(detail_rows) == 1:
        screenshot_count += len(detail_rows[0].images())
    checker.require(screenshot_count == 4, f"{path}:1", "expected four README screenshot images")


def check_release_template(path: Path, checker: Checker) -> None:
    source = path.read_text(encoding="utf-8")
    urls = re.findall(r"url\s*=\s*f?[\"']([^\"']+)[\"']", source)
    checker.require(len(urls) == 1, f"{path}:1", "expected one release badge URL template")
    for url in urls:
        line = source[: source.index(url)].count("\n") + 1
        checker.require("&style=for-the-badge" in url, f"{path}:{line}", "release badge URL template must include &style=for-the-badge")


def check_badge_parity(left: Path, right: Path, checker: Checker) -> None:
    left_lines = left.read_text(encoding="utf-8").splitlines()
    right_lines = right.read_text(encoding="utf-8").splitlines()
    left_blocks, _ = parse_centered_blocks(left)
    right_blocks, _ = parse_centered_blocks(right)
    left_block = find_badge_block(left_blocks)
    right_block = find_badge_block(right_blocks)
    if left_block is None or right_block is None:
        return
    left_text = "\n".join(left_lines[left_block.line - 1 : left_block.end_line])
    right_text = "\n".join(right_lines[right_block.line - 1 : right_block.end_line])
    checker.require(left_text == right_text, f"{right}:{right_block.line}", "badge block differs from README.md")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent.parent)
    root = parser.parse_args().root.resolve()
    checker = Checker()
    paths = {name: root / name for name in README_FILES}

    for path in paths.values():
        if path.is_file():
            check_badges(path, checker)
            check_screenshots(path, checker)
        else:
            checker.require(False, f"{path}:1", "README file is missing")

    release = root / RELEASE_WORKFLOW
    if release.is_file():
        check_release_template(release, checker)
    else:
        checker.require(False, f"{release}:1", "release workflow is missing")

    if all(path.is_file() for path in paths.values()):
        check_badge_parity(paths[README_FILES[0]], paths[README_FILES[1]], checker)

    if checker.errors:
        print(*checker.errors, sep="\n", file=sys.stderr)
        print(f"FAILED: {len(checker.errors)} of {checker.count} checks", file=sys.stderr)
        return 1
    print(f"OK: {checker.count} checks passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
