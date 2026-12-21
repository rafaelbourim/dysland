"""Re-arm the installed virtual output for this signed-in user's enrolled Galaxy.

Never installs drivers, changes capture policy, exposes a listener, or reads pixels.
Uses the already-reviewed Amyuni helper where supported; retries are rate-limited.
"""
import hashlib
import os
import re
import subprocess
import time
import winreg
from pathlib import Path
from active_session import discovery, current_paths
from amyuni_provenance import ADAPTER_GUID, adapter_name, approved_instance
from display_inventory import current_paths as inventory_paths
from extend_existing_amyuni import extend_only_existing
from normal_59713_host import ADB, exact_device, quiet_run, unlocked

TOOL_SHA256 = 'e9baa02cdae921acf0aae4d8e8c29a4cdf4057ab61f9c60862b7cc439e2753f7'

def single_installed_provider():
    records = []
    with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r'SYSTEM\CurrentControlSet\Enum\ROOT\DISPLAY') as key:
        for i in range(winreg.QueryInfoKey(key)[0]):
            number = winreg.EnumKey(key, i)
            if not re.fullmatch(r'\d{4}', number):
                continue
            try:
                if approved_instance(number):
                    records.append(number)
            except (OSError, ValueError, TypeError):
                continue
    return len(records) == 1

def enrolled_connected(serial):
    cmd = exact_device(ADB)
    if cmd[-1] != serial:
        return False
    model = quiet_run(cmd + ['shell', 'getprop', 'ro.product.model'],
                      capture_output=True, text=True, timeout=8, check=True)
    return model.stdout.strip() == 'SM-X236B'

def only_physical():
    rows = current_paths()
    if not 1 <= len(rows) <= 2:
        return None
    for row in rows:
        if not row.available or row.mode is None or row.technology == 17:
            return None
        if '#root#' in adapter_name(row.source) or 'root#display#' in adapter_name(row.source):
            return None
    return tuple((r.source, r.target, r.technology, r.mode) for r in rows)

def available_amyuni_target():
    # QDC_ALL_PATHS can show multiple source candidates for one existing target.
    # An existing but inactive output is not permission to create another.
    pattern=re.compile(re.escape(r"\\?\root#display#")+r"([0-9]{4})#"+re.escape(ADAPTER_GUID))
    for row in inventory_paths(all_paths=True):
        if row.available and row.technology in (5,17):
            try:
                match=pattern.fullmatch(adapter_name(row.target))
                if match and approved_instance(match[1]):
                    return True
            except (OSError,TypeError,ValueError):
                continue
    return False

def activate():
    protected=Path(os.environ['ProgramFiles'])/'Dysland USB Virtual Display'/'deviceinstaller64.exe'
    if protected.is_file():
        if hashlib.sha256(protected.read_bytes()).hexdigest()!=TOOL_SHA256:
            raise PermissionError('Protected monitor helper identity changed')
        # The admin-installed task is on demand and contains only a fixed
        # protected executable with fixed arguments, not the USB worker.
        schtasks=Path(os.environ['SystemRoot'])/'System32'/'schtasks.exe'
        quiet_run([str(schtasks), '/Run', '/TN', r'\Dysland USB - Ativar saida virtual'],
                  timeout=12, capture_output=True, check=True)
        return
    raise PermissionError("Reviewed protected Amyuni task is not installed")


class VirtualStartup:
    def __init__(self, *, current=discovery, enrolled=enrolled_connected, provider=single_installed_provider,
                 physical=only_physical, enable=activate, screen_open=unlocked,
                 virtual_available=available_amyuni_target, extend_virtual=extend_only_existing,
                 clock=time.monotonic, sleep=time.sleep):
        self.current, self.enrolled, self.provider = current, enrolled, provider
        self.physical, self.enable, self.screen_open = physical, enable, screen_open
        self.clock, self.sleep = clock, sleep
        self.virtual_available=virtual_available
        self.extend_virtual=extend_virtual
        self.inactive_reported=False
        self.next_check = 0
        self.failures = 0
        self.admin_reported = False

    def prepare(self, serial, notify):
        if self.current():
            self.failures=0
            self.admin_reported=False
            self.inactive_reported=False
            return
        now=self.clock()
        if now < self.next_check:
            return
        self.next_check=now+12
        if not self.screen_open() or not self.enrolled(serial) or not self.provider():
            return
        before=self.physical()
        if not before or self.current() or not self.screen_open():
            return
        if self.virtual_available():
            if not self.inactive_reported:
                notify('virtual_present_but_inactive')
                self.inactive_reported=True
            self.next_check=now+30
            def eligible():
                return (self.screen_open() and self.enrolled(serial) and self.provider()
                        and self.physical()==before)
            try:
                if self.extend_virtual(eligible):
                    notify('virtual_ready')
                    self.inactive_reported=False
                    self.failures=0
            except (OSError,RuntimeError,ValueError) as error:
                notify('virtual_extend_failed',type(error).__name__)
            return
        self.inactive_reported=False
        # Recheck the same safe topology on every attempt and rate-limit retries.
        self.failures += 1
        self.next_check=now+min(300, 30*2**min(self.failures-1,4))
        try:
            self.enable()
        except OSError as error:
            if getattr(error,'winerror',None)!=740:
                notify('virtual_start_failed',type(error).__name__)
                return
            # Do not request UAC repeatedly or mask a driver privilege problem as USB.
            self.next_check=now+300
            if not self.admin_reported:
                notify('virtual_requires_admin')
                self.admin_reported=True
            return
        except subprocess.SubprocessError as error:
            notify('virtual_start_failed',type(error).__name__)
            return
        for _ in range(10):
            offer = self.current()
            if offer:
                after = tuple((r.source, r.target, r.technology, r.mode) for r in current_paths()
                              if r.target != offer.target)
                self.failures=0
                self.admin_reported=False
                notify('virtual_ready' if set(after) == set(before) else 'virtual_topology_changed')
                return
            self.sleep(.35)
        notify('virtual_not_ready')
