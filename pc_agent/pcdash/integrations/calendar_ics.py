"""Calendar: events of the next 7 days from iCalendar (.ics) links, for example the
"secret address in iCal format" of a Google Calendar or a published Outlook calendar, and from .ics files
imported on the PC ("file:<name>.ics", kept in CONFIG_DIR/calendars). Fetched every 15 minutes; sent as the
"calendar" info block, with the minutes before each event at which the devices show a notice ("notice").

Handles single events, all-day events, time zones written as UTC (Z) or as local time,
and simple repeats (RRULE with FREQ=DAILY/WEEKLY/MONTHLY/YEARLY, INTERVAL, COUNT, UNTIL, BYDAY)."""
import datetime as dt
import logging
import re
import time

from . import Worker, http

log = logging.getLogger(__name__)
DAYS_AHEAD = 7
MAX_EVENTS = 40
WEEKDAYS = ["MO", "TU", "WE", "TH", "FR", "SA", "SU"]


def _unfold(text):
    return re.sub(r"\r?\n[ \t]", "", text)


def _unescape(v):
    return v.replace("\\n", "\n").replace("\\N", "\n").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")


def _parse_dt(value, params):
    """-> (datetime in local time, all_day)"""
    value = value.strip()
    if "VALUE=DATE" in params or re.fullmatch(r"\d{8}", value):
        return dt.datetime.strptime(value[:8], "%Y%m%d"), True
    utc = value.endswith("Z")
    d = dt.datetime.strptime(value.rstrip("Z")[:15], "%Y%m%dT%H%M%S")
    if utc:
        d = d.replace(tzinfo=dt.timezone.utc).astimezone().replace(tzinfo=None)
    elif "TZID=" in params:
        tzid = params.split("TZID=", 1)[1].split(";")[0].strip('"')
        try:
            from zoneinfo import ZoneInfo
            d = d.replace(tzinfo=ZoneInfo(tzid)).astimezone().replace(tzinfo=None)
        except Exception:  # noqa: BLE001 - unknown zone (Windows names): keep the time as written
            pass
    return d, False


def parse(text):
    """VEVENTs as dicts: title, start, end, all_day, location, rrule, exdates."""
    events, cur = [], None
    for line in _unfold(text).splitlines():
        if line == "BEGIN:VEVENT":
            cur = {"exdates": set()}
        elif line == "END:VEVENT" and cur is not None:
            if "start" in cur:
                events.append(cur)
            cur = None
        elif cur is not None and ":" in line:
            head, value = line.split(":", 1)
            name, _, params = head.partition(";")
            name = name.upper()
            try:
                if name == "SUMMARY":
                    cur["title"] = _unescape(value)
                elif name == "LOCATION":
                    cur["location"] = _unescape(value)
                elif name == "DTSTART":
                    cur["start"], cur["all_day"] = _parse_dt(value, params)
                elif name == "DTEND":
                    cur["end"] = _parse_dt(value, params)[0]
                elif name == "RRULE":
                    cur["rrule"] = dict(p.split("=", 1) for p in value.split(";") if "=" in p)
                elif name == "EXDATE":
                    for v in value.split(","):
                        cur["exdates"].add(_parse_dt(v, params)[0])
                elif name == "STATUS" and value.strip().upper() == "CANCELLED":
                    cur["cancelled"] = True
            except ValueError:
                continue
    return [e for e in events if not e.get("cancelled")]


def _add_months(d, n):
    m = d.month - 1 + n
    y, m = d.year + m // 12, m % 12 + 1
    day = min(d.day, [31, 29 if y % 4 == 0 and (y % 100 or y % 400 == 0) else 28, 31, 30, 31, 30, 31, 31, 30, 31,
                      30, 31][m - 1])
    return d.replace(year=y, month=m, day=day)


