import datetime as dt

from pcdash.integrations.calendar_ics import parse, upcoming

ICS = r"""BEGIN:VCALENDAR
BEGIN:VEVENT
SUMMARY:Team\, meeting
DTSTART:20261122T140000Z
DTEND:20261122T150000Z
LOCATION:Room 2
END:VEVENT
BEGIN:VEVENT
SUMMARY:Gym
DTSTART:20261103T190000
DTEND:20261103T200000
RRULE:FREQ=WEEKLY;BYDAY=TU,TH
EXDATE:20261126T190000
END:VEVENT
BEGIN:VEVENT
SUMMARY:Birthday
DTSTART;VALUE=DATE:20261125
DTEND;VALUE=DATE:20261126
END:VEVENT
BEGIN:VEVENT
SUMMARY:Cancelled
DTSTART:20261123T100000
STATUS:CANCELLED
END:VEVENT
BEGIN:VEVENT
SUMMARY:Past
DTSTART:20261101T100000
END:VEVENT
END:VCALENDAR"""
NOW = dt.datetime(2026, 11, 22, 9, 0)


def test_parse_unescapes_and_skips_cancelled():
    titles = [e["title"] for e in parse(ICS)]
    assert "Team, meeting" in titles
    assert "Cancelled" not in titles


def test_upcoming_expands_weekly_and_exdate():
    out = upcoming(parse(ICS), NOW)
    gym = [e["start"] for e in out if e["title"] == "Gym"]
    assert gym == ["2026-11-24T19:00"]          # Thursday 26 is excluded by EXDATE
    assert all(e["title"] != "Past" for e in out)


def test_all_day_and_sorted():
    out = upcoming(parse(ICS), NOW)
    bday = next(e for e in out if e["title"] == "Birthday")
    assert bday["allDay"] and bday["start"] == "2026-11-25T00:00"
    assert [e["start"] for e in out] == sorted(e["start"] for e in out)
