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


def test_detect_other_ai_providers(tmp_path):
    from pcdash.integrations.ai_usage import detect_other_providers
    now = time.time()

    # Gemini CLI session file
    gem_chat = tmp_path / ".gemini" / "tmp" / "myproj" / "chats"
    gem_chat.mkdir(parents=True)
    (gem_chat / "session-1.json").write_text(json.dumps({
        "summary": "Fix widget",
        "model": "models/gemini-2.5-pro",
        "messages": [{"tokens": {"input": 400, "output": 100}}],
    }), encoding="utf-8")

    # Copilot session state
    cop_s = tmp_path / ".copilot" / "session-state" / "abc12345"
    cop_s.mkdir(parents=True)
    (cop_s / "workspace.yaml").write_text("cwd: C:\\work\\SideDeck\n", encoding="utf-8")
    (cop_s / "inuse.1.lock").write_text("", encoding="utf-8")

    # Continue session
    cont_dir = tmp_path / ".continue" / "sessions"
    cont_dir.mkdir(parents=True)
    (cont_dir / "s1.json").write_text(json.dumps({"title": "Refactor"}), encoding="utf-8")

    provs = {
        p["id"]: p
        for p in detect_other_providers(
            now,
            gemini_root=str(tmp_path / ".gemini"),
            copilot_root=str(tmp_path / ".copilot"),
            vscode_copilot_dir=str(tmp_path / "no-vsc"),
            continue_root=str(cont_dir),
            proc_names={"chatgpt.exe"},
            window_titles=["ChatGPT - Chrome"],
            local_appdata=str(tmp_path / "la"),
        )
    }
    assert provs["gemini"]["tokens"] == 500
    assert provs["gemini"]["status"] in ("working", "active")
    assert provs["chatgpt"]["status"] == "active"
    assert provs["copilot"]["status"] in ("working", "active")
    assert provs["cursor"]["msgs"] == 1
