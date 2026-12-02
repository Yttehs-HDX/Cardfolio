#!/usr/bin/env python3
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[1]
PATTERN = re.compile(r"(?<![\w.])R\.(string|plurals)\.")
changed = []
for source_set in sys.argv[1:] or ["commonMain", "androidMain", "androidUnitTest", "androidTest"]:
    for path in (ROOT / "app/src" / source_set).rglob("*.kt"):
        if path.name == "Resources.kt":
            continue
        text = path.read_text()
        updated = PATTERN.sub(r"CardfolioResources.\1.", text)
        if updated != text:
            path.write_text(updated)
            changed.append(path.relative_to(ROOT))
print(f"Updated {len(changed)} Kotlin files.")
