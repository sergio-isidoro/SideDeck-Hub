"""AI coding assistants on this PC, read from their local session files (nothing is sent anywhere).

Supported assistants:
- Claude Code (~/.claude/projects/**/*.jsonl): 5-hour block usage, burn rate, active sessions.
- Codex CLI (~/.codex/sessions/**/*.jsonl): rate limit percentages and token usage.
- Gemini CLI (~/.gemini/tmp/**/chats/session-*.json or ~/.gemini/sessions/**/*.json): messages & tokens.
- Gemini / Antigravity (~/.gemini/antigravity/conversations/*.db + presence/*.lock): active/recent sessions.
- ChatGPT (ChatGPT.exe process, OpenAI desktop package folder, or open ChatGPT window title).
- GitHub Copilot (~/.copilot/session-state/* + VS Code github.copilot-chat session-store.db).
- Cursor / Continue (Cursor.exe process + ~/.continue/sessions/*.json).

Gives sensors (ai.*) and the "ai" info block for the AI widget."""
import ctypes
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
PROVIDER_RECENT_S = 24 * 3600
ACTIVE_S = 300               # a session with activity in the last 5 min is active
WORKING_S = 90
GROUP_C, GROUP_X = "Claude Code", "Codex"


def _ts(s):
    try:
        return dt.datetime.fromisoformat(str(s).replace("Z", "+00:00")).timestamp()
    except (AttributeError, ValueError, TypeError):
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


def _status_from_sessions(sessions, running_proc=False, running_window=False):
    if any(s.get("working") for s in sessions):
        return "working"
    if any(s.get("active") for s in sessions) or running_window:
        return "active"
    if running_proc:
        return "active"
    if sessions:
        return "recent"
    return "idle"


def _running_process_names():
    names = set()
    try:
        import psutil
        for p in psutil.process_iter(["name"]):
            n = (p.info.get("name") or "").lower()
            if n:
                names.add(n)
    except Exception:  # noqa: BLE001
        pass
    return names


def _visible_window_titles():
    if os.name != "nt":
        return []
    titles = []
    try:
        user32 = ctypes.windll.user32
        WNDENUMPROC = ctypes.WINFUNCTYPE(ctypes.c_bool, ctypes.c_void_p, ctypes.c_void_p)

        def _cb(hwnd, _lparam):
            if user32.IsWindowVisible(hwnd):
                length = user32.GetWindowTextLengthW(hwnd)
                if 0 < length <= 256:
                    buf = ctypes.create_unicode_buffer(length + 1)
                    user32.GetWindowTextW(hwnd, buf, length + 1)
                    titles.append(buf.value)
            return True

        user32.EnumWindows(WNDENUMPROC(_cb), 0)
    except Exception:  # noqa: BLE001
        pass
    return titles


def detect_gemini_provider(now, gemini_root=None):
    """Detects Gemini CLI session JSON files and Gemini / Antigravity conversations."""
    root = gemini_root or os.path.join(os.path.expanduser("~"), ".gemini")
    if not os.path.isdir(root):
        return None
    sessions = []
    total_tokens = 0
    total_msgs = 0

    # Gemini CLI chats (session-*.json)
    cli_patterns = [
        os.path.join(root, "tmp", "**", "chats", "session-*.json"),
        os.path.join(root, "sessions", "**", "*.json"),
    ]
    cli_files = []
    for pat in cli_patterns:
        cli_files.extend(glob.glob(pat, recursive=True))
    for path in sorted(set(cli_files), key=lambda p: os.path.getmtime(p) if os.path.exists(p) else 0, reverse=True)[:12]:
        try:
            mt = os.path.getmtime(path)
            if now - mt > PROVIDER_RECENT_S:
                continue
            with open(path, "r", encoding="utf-8", errors="replace") as f:
                doc = json.load(f)
            if not isinstance(doc, dict):
                continue
            msgs = doc.get("messages") or []
            if not isinstance(msgs, list):
                msgs = []
            toks = 0
            model = str(doc.get("model") or "")
            for m in msgs:
                if not isinstance(m, dict):
                    continue
                tinfo = m.get("tokens") or {}
                if isinstance(tinfo, dict):
                    toks += int(tinfo.get("total") or (int(tinfo.get("input") or 0) + int(tinfo.get("output") or 0)))
                if not model and m.get("model"):
                    model = str(m.get("model"))
            total_tokens += toks
            total_msgs += len(msgs)
            proj = os.path.basename(os.path.dirname(os.path.dirname(path))) or "Gemini CLI"
            title = str(doc.get("summary") or doc.get("title") or os.path.basename(path))[:60]
            sessions.append({
                "project": proj[:40],
                "title": title,
                "model": model.replace("models/", "")[:32],
                "tokens": toks,
                "last": int(mt * 1000),
                "active": now - mt <= ACTIVE_S,
                "working": now - mt <= WORKING_S,
            })
        except (OSError, ValueError):
            continue

    # Antigravity conversations (local SQLite db files + presence locks)
    ag_conv = os.path.join(root, "antigravity", "conversations")
    ag_locks = set()
    ag_pres = os.path.join(root, "antigravity", "presence")
    if os.path.isdir(ag_pres):
        try:
            for fn in os.listdir(ag_pres):
                if fn.endswith(".lock"):
                    ag_locks.add(fn[:-5])
        except OSError:
            pass
    if os.path.isdir(ag_conv):
        dbs = []
        try:
            for fn in os.listdir(ag_conv):
                if fn.endswith(".db"):
                    full = os.path.join(ag_conv, fn)
                    dbs.append((os.path.getmtime(full), fn[:-3], full))
        except OSError:
            pass
        for mt, cid, _full in sorted(dbs, reverse=True)[:8]:
            if now - mt > PROVIDER_RECENT_S and cid not in ag_locks:
                continue
            total_msgs += 1
            sessions.append({
                "project": "Antigravity",
                "title": cid[:8],
                "model": "gemini",
                "tokens": 0,
                "last": int(mt * 1000),
                "active": (cid in ag_locks) or (now - mt <= ACTIVE_S),
                "working": now - mt <= WORKING_S,
            })

    if not sessions:
        return None
    sessions.sort(key=lambda s: -s.get("last", 0))
    status = _status_from_sessions(sessions)
    active_n = sum(1 for s in sessions if s["active"])
    detail = f"{active_n} active" if active_n else f"{len(sessions)} recent"
    return {
        "id": "gemini",
        "name": "Gemini",
        "status": status,
        "detail": detail,
        "tokens": total_tokens,
        "msgs": total_msgs,
        "sessions": sessions[:6],
    }


