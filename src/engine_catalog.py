"""Discover installed engines; imported executables stay beside their own resources."""
from pathlib import Path
import json
import sys
from vision import ROOT

SETTINGS = (Path(sys.executable).parent if getattr(sys, "frozen", False) else ROOT) / "engine-settings.json"


def discover():
    engines = {}
    for name, pattern in (("Stockfish", "stockfish*.exe"), ("Leela Chess Zero (CPU)", "lc0.exe"), ("Berserk", "berserk*.exe"), ("Ethereal 13 (legacy)", "Ethereal*.exe")):
        paths = sorted((ROOT / "engines").rglob(pattern))
        if paths:
            engines[name] = str(paths[0].resolve())
    if len(engines) >= 2:
        engines[f"Team ({len(engines)} engines)"] = tuple(engines.values())
    try:
        saved = json.loads(SETTINGS.read_text(encoding="utf-8"))
        for name, path in saved.get("imports", {}).items():
            if Path(path).is_file():
                engines[name] = str(Path(path).resolve())
    except (OSError, ValueError, TypeError):
        pass
    engines["Basic offline engine"] = None
    return engines


def save_import(name, path):
    try:
        data = json.loads(SETTINGS.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        data = {}
    data.setdefault("imports", {})[name] = str(Path(path).resolve())
    SETTINGS.write_text(json.dumps(data, indent=2), encoding="utf-8")
