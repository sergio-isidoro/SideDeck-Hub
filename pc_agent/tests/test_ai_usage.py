import json
import time

from pcdash.integrations.ai_usage import _File, _usage, blocks


def test_usage_sums_iterations():
    u = {"input_tokens": 0, "output_tokens": 0,
         "iterations": [{"input_tokens": 2, "output_tokens": 10, "cache_creation_input_tokens": 5,
                         "cache_read_input_tokens": 999}]}
    assert _usage(u) == (17, 10)                 # cache reads are not counted
    assert _usage({"input_tokens": 1, "output_tokens": 2}) == (3, 2)


def test_blocks_start_on_the_hour_and_split_after_5h():
    t0 = 1_700_000_000 - 1_700_000_000 % 3600 + 1800     # half past some hour
    b = blocks([(t0, 10, 1), (t0 + 3600, 20, 2), (t0 + 6 * 3600, 5, 1)])
    assert len(b) == 2
    assert b[0]["start"] == t0 - 1800 and b[0]["tokens"] == 30 and b[0]["msgs"] == 2
    assert b[1]["tokens"] == 5


def _line(mid, out):
    return json.dumps({"type": "assistant", "timestamp": "2026-11-22T10:00:00Z", "requestId": "r1",
                       "cwd": "C:\\work\\proj", "message": {"id": mid, "model": "claude-x",
                                                           "usage": {"input_tokens": 1, "output_tokens": out}}})


def test_file_reads_incrementally_and_dedupes(tmp_path):
    p = tmp_path / "s.jsonl"
    p.write_text(_line("m1", 5) + "\n" + json.dumps({"type": "custom-title", "customTitle": "T"}) + "\n",
                 encoding="utf-8")
    f = _File(str(p))
    f.read()
    assert f.title == "T" and len(f.msgs) == 1 and f.cwd.endswith("proj")
    with open(p, "a", encoding="utf-8") as h:
        h.write(_line("m1", 7) + "\n" + _line("m2", 1) + "\n" + '{"partial')   # same message again, a new one, half a line
    time.sleep(0.01)
    f.read()
    assert len(f.msgs) == 2 and f.msgs["m1r1"][2] == 7
