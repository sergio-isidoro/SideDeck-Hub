"""AI coding assistants on this PC, read from their local session files (nothing is sent anywhere).

Claude Code (~/.claude/projects/**/*.jsonl):
  - usage in the current 5-hour block (the way Claude plans count it): tokens, time until the
    block ends, burn rate (tokens per minute over the last 10 minutes);
  - the sessions active in the last hours: project, title, model, tokens, last activity.
Codex CLI (~/.codex/sessions/**/*.jsonl): the rate limit percentages it records.

Gives sensors (ai.*) and the "ai" info block for the AI widget."""
import datetime as dt
import glob
import json
import logging
import os
import time

from . import Worker

log = logging.getLogger(__name__)
BLOCK_H = 5
RECENT_S = 6 * 3600          # files changed in the last 6 h are read
ACTIVE_S = 300               # a session with activity in the last 5 min is active
GROUP_C, GROUP_X = "Claude Code", "Codex"


def _ts(s):
    try:
        return dt.datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp()
    except (AttributeError, ValueError):
        return None


def _usage(u):
    """(input+output+cache writes, output) of a message's usage; streamed messages keep the real
    numbers in 'iterations'."""
    parts = u.get("iterations") or [u]
    total = out = 0
    for p in parts:
        o = int(p.get("output_tokens") or 0)
        total += int(p.get("input_tokens") or 0) + o + int(p.get("cache_creation_input_tokens") or 0)
        out += o
    return total, out


class _File:
    def __init__(self, path):
        self.path, self.pos, self.mtime = path, 0, 0
        self.msgs = {}           # message id -> (ts, total, output, model)
        self.title, self.cwd, self.last, self.last_role = "", "", 0, ""

    def read(self):
        st = os.stat(self.path)
        if st.st_mtime == self.mtime and st.st_size == self.pos:
            return
        if st.st_size < self.pos:
            self.pos, self.msgs = 0, {}
        self.mtime = st.st_mtime
        with open(self.path, "rb") as f:
            f.seek(self.pos)
            data = f.read()
        end = data.rfind(b"\n") + 1          # a line still being written waits for the next read
        self.pos += end
        for raw in data[:end].splitlines():
            try:
                d = json.loads(raw)
            except ValueError:
                continue
            kind = d.get("type")
            if kind == "custom-title":
                self.title = d.get("customTitle") or self.title
            elif kind == "summary" and not self.title:
                self.title = d.get("summary") or ""
            if d.get("cwd"):
                self.cwd = d["cwd"]
            t = _ts(d.get("timestamp"))
            if t and kind in ("user", "assistant"):
                self.last, self.last_role = max(self.last, t), kind
            m = d.get("message") if kind == "assistant" else None
            if isinstance(m, dict) and m.get("usage") and t:
                total, out = _usage(m["usage"])
                key = (m.get("id") or "") + (d.get("requestId") or "")
                self.msgs[key] = (t, total, out, m.get("model") or "")


def blocks(entries):
    """5-hour blocks from (ts, total, output): the block starts at the hour of its first message."""
    out = []
    for t, total, o in sorted(entries):
        if not out or t >= out[-1]["end"]:
            start = t - (t % 3600)
            out.append({"start": start, "end": start + BLOCK_H * 3600, "tokens": 0, "output": 0, "msgs": 0, "last": t})
        b = out[-1]
        b["tokens"] += total
        b["output"] += o
        b["msgs"] += 1
        b["last"] = t
    return out


