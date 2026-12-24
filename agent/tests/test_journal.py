from dom_agent.journal import Journal


def test_journal_replays_completed_result(tmp_path):
    journal = Journal(tmp_path / "journal.json")
    journal.start("op-1", "capability.execute")
    journal.finish("op-1", {"status": "ok", "detail": {"x": 1}})
    reloaded = Journal(tmp_path / "journal.json")
    assert reloaded.get_completed("op-1") == {"status": "ok", "detail": {"x": 1}}
