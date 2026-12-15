from collections import Counter
from dataclasses import dataclass

def visible_text(value):
    if not isinstance(value, str):
        return ""
    return " ".join("".join(c if c.isprintable() else " " for c in value[:512]).split())[:120]

@dataclass(frozen=True)
class PlayerSample:
    key: str
    label: str
    current: bool = False

@dataclass(frozen=True)
class PlayerRow:
    token: int
    label: str
    system_current: bool
    selected: bool

class PlayerSelection:
    """In-memory UI model. Opaque tokens never expose native identifiers."""
    def __init__(self):
        self._next = 0
        self._tokens = {}
        self._selected = None
        self._active = ()
        self._rows = ()

    @property
    def rows(self):
        return self._rows

    @property
    def selected_key(self):
        return self._selected

    def update(self, samples):
        valid = [(s, visible_text(s.label)) for s in samples
                 if isinstance(s, PlayerSample) and isinstance(s.key, str) and 0 < len(s.key) <= 256]
        counts = Counter(s.key for s, _ in valid)
        active = [(s, label) for s, label in valid if counts[s.key] == 1 and label]
        present = {s.key for s, _ in active}
        tokens = {key: token for key, token in self._tokens.items() if key in present}
        for s, _ in active:
            if s.key not in tokens:
                self._next += 1
                tokens[s.key] = self._next
        self._tokens = tokens
        self._active = tuple(active)
        if self._selected not in present:
            self._selected = None
        return self._refresh()

    def _refresh(self):
        self._rows = tuple(PlayerRow(self._tokens[s.key], label, bool(s.current),
                                     s.key == self._selected)
                           for s, label in self._active)
        return self.rows

    def select(self, token):
        if type(token) is not int:
            return False
        key = next((key for key, value in self._tokens.items() if value == token), None)
        if key is None:
            return False
        self._selected = key
        self._refresh()
        return True

    def follow_system(self):
        self._selected = None
        return self._refresh()