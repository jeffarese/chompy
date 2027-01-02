#!/usr/bin/env python3
"""Inject the E-Ink Pure high-contrast theme into app/src/main/assets/themes.json at build time.

Keeping themes.json untouched in git guarantees zero merge conflicts when syncing upstream jeffarese/chompy.
"""
import json
from pathlib import Path

PATH = Path("app/src/main/assets/themes.json")
data = json.loads(PATH.read_text(encoding="utf-8"))
data = [t for t in data if t.get("id") != "eink-pure"]

base = next((t for t in data if t.get("id") == "chalk"), data[0])
pal = list(base["terminal"]["palette"])
pal[0:16] = [
    "#000000", "#3d0000", "#002e08", "#382200",
    "#00164a", "#330040", "#002b36", "#222222",
    "#2e2e2e", "#4d0000", "#00380a", "#422900",
    "#001c5e", "#3d004d", "#003642", "#141414",
]

eink = {
    "id": "eink-pure",
    "name": "E-Ink Pure",
    "dark": False,
    "ui": {
        "canvas": "#ffffff",
        "content": "#000000",
        "contentSecondary": "#1a1a1a",
        "contentTertiary": "#2e2e2e",
        "strokeSubtle": "#666666",
        "accent": "#000000",
        "accentOnSolid": "#ffffff",
        "success": "#00380a",
        "warning": "#422900",
        "danger": "#4d0000",
        "info": "#001c5e",
    },
    "terminal": {
        "background": "#ffffff",
        "foreground": "#000000",
        "cursor": "#000000",
        "palette": pal,
    },
}

data.insert(0, eink)
PATH.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
print(f"Injected eink-pure theme into {PATH} (total={len(data)})")