def detect_chatgpt_provider(now, proc_names=None, window_titles=None, local_appdata=None):
    """Detects ChatGPT Desktop app / open ChatGPT browser window / OpenAI local package."""
    procs = proc_names if proc_names is not None else _running_process_names()
    titles = window_titles if window_titles is not None else _visible_window_titles()
    running_app = any(p in procs for p in ("chatgpt.exe", "chatgpt desktop.exe"))
    chat_wins = [t for t in titles if "chatgpt" in t.lower()]
    la = local_appdata if local_appdata is not None else os.environ.get("LOCALAPPDATA", "")

    has_install = False
    latest_mtime = 0.0
    if la:
        openai_dir = os.path.join(la, "OpenAI")
        if os.path.isdir(openai_dir):
            has_install = True
            try:
                latest_mtime = max(latest_mtime, os.path.getmtime(openai_dir))
            except OSError:
                pass
        pkg_dir = os.path.join(la, "Packages")
        if os.path.isdir(pkg_dir):
            try:
                for entry in os.listdir(pkg_dir):
                    if "openai.chatgpt" in entry.lower():
                        has_install = True
                        full = os.path.join(pkg_dir, entry)
                        latest_mtime = max(latest_mtime, os.path.getmtime(full))
            except OSError:
                pass

    if not running_app and not chat_wins and not (has_install and latest_mtime and now - latest_mtime < PROVIDER_RECENT_S):
        return None
    sessions = []
    if chat_wins:
        for t in chat_wins[:3]:
            sessions.append({
                "project": "ChatGPT",
                "title": t[:60],
                "model": "gpt",
                "tokens": 0,
                "last": int(now * 1000),
                "active": True,
                "working": False,
            })
    elif running_app:
        sessions.append({
            "project": "ChatGPT Desktop",
            "title": "Running",
            "model": "gpt",
            "tokens": 0,
            "last": int(now * 1000),
            "active": True,
            "working": False,
        })
    status = "active" if (running_app or chat_wins) else "recent"
    detail = "Open" if (running_app or chat_wins) else "Installed"
    return {
        "id": "chatgpt",
        "name": "ChatGPT",
        "status": status,
        "detail": detail,
        "tokens": 0,
        "msgs": len(sessions),
        "sessions": sessions[:4],
    }