def occurrences(ev, start, end):
    """Start times of the event between start and end (simple RRULEs only)."""
    first = ev["start"]
    rule = ev.get("rrule")
    if not rule:
        return [first]
    freq = rule.get("FREQ", "")
    interval = max(1, int(rule.get("INTERVAL", "1") or 1))
    count = int(rule["COUNT"]) if rule.get("COUNT", "").isdigit() else None
    until = None
    if rule.get("UNTIL"):
        try:
            until = _parse_dt(rule["UNTIL"], "")[0]
        except ValueError:
            pass
    bydays = [WEEKDAYS.index(b[-2:]) for b in rule.get("BYDAY", "").split(",") if b[-2:] in WEEKDAYS]
    out, n, d = [], 0, first
    for _ in range(2000):
        if (until and d > until) or (count is not None and n >= count) or d > end:
            break
        candidates = [d]
        if freq == "WEEKLY" and bydays:
            monday = d - dt.timedelta(days=d.weekday())
            candidates = sorted(monday + dt.timedelta(days=b) for b in bydays)
            candidates = [c.replace(hour=first.hour, minute=first.minute, second=first.second) for c in candidates]
            candidates = [c for c in candidates if c >= first]
        for c in candidates:
            if (until and c > until) or (count is not None and n >= count):
                break
            n += 1
            if c >= start - dt.timedelta(days=1) and c <= end and c not in ev["exdates"]:
                out.append(c)
        if freq == "DAILY":
            d += dt.timedelta(days=interval)
        elif freq == "WEEKLY":
            d += dt.timedelta(weeks=interval)
        elif freq == "MONTHLY":
            d = _add_months(d, interval)
        elif freq == "YEARLY":
            d = _add_months(d, 12 * interval)
        else:
            break
    return out


def upcoming(events, now=None):
    now = now or dt.datetime.now()
    end = now + dt.timedelta(days=DAYS_AHEAD)
    out = []
    for ev in events:
        length = (ev.get("end") or ev["start"] + dt.timedelta(days=1 if ev.get("all_day") else 0, hours=0)) - ev["start"]
        if not ev.get("end") and not ev.get("all_day"):
            length = dt.timedelta(hours=1)
        for s in occurrences(ev, now, end):
            e = s + length
            if e <= now or s > end:
                continue
            out.append({"title": (ev.get("title") or "")[:120], "location": (ev.get("location") or "")[:120],
                        "start": s.isoformat(timespec="minutes"), "end": e.isoformat(timespec="minutes"),
                        "allDay": bool(ev.get("all_day"))})
    out.sort(key=lambda x: (x["start"], x["title"]))
    return out[:MAX_EVENTS]


def calendar_file(name):
    """The path of an imported calendar file (a plain name ending in .ics, inside CONFIG_DIR/calendars), or None"""
    import os
    from ..config import CONFIG_DIR
    name = os.path.basename(str(name))
    if not re.fullmatch(r"[\w .()-]{1,80}\.ics", name, re.I):
        return None
    p = os.path.join(CONFIG_DIR, "calendars", name)
    return p if os.path.isfile(p) else None


class CalendarWorker(Worker):
    name = "calendar"
    period = 900.0

    def _urls(self):
        return [u.strip() for u in (self.config["calendar_urls"] or []) if u.strip().startswith(("http", "webcal", "file:"))]

    def enabled(self):
        return bool(self._urls())

    def idle(self):
        self.hub.set_info("calendar", None)

    def tick(self):
        events = []
        for url in self._urls():
            url = "https" + url[len("webcal"):] if url.startswith("webcal") else url
            try:
                if url.startswith("file:"):                # an imported file (Settings › Data › Import an .ics file)
                    path = calendar_file(url[5:])
                    if not path:
                        raise OSError("not found")
                    with open(path, "rb") as f:
                        body = f.read()
                else:
                    status, body = http(url, timeout=20)
                    if status >= 400:
                        raise OSError(f"HTTP {status}")
                events += parse(body.decode("utf-8", "replace"))
            except Exception as e:  # noqa: BLE001
                log.info("Calendário indisponível (%s): %s", url.split("?")[0][:60], e)
        self.hub.set_info("calendar", {"events": upcoming(events), "notice": max(0, int(self.config["calendar_notice"] or 0)),
                                       "t": int(time.time() * 1000)})