class AiUsageWorker(Worker):
    name = "ai"
    period = 15.0

    def __init__(self, config, hub):
        super().__init__(config, hub)
        self._files = {}

    def enabled(self):
        return bool(self.config["ai_usage"])

    def idle(self):
        self.hub.set_info("ai", None)
        self.hub.remove("ai.")

    def tick(self):
        now = time.time()
        info = {"t": int(now * 1000)}
        claude = self._claude(now)
        if claude:
            info["claude"] = claude
        codex = self._codex(now)
        if codex:
            info["codex"] = codex
        self.hub.set_info("ai", info if (claude or codex) else None)

    # ---------- Claude Code
    def _claude(self, now):
        root = os.path.join(os.path.expanduser("~"), ".claude", "projects")
        if not os.path.isdir(root):
            return None
        for path in glob.glob(os.path.join(root, "*", "*.jsonl")):
            try:
                if now - os.path.getmtime(path) > RECENT_S and path not in self._files:
                    continue
                f = self._files.get(path) or self._files.setdefault(path, _File(path))
                f.read()
            except OSError:
                self._files.pop(path, None)
        for path in [p for p, f in self._files.items() if now - f.mtime > RECENT_S * 2]:
            del self._files[path]
        entries = [(t, tot, o) for f in self._files.values() for (t, tot, o, _m) in f.msgs.values()]
        bl = blocks(entries)
        cur = bl[-1] if bl and bl[-1]["end"] > now else None
        recent = sum(tot for (t, tot, _o) in entries if now - t <= 600)
        sessions = []
        for f in sorted(self._files.values(), key=lambda x: -x.last):
            if not f.last or now - f.last > 3 * 3600:
                continue
            msgs = list(f.msgs.values())
            in_block = [m for m in msgs if cur and m[0] >= cur["start"]]
            sessions.append({"project": os.path.basename(f.cwd.rstrip("\\/")) or "—", "title": f.title[:80],
                             "model": (max(msgs)[3] if msgs else "").replace("claude-", ""),
                             "tokens": sum(m[1] for m in in_block), "last": int(f.last * 1000),
                             "active": now - f.last <= ACTIVE_S,
                             "working": now - f.last <= 90 and f.last_role == "user"})
        active = sum(1 for s in sessions if s["active"])
        h = self.hub
        h.set_value("ai.claude.tokens", cur["tokens"] if cur else 0, "ai.tokens", "", "AI", GROUP_C)
        h.set_value("ai.claude.output", cur["output"] if cur else 0, "ai.output", "", "AI", GROUP_C)
        h.set_value("ai.claude.reset", max(0, cur["end"] - now) if cur else 0, "ai.reset", "s", "AI", GROUP_C)
        h.set_value("ai.claude.burn", round(recent / 10.0), "ai.burn", "/min", "AI", GROUP_C)
        h.set_value("ai.claude.sessions", active, "ai.sessions", "", "AI", GROUP_C)
        return {"block": {"start": int(cur["start"] * 1000), "end": int(cur["end"] * 1000), "tokens": cur["tokens"],
                          "output": cur["output"], "msgs": cur["msgs"]} if cur else None,
                "burn": round(recent / 10.0), "sessions": sessions[:8]}

    # ---------- Codex CLI
    def _codex(self, now):
        root = os.path.join(os.path.expanduser("~"), ".codex", "sessions")
        if not os.path.isdir(root):
            return None
        files = sorted(glob.glob(os.path.join(root, "**", "*.jsonl"), recursive=True), key=os.path.getmtime)
        if not files or now - os.path.getmtime(files[-1]) > 7 * 86400:
            return None
        limits = tokens = None
        try:
            with open(files[-1], "rb") as f:
                f.seek(max(0, os.path.getsize(files[-1]) - 400_000))
                for raw in f.read().splitlines():
                    if b"token_count" not in raw:
                        continue
                    try:
                        p = json.loads(raw).get("payload") or {}
                    except ValueError:
                        continue
                    if p.get("rate_limits"):
                        limits = p["rate_limits"]
                    tu = (p.get("info") or {}).get("total_token_usage")
                    if tu:
                        tokens = tu.get("total_tokens")
        except OSError:
            return None
        out = {"tokens": tokens}
        h = self.hub
        for key, name in (("primary", "ai.codex_5h"), ("secondary", "ai.codex_week")):
            lim = (limits or {}).get(key) or {}
            if lim.get("used_percent") is not None:
                out[key] = {"used": lim["used_percent"], "window": lim.get("window_minutes"),
                            "reset": lim.get("resets_in_seconds") or lim.get("resets_at")}
                h.set_value(f"ai.codex.{key}", lim["used_percent"], name, "%", "AI", GROUP_X, 0, 100)
        return out
