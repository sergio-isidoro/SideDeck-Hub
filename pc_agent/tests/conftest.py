"""Tests run from source against an isolated config folder (never the real %APPDATA%\\SideDeckHub).

    .venv\\Scripts\\python -m pytest pc_agent\\tests
"""
import copy
import os
import sys
import tempfile

os.environ["APPDATA"] = tempfile.mkdtemp(prefix="pcdash-test-")
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))


class FakeConfig(dict):
    """dict with the Config defaults and a no-op save()."""
    saves = 0

    def __init__(self, **kw):
        from pcdash.config import DEFAULTS
        super().__init__(copy.deepcopy(DEFAULTS))
        self.update(kw)

    def save(self):
        FakeConfig.saves += 1
