"""Web browser transport: a small HTTP server on the local network that serves the web client
(pcdash/webclient) and accepts WebSocket connections at /ws.

Each WebSocket text message is one protocol message (the same JSON as on Bluetooth),
so a browser is just another ClientSession, with kind "web". Browsers always need approval on
the PC, even when approval is turned off for phones.

Only the standard library: HTTP/1.1 GET and the RFC 6455 handshake and framing."""
import base64
import hashlib
import logging
import mimetypes
import json
import os
import select
import socket
import ssl
import struct
import threading
import time

log = logging.getLogger(__name__)

WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
MAX_MESSAGE = 1 << 20          # a phone never sends more than a few KB
MAX_HEADER = 16384
STATIC_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "webclient")
STATIC_TYPES = {".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8",
                ".css": "text/css; charset=utf-8", ".json": "application/json", ".svg": "image/svg+xml",
                ".png": "image/png", ".ico": "image/x-icon", ".webmanifest": "application/manifest+json"}


# reachable over plain HTTP while HTTPS is on: the page that explains how to install the certificate
SETUP_FILES = {"/setup.html", "/setup.js", "/app.css", "/i18n.js", "/icon.svg", "/ca.crt", "/ca.json"}
CSP = ("Content-Security-Policy: default-src 'self'; connect-src 'self' ws: wss: https:; img-src 'self' data:; media-src 'self' blob:; "
       "style-src 'self' 'unsafe-inline'; worker-src 'self'; manifest-src 'self'; frame-ancestors 'none'\r\n"
       "Referrer-Policy: no-referrer\r\n")


class WebSocketTransport:
    """Same interface as SocketTransport: recv() returns bytes ending in a newline per message,
    or b"" when nothing arrived within the timeout.

    On TLS one SSL object must not read and write at the same time from two threads, so reads
    wait with select() outside the lock and then read without blocking inside it."""

    def __init__(self, sock, rest=b""):
        self.sock = sock
        self.tls = isinstance(sock, ssl.SSLSocket)
        self.sock.settimeout(10.0 if self.tls else 1.0)
        self._buf = bytearray(rest)
        self._frag = bytearray()
        self._lock = threading.Lock()
        self._closed = False

    # ---- sending
    def _frame(self, opcode, payload):
        n = len(payload)
        if n < 126:
            head = struct.pack("!BB", 0x80 | opcode, n)
        elif n < 65536:
            head = struct.pack("!BBH", 0x80 | opcode, 126, n)
        else:
            head = struct.pack("!BBQ", 0x80 | opcode, 127, n)
        with self._lock:
            self.sock.sendall(head + payload)

    def send(self, data):
        self._frame(0x1, data.rstrip(b"\n"))

    # ---- receiving
    def _parse(self):
        """Takes complete frames out of the buffer. Returns the finished text messages."""
        out = []
        while True:
            b = self._buf
            if len(b) < 2:
                return out
            fin, opcode = b[0] & 0x80, b[0] & 0x0F
            masked, n = b[1] & 0x80, b[1] & 0x7F
            pos = 2
            if n == 126:
                if len(b) < 4:
                    return out
                n = struct.unpack_from("!H", b, 2)[0]
                pos = 4
            elif n == 127:
                if len(b) < 10:
                    return out
                n = struct.unpack_from("!Q", b, 2)[0]
                pos = 10
            if n > MAX_MESSAGE:
                raise ConnectionError("mensagem demasiado grande")
            if not masked:
                raise ConnectionError("frame sem máscara")   # browsers always mask
            if len(b) < pos + 4 + n:
                return out
            mask = b[pos:pos + 4]
            data = bytes(c ^ mask[i & 3] for i, c in enumerate(b[pos + 4:pos + 4 + n]))
            del b[:pos + 4 + n]
            if opcode == 0x8:                       # close
                try:
                    self._frame(0x8, data[:2])
                except OSError:
                    pass
                raise ConnectionError("ligação fechada")
            if opcode == 0x9:                       # ping
                self._frame(0xA, data)
                continue
            if opcode == 0xA:                       # pong
                continue
            if opcode in (0x0, 0x1, 0x2):
                self._frag += data
                if len(self._frag) > MAX_MESSAGE:
                    raise ConnectionError("mensagem demasiado grande")
                if fin:
                    out.append(bytes(self._frag) + b"\n")
                    self._frag.clear()

    def _tls_read(self):
        if not self.sock.pending():
            r, _, _ = select.select([self.sock], [], [], 1.0)
            if not r:
                return None
        with self._lock:
            self.sock.settimeout(0.0)
            try:
                return self.sock.recv(65536)
            except (ssl.SSLWantReadError, ssl.SSLWantWriteError, BlockingIOError):
                return None                 # only part of a TLS record so far
            finally:
                self.sock.settimeout(10.0)

    def recv(self):
        out = self._parse()
        if out:
            return b"".join(out)
        try:
            data = self._tls_read() if self.tls else self.sock.recv(65536)
        except socket.timeout:
            return b""
        if data is None:
            return b""
        if not data:
            raise ConnectionError("ligação fechada")
        self._buf += data
        return b"".join(self._parse())

    def close(self):
        if self._closed:
            return
        self._closed = True
        try:
            self._frame(0x8, struct.pack("!H", 1000))
        except OSError:
            pass
        try:
            self.sock.close()
        except OSError:
            pass


