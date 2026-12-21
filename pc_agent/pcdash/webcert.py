"""HTTPS certificates for the web dashboard.

Browsers only install a site as an app (and only keep the screen on) on a secure connection.
On a local network there is no public certificate, so the agent makes its own small certificate
authority once, and a server certificate signed by it for this PC's addresses. The user installs
the authority's certificate (ca.crt) once on each phone or tablet; after that the browser trusts
https://<PC>:<port>/ without warnings.

The authority is limited by name constraints to private addresses and this PC's names, so even
if its key leaked it could not be used for real internet sites.

Files live in CONFIG_DIR/web (only readable by this Windows user, like the rest of the config)."""
import datetime
import ipaddress
import json
import logging
import os
import socket

from .config import CONFIG_DIR

log = logging.getLogger(__name__)

DIR = os.path.join(CONFIG_DIR, "web")
CA_KEY, CA_CRT = os.path.join(DIR, "ca.key"), os.path.join(DIR, "ca.crt")
SRV_KEY, SRV_CRT = os.path.join(DIR, "server.key"), os.path.join(DIR, "server.crt")
SRV_INFO = os.path.join(DIR, "server.json")

PRIVATE_NETS = ["10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8", "169.254.0.0/16", "100.64.0.0/10"]
SERVER_DAYS = 397
RENEW_DAYS = 30


def _now():
    return datetime.datetime.now(datetime.timezone.utc)


def _hostnames(extra=()):
    names = ["localhost"]
    h = socket.gethostname().strip().lower()
    if h and h not in names:
        names += [h, h + ".local"]
    for n in extra:                       # the dashboard name, e.g. sidedeck and sidedeck.local
        n = str(n).strip().lower()
        if n and n not in names:
            names.append(n)
    return names


def _write(path, data):
    tmp = path + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, path)


def _load_ca():
    from cryptography import x509
    from cryptography.hazmat.primitives import serialization
    with open(CA_KEY, "rb") as f:
        key = serialization.load_pem_private_key(f.read(), None)
    with open(CA_CRT, "rb") as f:
        cert = x509.load_pem_x509_certificate(f.read())
    return key, cert


def _make_ca():
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID
    key = ec.generate_private_key(ec.SECP256R1())
    host = socket.gethostname() or "PC"
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, f"SideDeck Hub ({host})"),
                      x509.NameAttribute(NameOID.ORGANIZATION_NAME, "SideDeck Hub local")])
    permitted = [x509.IPAddress(ipaddress.ip_network(n)) for n in PRIVATE_NETS]
    permitted += [x509.DNSName(n) for n in _hostnames()] + [x509.DNSName("local")]
    now = _now()
    cert = (x509.CertificateBuilder()
            .subject_name(name).issuer_name(name).public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(days=1))
            .not_valid_after(now + datetime.timedelta(days=3650))
            .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True)
            .add_extension(x509.KeyUsage(digital_signature=False, content_commitment=False, key_encipherment=False,
                                         data_encipherment=False, key_agreement=False, key_cert_sign=True,
                                         crl_sign=True, encipher_only=False, decipher_only=False), critical=True)
            .add_extension(x509.NameConstraints(permitted_subtrees=permitted, excluded_subtrees=None), critical=True)
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()), critical=False)
            .sign(key, hashes.SHA256()))
    os.makedirs(DIR, exist_ok=True)
    _write(CA_KEY, key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                     serialization.NoEncryption()))
    _write(CA_CRT, cert.public_bytes(serialization.Encoding.PEM))
    for p in (SRV_CRT, SRV_KEY, SRV_INFO):   # an old server certificate is signed by the old authority
        if os.path.exists(p):
            os.remove(p)
    log.info("Web: certificate authority created")
    return key, cert


def _ca():
    if os.path.exists(CA_KEY) and os.path.exists(CA_CRT):
        try:
            key, cert = _load_ca()
            if cert.not_valid_after_utc - _now() > datetime.timedelta(days=RENEW_DAYS):
                return key, cert
        except Exception as e:  # noqa: BLE001
            log.warning("Web: unreadable certificate authority (%s): generating new one", e)
    return _make_ca()


