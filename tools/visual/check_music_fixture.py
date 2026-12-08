"""Fast fixture contract test against the exact checked-out Room export."""
import json
import sqlite3
import sys
import tempfile
from pathlib import Path
from music_fixture import populate, FIXTURE_IDS

schema = json.loads(Path(sys.argv[1]).read_text())["database"]
with tempfile.TemporaryDirectory() as work:
    path = Path(work) / "song.db"
    with sqlite3.connect(path) as db:
        for entity in schema["entities"]:
            table = entity["tableName"]
            db.execute(entity["createSql"].replace("${TABLE_NAME}", table))
            for index in entity.get("indices", []):
                db.execute(index["createSql"].replace("${TABLE_NAME}", table))
        for view in schema.get("views", []):
            db.execute(view["createSql"].replace("${VIEW_NAME}", view["viewName"]))
        for sql in schema["setupQueries"]:
            db.execute(sql)
        db.execute(f'PRAGMA user_version={int(schema["version"])}')
    assert populate(path, "com.metrolist.music.dudu7.debug", 2880000) == schema["version"]
    with sqlite3.connect(path) as db:
        assert db.execute("SELECT id FROM song ORDER BY id").fetchall() == [(i,) for i in FIXTURE_IDS]
        assert db.execute("SELECT count(*) FROM lyrics").fetchone()[0] == 3
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert db.execute("PRAGMA foreign_key_check").fetchall() == []
        if schema["version"] == 69:
            assert db.execute("SELECT count(*) FROM cached_audio WHERE kind='DOWNLOAD'").fetchone()[0] == 3
    print(f'Fixture contract passed for schema {schema["version"]}')