def _read_request(sock):
    """Reads the request head. Returns (method, path, headers, rest) or None."""
    sock.settimeout(10)
    buf = b""
    while b"\r\n\r\n" not in buf:
        chunk = sock.recv(4096)
        if not chunk:
            return None
        buf += chunk
        if len(buf) > MAX_HEADER:
            return None
    head, rest = buf.split(b"\r\n\r\n", 1)
    lines = head.decode("iso-8859-1").split("\r\n")
    parts = lines[0].split(" ")
    if len(parts) != 3:
        return None
    headers = {}
    for line in lines[1:]:
        k, _, v = line.partition(":")
        headers[k.strip().lower()] = v.strip()
    return parts[0], parts[1], headers, rest


def _respond(sock, status, body=b"", ctype="text/plain; charset=utf-8", extra="", cache="no-cache"):
    head = (f"HTTP/1.1 {status}\r\nContent-Type: {ctype}\r\nContent-Length: {len(body)}\r\n"
            f"Cache-Control: {cache}\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n{extra}\r\n")
    sock.sendall(head.encode("iso-8859-1") + body)


def _static(path):
    """Maps a URL path to a file inside STATIC_DIR, or None. Nothing outside it is ever served."""
    path = path.split("?", 1)[0].split("#", 1)[0]
    if path in ("", "/"):
        path = "/index.html"
    name = os.path.normpath(path.lstrip("/"))
    if name.startswith("..") or os.path.isabs(name) or ":" in name:
        return None
    full = os.path.join(STATIC_DIR, name)
    if not full.startswith(STATIC_DIR + os.sep) or not os.path.isfile(full):
        return None
    return full


def _peek(sock):
    sock.settimeout(10)
    try:
        return sock.recv(1, socket.MSG_PEEK)
    except OSError:
        return b""


api_handler = None   # integrations.api.Api.handle, for /api/ requests from the network


def _read_body(sock, headers, rest, limit=1_000_000):
    n = min(int(headers.get("content-length") or 0), limit)
    body = rest[:n]
    while len(body) < n:
        chunk = sock.recv(min(65536, n - len(body)))
        if not chunk:
            break
        body += chunk
    return body


