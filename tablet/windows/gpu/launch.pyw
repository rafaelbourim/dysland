from pathlib import Path
from runpy import run_path
run_path(str(Path(__file__).with_name("dysland_usb_startup_production.pyw")),run_name="__main__")
