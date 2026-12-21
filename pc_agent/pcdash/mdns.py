"""Announces the web dashboard as <name>.local on the local network (mDNS / Bonjour).

Phones, tablets and PCs on the same network can then open http://sidedeck.local instead of the IP
address, and the link keeps working when the router gives the PC a new address.
iPhone, iPad, Mac, Windows and Linux resolve .local names; on Android it depends on the
version and browser, so the IP addresses stay available as well.

If another device already answers for the name, a free one is used (pcdash-2, pcdash-3...)."""
import logging
import re
import socket

log = logging.getLogger(__name__)

SERVICE = "_http._tcp.local."
_NAME_RE = re.compile(r"^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")


def clean_name(name):
    """The name as used on the network (lowercase, letters, digits, '-'), or "" if not valid."""
    name = str(name or "").strip().lower()
    if name.endswith(".local"):
        name = name[:-6]
    return name if _NAME_RE.match(name) else ""


class Announcer:
    def __init__(self, name, port, ips):
        self.base = clean_name(name)
        self.port = port
        self.ips = list(ips)
        self.name = ""          # the name in use, without .local ("" while not announced)
        self._zc = None
        self._info = None

    def _taken(self, zc, name):
        """True when another device already answers for name.local with other addresses."""
        from zeroconf import AddressResolverIPv4
        r = AddressResolverIPv4(f"{name}.local.")
        if not r.request(zc, 1500):
            return False
        return not set(r.parsed_addresses()) <= set(self.ips)

    def start(self):
        if not self.base or not self.ips:
            return ""
        from zeroconf import IPVersion, ServiceInfo, Zeroconf
        try:
            zc = Zeroconf(interfaces=self.ips, ip_version=IPVersion.V4Only)
        except Exception as e:  # noqa: BLE001 - port 5353 unavailable, no network...
            log.warning("mDNS: failed to start: %s", e)
            return ""
        try:
            name = self.base
            for n in range(2, 10):
                if not self._taken(zc, name):
                    break
                log.info("mDNS: %s.local is already in use by another device", name)
                name = f"{self.base}-{n}"
            host = socket.gethostname() or "PC"
            info = ServiceInfo(SERVICE, f"SideDeck Hub ({host}).{SERVICE}",
                               addresses=[socket.inet_aton(ip) for ip in self.ips], port=self.port,
                               properties={"path": "/"}, server=f"{name}.local.")
            zc.register_service(info, allow_name_change=True)
        except Exception as e:  # noqa: BLE001
            log.warning("mDNS: advertisement failed: %s", e)
            zc.close()
            return ""
        self._zc, self._info, self.name = zc, info, name
        log.info("mDNS: %s.local -> %s", name, ", ".join(self.ips))
        return name

    def stop(self):
        zc, self._zc = self._zc, None
        if zc:
            try:
                zc.unregister_all_services()
            except Exception:  # noqa: BLE001
                pass
            zc.close()
        self.name = ""
