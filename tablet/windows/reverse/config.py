"""User-scoped settings for the optional Windows USB bridge."""
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re

PORT = 39084
PACKAGE = "com.bourim.dysland.usb"
SERIAL = re.compile(r"[A-Za-z0-9_-]{5,64}", re.ASCII)
TOKEN = re.compile(r"[a-f0-9]{64}", re.ASCII)

def user_dir():
    return Path(os.environ.get("LOCALAPPDATA") or Path.home()) / "DyslandReverseMonitor"

def pair_file():
    return user_dir() / "pair.json"

@dataclass(frozen=True)
class Pair:
    bin_dir: Path
    serial: str
    token: str

def load_pair():
    try:
        doc = json.loads(pair_file().read_text(encoding="utf-8"))
        root = Path(doc["bin_dir"])
        if not (root.is_absolute() and SERIAL.fullmatch(doc["serial"]) and TOKEN.fullmatch(doc["token"])):
            raise ValueError()
        if not all((root / n).is_file() for n in ("adb.exe", "scrcpy.exe")):
            raise ValueError()
        return Pair(root, doc["serial"], doc["token"])
    except (OSError, ValueError, TypeError, KeyError) as exc:
        raise RuntimeError("Pareie o Galaxy primeiro ou confira a pasta do scrcpy.") from None
