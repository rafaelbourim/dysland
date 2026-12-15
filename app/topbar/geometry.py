"""Geometry for the top bar. All rectangles passed here are in screen pixels."""
from dataclasses import dataclass


@dataclass(frozen=True)
class Box:
    left: int
    top: int
    right: int
    bottom: int

    @property
    def width(self):
        return self.right - self.left

    @property
    def valid(self):
        return self.width > 0 and self.bottom > self.top

    def horizontal_overlap(self, other):
        return max(0, min(self.right, other.right) - max(self.left, other.left))


def covers_bar(window, bar, tolerance=3):
    return (
        window.valid and bar.valid
        and window.top <= bar.top + tolerance
        and window.bottom >= bar.bottom - tolerance
        and window.horizontal_overlap(bar) >= bar.width - 2 * tolerance
    )


def covers_monitor(window, monitor, tolerance=3):
    return (
        covers_bar(window, monitor, tolerance)
        and window.left <= monitor.left + tolerance
        and window.right >= monitor.right - tolerance
    )