def detect_copilot_provider(now, copilot_root=None, vscode_copilot_dir=None):
    """Detects GitHub Copilot CLI session-state and VS Code Copilot Chat store."""
    root = copilot_root or os.path.join(os.path.expanduser("~"), ".copilot")
    vsc_dir = vscode_copilot_dir or os.path.join(
        os.environ.get("APPDATA", ""), "Code", "User", "globalStorage", "github.copilot-chat"
    )
    sessions = []
    ss_dir = os.path.join(root, "session-state")
    if os.path.isdir(ss_dir):
        try:
            entries = os.listdir(ss_dir)
        except OSError:
            entries = []
        for entry in entries:
            if entry.startswith("."):
                continue
            dpath = os.path.join(ss_dir, entry)
            if not os.path.isdir(dpath):
                continue
            try:
                files = os.listdir(dpath)
                inuse = any(fn.startswith("inuse.") for fn in files)
                ev_path = os.path.join(dpath, "events.jsonl")
                ws_path = os.path.join(dpath, "workspace.yaml")
                mt = max(
                    [os.path.getmtime(dpath)]
                    + ([os.path.getmtime(ev_path)] if os.path.isfile(ev_path) else [])
                    + ([os.path.getmtime(ws_path)] if os.path.isfile(ws_path) else [])
                )
                if not inuse and now - mt > PROVIDER_RECENT_S:
                    continue
                proj = "Copilot"
                if os.path.isfile(ws_path):
                    with open(ws_path, "r", encoding="utf-8", errors="replace") as f:
                        for ln in f.read(2048).splitlines():
                            if ln.strip().startswith("cwd:"):
                                cwd = ln.split(":", 1)[1].strip().strip("'\"")
                                if cwd:
                                    proj = os.path.basename(cwd.rstrip("\\/")) or proj
                                break
                sessions.append({
                    "project": proj[:40],
                    "title": entry[:8],
                    "model": "copilot",
                    "tokens": 0,
                    "last": int(mt * 1000),
                    "active": inuse or (now - mt <= ACTIVE_S),
                    "working": now - mt <= WORKING_S,
                })
            except OSError:
                continue

    store_db = os.path.join(vsc_dir, "session-store.db")
    if os.path.isfile(store_db):
        try:
            mt = os.path.getmtime(store_db)
            if now - mt <= PROVIDER_RECENT_S:
                sessions.append({
                    "project": "VS Code",
                    "title": "Copilot Chat",
                    "model": "copilot",
                    "tokens": 0,
                    "last": int(mt * 1000),
                    "active": now - mt <= ACTIVE_S,
                    "working": now - mt <= WORKING_S,
                })
        except OSError:
            pass

    if not sessions:
        return None
    sessions.sort(key=lambda s: -s.get("last", 0))
    status = _status_from_sessions(sessions)
    active_n = sum(1 for s in sessions if s["active"])
    detail = f"{active_n} active" if active_n else f"{len(sessions)} recent"
    return {
        "id": "copilot",
        "name": "Copilot",
        "status": status,
        "detail": detail,
        "tokens": 0,
        "msgs": len(sessions),
        "sessions": sessions[:6],
    }


def detect_cursor_continue_provider(now, continue_root=None, proc_names=None):
    """Detects Cursor IDE running and Continue.dev local sessions."""
    procs = proc_names if proc_names is not None else _running_process_names()
    root = continue_root or os.path.join(os.path.expanduser("~"), ".continue", "sessions")
    sessions = []
    if os.path.isdir(root):
        for path in sorted(glob.glob(os.path.join(root, "*.json")), key=os.path.getmtime, reverse=True)[:8]:
            try:
                mt = os.path.getmtime(path)
                if now - mt > PROVIDER_RECENT_S:
                    continue
                with open(path, "r", encoding="utf-8", errors="replace") as f:
                    doc = json.load(f)
                title = str((doc or {}).get("title") or os.path.basename(path))[:60] if isinstance(doc, dict) else os.path.basename(path)
                sessions.append({
                    "project": "Continue",
                    "title": title,
                    "model": "",
                    "tokens": 0,
                    "last": int(mt * 1000),
                    "active": now - mt <= ACTIVE_S,
                    "working": now - mt <= WORKING_S,
                })
            except (OSError, ValueError):
                continue
    cursor_on = "cursor.exe" in procs
    if cursor_on:
        sessions.insert(0, {
            "project": "Cursor",
            "title": "Running",
            "model": "",
            "tokens": 0,
            "last": int(now * 1000),
            "active": True,
            "working": False,
        })
    if not sessions:
        return None
    status = _status_from_sessions(sessions, running_proc=cursor_on)
    return {
        "id": "cursor",
        "name": "Cursor / Continue",
        "status": status,
        "detail": "Running" if cursor_on else f"{len(sessions)} recent",
        "tokens": 0,
        "msgs": len(sessions),
        "sessions": sessions[:4],
    }


def detect_other_providers(now, gemini_root=None, copilot_root=None, vscode_copilot_dir=None,
                           continue_root=None, proc_names=None, window_titles=None, local_appdata=None):
    procs = proc_names if proc_names is not None else _running_process_names()
    titles = window_titles if window_titles is not None else _visible_window_titles()
    out = []
    for res in (
        detect_gemini_provider(now, gemini_root=gemini_root),
        detect_chatgpt_provider(now, proc_names=procs, window_titles=titles, local_appdata=local_appdata),
        detect_copilot_provider(now, copilot_root=copilot_root, vscode_copilot_dir=vscode_copilot_dir),
        detect_cursor_continue_provider(now, continue_root=continue_root, proc_names=procs),
    ):
        if res:
            out.append(res)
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
        providers = detect_other_providers(now)
        if providers:
            info["providers"] = providers
        active_tools = (1 if claude and any(s.get("active") for s in claude.get("sessions", [])) else 0)
        active_tools += (1 if codex else 0)
        active_tools += sum(1 for p in providers if p.get("status") in ("active", "working"))
        if claude or codex or providers:
            self.hub.set_value("ai.tools.active", active_tools, "ai.active_tools", "", "AI", "AI Tools")
            self.hub.set_info("ai", info)
        else:
            self.hub.set_info("ai", None)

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
                             "working": now - f.last <= WORKING_S and f.last_role == "user"})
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
