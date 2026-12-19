"""Explicit, USB-only activation of the Dysland screen; no remote input endpoint."""
import argparse
from contextlib import suppress
import hmac
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import tempfile
import threading
import time

from config import PACKAGE, PORT, SERIAL, Pair, load_pair, pair_file, user_dir

ENDPOINT = "/island-start"
AUTH_ACTION = "com.bourim.lumapad.action."
FLAGS = getattr(subprocess, "CREATE_NO_WINDOW", 0)

def adb(bin_dir, *args, timeout=6):
    return subprocess.run(
        [str(bin_dir / "adb.exe"), *args],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
        timeout=timeout, creationflags=FLAGS
    )

def usb_serial(bin_dir):
    r = adb(bin_dir, "-d", "get-serialno")
    answer = r.stdout.strip()
    return answer if r.returncode == 0 and SERIAL.fullmatch(answer) and answer != "unknown" else None

def require_usb(pair):
    if usb_serial(pair.bin_dir) != pair.serial:
        raise RuntimeError("Conecte somente o Galaxy pareado por USB e autorize a depuração.")

def send_pairing(pair, action, token=None):
    require_usb(pair)
    args = ["-s", pair.serial, "shell", "am", "broadcast", "-a", AUTH_ACTION + action,
            "-n", PACKAGE + "/com.bourim.lumapad.ReverseMonitorPairing"]
    if token:
        args += ["--es", "proof", token]
    res = adb(pair.bin_dir, *args)
    if res.returncode or not any(line.endswith("result=29") for line in res.stdout.splitlines()):
        raise RuntimeError("O Dysland Android não confirmou o pareamento. Atualize e abra o app no tablet.")

def require_bridge_stopped():
    with socket.socket() as s:
        try:
            if os.name == "nt":
                s.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            s.bind(("127.0.0.1", PORT))
        except OSError:
            raise RuntimeError("Feche a ponte antes de alterar o pareamento.") from None

def pair_with(bin_dir):
    require_bridge_stopped()
    if pair_file().exists():
        raise RuntimeError("Já existe um Galaxy pareado. Use forget primeiro.")
    bin_dir = bin_dir.resolve(strict=True)
    if not all((bin_dir / name).is_file() for name in ("adb.exe", "scrcpy.exe")):
        raise RuntimeError("Informe a pasta que contém adb.exe e scrcpy.exe.")
    serial = usb_serial(bin_dir)
    if not serial:
        raise RuntimeError("Nenhum Galaxy USB autorizado (ou mais de um dispositivo conectado).")
    device = Pair(bin_dir, serial, secrets.token_hex(32))
    user_dir().mkdir(parents=True, exist_ok=True)
    fd, name = tempfile.mkstemp(prefix=".pair-", dir=user_dir())
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as out:
            json.dump({"bin_dir": str(bin_dir), "serial": serial, "token": device.token}, out)
        send_pairing(device, "PAIR_REVERSE_USB", device.token)
        Path(name).replace(pair_file())
    finally:
        Path(name).unlink(missing_ok=True)
    print("Galaxy pareado. Use serve para iniciar a ponte.")

def ensure_reverse(pair):
    require_usb(pair)
    endpoint = f"tcp:{PORT}"
    listing = adb(pair.bin_dir, "-s", pair.serial, "reverse", "--list")
    if listing.returncode:
        return False
    rows = [line.split() for line in listing.stdout.splitlines()]
    same = [row[-1] for row in rows if len(row) >= 2 and row[-2] == endpoint]
    if same:
        return same == [endpoint]
    args = ("-s", pair.serial, "reverse", "--no-rebind", endpoint, endpoint)
    return adb(pair.bin_dir, *args).returncode == 0

class BridgeServer(HTTPServer):
    allow_reuse_address = False
    def server_bind(self):
        if os.name == "nt":
            self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        super().server_bind()

class Handler(BaseHTTPRequestHandler):
    def setup(self):
        self.request.settimeout(3)
        super().setup()

    def reply(self, status):
        self.send_response_only(status)
        self.send_header("Content-Length", "0")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True

    def log_message(self, *_):
        # Do not log URL, headers, pairing data or client details.
        pass

    def do_POST(self):
        h = self.headers
        # Drain only the bounded two-byte body before rejecting. Windows can
        # otherwise reset the socket before the client receives the status.
        body = (self.rfile.read(2)
                if h.get_all("Content-Length", []) == ["2"] and h.get("Transfer-Encoding") is None
                else None)
        if self.path != ENDPOINT or self.client_address[0] != "127.0.0.1":
            return self.reply(404)
        if (h.get_all("Host", []) != [f"127.0.0.1:{self.server.server_port}"]
                or h.get("Origin") is not None or h.get("Transfer-Encoding") is not None
                or h.get_all("Content-Length", []) != ["2"]
                or h.get_all("Content-Type", []) != ["application/json"]):
            return self.reply(403)
        proofs = h.get_all("Authorization", [])
        expected = "Bearer " + self.server.pair.token
        if len(proofs) != 1 or not hmac.compare_digest(proofs[0].encode("utf-8"), expected.encode("ascii")):
            return self.reply(403)
        if body != b"{}":
            return self.reply(400)
        if time.monotonic() - getattr(self.server, "last_open", -100.0) < 1.0:
            return self.reply(429)
        self.server.last_open = time.monotonic()
        try:
            self.server.open_viewer()
        except Exception:
            return self.reply(503)
        return self.reply(204)

def serve(pair):
    dat = user_dir() / "helpers"
    if not all((dat / name).is_file() for name in ("DyslandTopology.jar", "OverlayPinch.jar")):
        raise RuntimeError("Compile os auxiliares Android com build-helpers.ps1 antes de iniciar.")
    import native_display
    with BridgeServer(("127.0.0.1", PORT), Handler) as server:
        server.pair = pair
        def start():
            require_usb(pair)
            native_display.open_native()
        server.open_viewer = start
        done = threading.Event()
        def follow_usb():
            while not done.is_set():
                with suppress(RuntimeError, OSError, subprocess.SubprocessError):
                    ensure_reverse(pair)
                done.wait(3)
        thread = threading.Thread(target=follow_usb, daemon=True, name="Dysland USB")
        thread.start()
        try:
            server.serve_forever(poll_interval=.35)
        except KeyboardInterrupt:
            pass
        finally:
            done.set()

def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="action", required=True)
    pair = sub.add_parser("pair")
    pair.add_argument("--scrcpy-dir", type=Path, required=True)
    sub.add_parser("serve")
    sub.add_parser("forget")
    args = ap.parse_args()
    if args.action == "pair":
        pair_with(args.scrcpy_dir)
    elif args.action == "serve":
        serve(load_pair())
    else:
        require_bridge_stopped()
        entry = load_pair()
        send_pairing(entry, "CLEAR_REVERSE_USB", entry.token)
        r = adb(entry.bin_dir, "-s", entry.serial, "reverse", "--list")
        endpoint = f"tcp:{PORT}"
        if r.returncode == 0 and any(line.split()[-2:] == [endpoint, endpoint] for line in r.stdout.splitlines()):
            adb(entry.bin_dir, "-s", entry.serial, "reverse", "--remove", endpoint)
        pair_file().unlink()
        print("Pareamento removido.")

if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.SubprocessError) as exc:
        print(str(exc) if isinstance(exc,RuntimeError) else "O Windows não conseguiu concluir a operação.", file=sys.stderr)
        sys.exit(1)
