"""The monitor and animated Qt footprint share logical screen coordinates."""

def place(screen, width, height):
    x, y, sw, sh = screen
    w = min(max(1, width), sw)
    h = min(max(1, height), sh)
    return x + (sw - w) // 2, y, w, h
