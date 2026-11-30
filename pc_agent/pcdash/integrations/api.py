"""Local HTTP API: other programs send values and notifications to the phones, and Claude Code
asks the phones for permission. Every request needs the token shown in Settings:
    Authorization: Bearer <token>

    GET  /api/ping                              -> {"ok": true, "agent": "1.0.0"}
    POST /api/push    {"id": "room_temp", "value": 21.5, "name": "Room", "unit": "°C"}
                      or {"values": [{...}, {...}]}   -> sensors api.<id>, in the catalog like any other
    POST /api/notify  {"title": "Build done", "text": "...", "level": "info|ok|warn|crit"}
    POST /api/claude/permission   (the PermissionRequest hook of Claude Code: see claude_hook())

It listens on 127.0.0.1 (port 47802 by default) and, when the web dashboard is on, also under
/api/ on the web port, for other devices on the network."""
import hmac
import json
import logging
import os
import re
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from ..config import APP_VERSION, CONFIG_DIR
from ..i18n import t

log = logging.getLogger(__name__)
MAX_BODY = 1_000_000
_ID = re.compile(r"[^a-z0-9_.-]")


def new_token():
    import secrets
    return secrets.token_urlsafe(24)


class Api:
    def __init__(self, config, hub):
        self.config = config
        self.hub = hub
        self._http = None

    # ---------- requests
    def authorized(self, headers, path):
        token = self.config["api_token"] or ""
        if not token:
            return False
        got = headers.get("authorization", "")
        got = got[7:].strip() if got.lower().startswith("bearer ") else ""
        if not got and "token=" in path:
            got = path.split("token=", 1)[1].split("&")[0]
        return hmac.compare_digest(got.encode(), token.encode())

    def handle(self, method, path, headers, body, addr=None):
        """-> (HTTP status line, dict). Never raises."""
        route = path.split("?", 1)[0]
        if not self.authorized(headers, path):
            return "401 Unauthorized", {"ok": False, "error": "token"}
        try:
            data = json.loads(body.decode("utf-8") or "{}") if body else {}
        except ValueError:
            return "400 Bad Request", {"ok": False, "error": "json"}
        try:
            if route == "/api/ping":
                return "200 OK", {"ok": True, "agent": APP_VERSION}
            if method != "POST":
                return "405 Method Not Allowed", {"ok": False}
            if route == "/api/push":
                items = data.get("values") if isinstance(data.get("values"), list) else [data]
                n = 0
                for it in items[:100]:
                    sid = _ID.sub("_", str(it.get("id", "")).lower())[:40]
                    value = it.get("value")
                    if not sid or not isinstance(value, (int, float)) or isinstance(value, bool):
                        continue
                    self.hub.set_value("api." + sid, float(value), str(it.get("name") or sid)[:60],
                                       str(it.get("unit") or "")[:8], "Custom", str(it.get("group") or "API")[:40],
                                       it.get("min"), it.get("max"))
                    n += 1
                return "200 OK", {"ok": True, "count": n}
            if route == "/api/notify":
                self.hub.notify(data.get("title") or "SideDeck Hub", data.get("text") or "", data.get("level") or "info")
                return "200 OK", {"ok": True}
            if route == "/api/claude/permission":
                return "200 OK", self.claude_permission(data)
            return "404 Not Found", {"ok": False, "error": "route"}
        except Exception as e:  # noqa: BLE001
            log.warning("API %s: %s", route, e)
            return "500 Internal Server Error", {"ok": False, "error": str(e)}

    # ---------- Claude Code permission prompts
    def claude_permission(self, data):
        """The PermissionRequest hook: asks the phones. No answer (or no phone) -> {} and
        Claude Code shows its own prompt as usual."""
        if not self.config["claude_ask"]:
            return {}
        tool = str(data.get("tool_name") or "?")
        inp = data.get("tool_input") or {}
        project = os.path.basename(str(data.get("cwd") or "").rstrip("\\/"))
        if tool == "Bash":
            detail = inp.get("command") or ""
        elif inp.get("file_path"):
            detail = inp["file_path"]
        elif inp.get("url"):
            detail = inp["url"]
        else:
            detail = json.dumps(inp, ensure_ascii=False)[:600]
        desc = inp.get("description") or ""
        text = "\n".join(x for x in (desc, str(detail)[:1500], f"{t('ai.project')}: {project}" if project else "") if x)
        answer = self.hub.ask(f"Claude Code · {tool}", text,
                              [("allow", t("ai.allow"), "primary"), ("deny", t("ai.deny"), "danger")],
                              timeout=float(self.config["claude_ask_timeout"]))
        if answer not in ("allow", "deny"):
            return {}
        log.info("Claude Code %s: %s no telemóvel", tool, "permitido" if answer == "allow" else "recusado")
        decision = {"behavior": answer}
        if answer == "deny":
            decision["message"] = t("ai.denied_msg")
        return {"hookSpecificOutput": {"hookEventName": "PermissionRequest", "decision": decision}}

    def claude_hook(self):
        """Writes the hook script and returns (script path, settings.json snippet)."""
        path = os.path.join(CONFIG_DIR, "claude_hook.ps1")
        timeout = int(self.config["claude_ask_timeout"]) + 10
        script = (
            "# SideDeck Hub: asks the phones before Claude Code runs a tool (PermissionRequest hook).\r\n"
            "# Without an answer it prints nothing, and Claude Code shows its own prompt.\r\n"
            "$ErrorActionPreference = 'SilentlyContinue'\r\n"
            "[Console]::InputEncoding = [Text.Encoding]::UTF8\r\n"
            "[Console]::OutputEncoding = [Text.Encoding]::UTF8\r\n"
            "$in = [Console]::In.ReadToEnd()\r\n"
            "try {\r\n"
            f"  $r = Invoke-WebRequest -UseBasicParsing -Method Post -Uri 'http://127.0.0.1:{int(self.config['api_port'])}"
            "/api/claude/permission' `\r\n"
            f"    -Headers @{{Authorization = 'Bearer {self.config['api_token']}'}} -ContentType 'application/json; charset=utf-8' `\r\n"
            f"    -Body ([Text.Encoding]::UTF8.GetBytes($in)) -TimeoutSec {timeout}\r\n"
            "  [Console]::Out.Write($r.Content)\r\n"
            "} catch { }\r\n"
            "exit 0\r\n")
        os.makedirs(CONFIG_DIR, exist_ok=True)
        with open(path, "w", encoding="utf-8-sig", newline="") as f:
            f.write(script)
        snippet = {"hooks": {"PermissionRequest": [{"matcher": "*", "hooks": [{
            "type": "command", "command": "powershell.exe",
            "args": ["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", path],
            "timeout": timeout + 5}]}]}}
        return path, json.dumps(snippet, indent=2)

    # ---------- the localhost listener
    def start(self):
        if not self.config["api_enabled"] or self._http:
            return
        api = self

        class Handler(BaseHTTPRequestHandler):
            server_version = "SideDeckHub"

            def _go(self):
                n = int(self.headers.get("Content-Length") or 0)
                body = self.rfile.read(min(n, MAX_BODY)) if n else b""
                headers = {k.lower(): v for k, v in self.headers.items()}
                status, data = api.handle(self.command, self.path, headers, body, self.client_address)
                out = json.dumps(data, ensure_ascii=False).encode()
                self.send_response(int(status.split()[0]))
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(out)))
                self.end_headers()
                self.wfile.write(out)

            do_GET = do_POST = _go

            def log_message(self, *a):
                pass

        try:
            self._http = ThreadingHTTPServer(("127.0.0.1", int(self.config["api_port"])), Handler)
            self._http.daemon_threads = True
        except OSError as e:
            log.warning("API local: porta %s indisponível: %s", self.config["api_port"], e)
            self._http = None
            return
        threading.Thread(target=self._http.serve_forever, name="api", daemon=True).start()
        log.info("API local: http://127.0.0.1:%s/api/", self.config["api_port"])

    def stop(self):
        if self._http:
            self._http.shutdown()
            self._http.server_close()
            self._http = None