def _san_list(ips, extra=()):
    names = _hostnames(extra)
    ips = sorted({"127.0.0.1", *[i for i in ips if _is_private(i)]})
    return names, ips


def _is_private(ip):
    try:
        a = ipaddress.ip_address(ip)
    except ValueError:
        return False
    return any(a in ipaddress.ip_network(n) for n in PRIVATE_NETS)


def ensure(ips, extra_names=()):
    """Makes sure a server certificate for these addresses exists. Returns (certfile, keyfile).
    A new one is only made when the addresses change or it is about to expire."""
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID
    ca_key, ca_cert = _ca()
    names, ips = _san_list(ips, extra_names)
    want = {"names": names, "ips": ips, "ca": fingerprint(ca_cert)}
    try:
        with open(SRV_INFO, encoding="utf-8") as f:
            info = json.load(f)
        with open(SRV_CRT, "rb") as f:
            cur = x509.load_pem_x509_certificate(f.read())
        if (all(info.get(k) == v for k, v in want.items()) and os.path.exists(SRV_KEY)
                and cur.not_valid_after_utc - _now() > datetime.timedelta(days=RENEW_DAYS)):
            return SRV_CRT, SRV_KEY
    except (OSError, ValueError):
        pass
    key = ec.generate_private_key(ec.SECP256R1())
    now = _now()
    san = [x509.DNSName(n) for n in names] + [x509.IPAddress(ipaddress.ip_address(i)) for i in ips]
    cert = (x509.CertificateBuilder()
            .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, names[1] if len(names) > 1 else names[0])]))
            .issuer_name(ca_cert.subject).public_key(key.public_key())
            .serial_number(x509.random_serial_number())
            .not_valid_before(now - datetime.timedelta(days=1))
            .not_valid_after(now + datetime.timedelta(days=SERVER_DAYS))
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
            .add_extension(x509.KeyUsage(digital_signature=True, content_commitment=False, key_encipherment=False,
                                         data_encipherment=False, key_agreement=False, key_cert_sign=False,
                                         crl_sign=False, encipher_only=False, decipher_only=False), critical=True)
            .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
            .add_extension(x509.SubjectAlternativeName(san), critical=False)
            .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(ca_key.public_key()), critical=False)
            .sign(ca_key, hashes.SHA256()))
    _write(SRV_KEY, key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                      serialization.NoEncryption()))
    # the chain: server first, then the authority
    _write(SRV_CRT, cert.public_bytes(serialization.Encoding.PEM) + ca_cert.public_bytes(serialization.Encoding.PEM))
    with open(SRV_INFO, "w", encoding="utf-8") as f:
        json.dump(want, f)
    log.info("Web: server certificate for %s", ", ".join(names + ips))
    return SRV_CRT, SRV_KEY


def ssl_context(ips, extra_names=()):
    import ssl
    crt, key = ensure(ips, extra_names)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(crt, key)
    return ctx


def fingerprint(cert=None):
    """SHA-256 of the authority certificate, shown on the PC and on the setup page to compare."""
    from cryptography.hazmat.primitives import hashes
    if cert is None:
        if not os.path.exists(CA_CRT):
            return ""
        try:
            cert = _load_ca()[1]
        except Exception:  # noqa: BLE001
            return ""
    return cert.fingerprint(hashes.SHA256()).hex(":").upper()


def ca_der():
    """The authority certificate in DER (the .crt that phones install), or None."""
    from cryptography import x509
    from cryptography.hazmat.primitives import serialization
    try:
        with open(CA_CRT, "rb") as f:
            return x509.load_pem_x509_certificate(f.read()).public_bytes(serialization.Encoding.DER)
    except (OSError, ValueError):
        return None


def reset():
    """Deletes the authority and server certificate (devices must install the new one)."""
    for p in (CA_KEY, CA_CRT, SRV_KEY, SRV_CRT, SRV_INFO):
        try:
            os.remove(p)
        except OSError:
            pass