def handle_connection(sock, addr, on_websocket, https=None):
    """Serves one TCP connection: a static file, or a WebSocket handed to `on_websocket`.
    https: None, or {"ctx": SSLContext, "fingerprint": str}. Then TLS and plain HTTP share the port:
    plain HTTP only serves the certificate setup page and sends everything else there.
    Closes the socket unless it was handed over."""
    handed = False
    try:
        secure = False
        if https:
            first = _peek(sock)
            if not first:
                return False
            if first == b"\x16":                    # TLS ClientHello
                try:
                    sock = https["ctx"].wrap_socket(sock, server_side=True)
                except (ssl.SSLError, OSError) as e:
                    log.debug("Web: TLS de %s falhou: %s", addr[0], e)   # e.g. the certificate is not trusted yet
                    return False
                secure = True
        req = _read_request(sock)
        if req is None:
            return False
        method, path, headers, rest = req
        route = path.split("?", 1)[0].split("#", 1)[0]
        if route.startswith("/api/") and api_handler:
            status, data = api_handler(method, path, headers, _read_body(sock, headers, rest), addr)
            _respond(sock, status, json.dumps(data, ensure_ascii=False).encode(), "application/json; charset=utf-8")
            return False
        if https and not secure and route not in SETUP_FILES:
            if route == "/ws":
                _respond(sock, "403 Forbidden", b"https")
            else:
                _respond(sock, "302 Found", b"", extra="Location: /setup.html\r\n")
            return False
        if route == "/ws":
            key = headers.get("sec-websocket-key")
            if method != "GET" or "websocket" not in headers.get("upgrade", "").lower() or not key:
                _respond(sock, "400 Bad Request", b"WebSocket only")
                return False
            # only pages from this server may open the socket (no other site in the user's browser)
            origin = headers.get("origin", "")
            host = headers.get("host", "")
            if origin and origin.split("://", 1)[-1] != host:
                log.warning("Web: origem recusada %s (host %s)", origin, host)
                _respond(sock, "403 Forbidden", b"origin")
                return False
            accept = base64.b64encode(hashlib.sha1((key + WS_GUID).encode()).digest()).decode()
            sock.sendall(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                          f"Sec-WebSocket-Accept: {accept}\r\n\r\n").encode())
            on_websocket(WebSocketTransport(sock, rest), addr)
            handed = True
            return True
        if method not in ("GET", "HEAD"):
            _respond(sock, "405 Method Not Allowed", b"")
            return False
        if route == "/ca.json":
            body = json.dumps({"https": bool(https), "secure": secure,
                               "fingerprint": https["fingerprint"] if https else "",
                               "port": https.get("port") if https else None}).encode()
            _respond(sock, "200 OK", b"" if method == "HEAD" else body, "application/json")
            return False
        if route == "/ca.crt":
            der = https and https.get("der")
            if not der:
                _respond(sock, "404 Not Found", b"Not found")
                return False
            _respond(sock, "200 OK", b"" if method == "HEAD" else der, "application/x-x509-ca-cert",
                     'Content-Disposition: attachment; filename="sidedeck-hub-ca.crt"\r\n')
            return False
        if route.startswith("/media/"):
            # a picture of the IMAGE widget (media.py): its name is its content's hash, so it never changes
            from . import media
            got = media.read(route[len("/media/"):])
            if not got:
                _respond(sock, "404 Not Found", b"Not found")
                return False
            data, mime = got
            _respond(sock, "200 OK", b"" if method == "HEAD" else data, mime, cache="max-age=31536000, immutable")
            return False
        full = _static(path)
        if full is None:
            _respond(sock, "404 Not Found", b"Not found")
            return False
        with open(full, "rb") as f:
            body = f.read()
        ext = os.path.splitext(full)[1].lower()
        ctype = STATIC_TYPES.get(ext) or mimetypes.guess_type(full)[0] or "application/octet-stream"
        _respond(sock, "200 OK", b"" if method == "HEAD" else body, ctype, CSP)
        return False
    except (OSError, ValueError, UnicodeError) as e:
        log.debug("Web: pedido de %s falhou: %s", addr, e)
        return False
    finally:
        if not handed:
            try:
                sock.close()
            except OSError:
                pass


_addr_cache = (0.0, [])


def local_addresses():
    """IPv4 addresses of this PC on the local network, for the URL shown to the user
    (cached for 30 s: the interface asks every second)."""
    global _addr_cache
    if time.monotonic() - _addr_cache[0] < 30:
        return list(_addr_cache[1])
    out = _local_addresses()
    _addr_cache = (time.monotonic(), out)
    return list(out)


def _local_addresses():
    out = []
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127.") and not ip.startswith("169.254.") and ip not in out:
                out.append(ip)
    except OSError:
        pass
    try:  # the address used for the default route, first
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("192.0.2.1", 9))   # TEST-NET: nothing is sent
        ip = s.getsockname()[0]
        s.close()
        if ip in out:
            out.remove(ip)
        if not ip.startswith("127."):
            out.insert(0, ip)
    except OSError:
        pass
    return out
