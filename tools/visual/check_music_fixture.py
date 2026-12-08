"""Fast fixture contract test against the exact checked-out Room export, including Android WAL snapshots."""
import json
import shutil
import sqlite3
import sys
import tempfile
from contextlib import closing
from pathlib import Path
from music_fixture import populate, FIXTURE_IDS

schema = json.loads(Path(sys.argv[1]).read_text())["database"]
def create_schema(db):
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

def check(path):
    assert populate(path, "com.metrolist.music.dudu7.debug", 2880000) == schema["version"]
    assert not Path(str(path) + "-wal").exists(), "Standalone fixture still has a WAL"
    with closing(sqlite3.connect(path)) as db:
        assert db.execute("PRAGMA journal_mode").fetchone()[0] == "delete"
        assert db.execute("SELECT id FROM song ORDER BY id").fetchall() == [(i,) for i in FIXTURE_IDS]
        assert db.execute("SELECT count(*) FROM lyrics").fetchone()[0] == 3
        assert all(len(row[0].splitlines()) == 2 for row in db.execute("SELECT lyrics FROM lyrics"))
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert db.execute("PRAGMA foreign_key_check").fetchall() == []
        assert db.execute("SELECT identity_hash FROM room_master_table WHERE id=42").fetchone()[0] == schema["identityHash"]
        if schema["version"] == 38:
            page = json.loads(db.execute("SELECT cachedPageJson FROM artist").fetchone()[0])
            assert page["artist"]["title"] == "Visual Fixture Artist"
            assert [item["id"] for item in page["sections"][0]["items"]] == list(FIXTURE_IDS)
            assert all(item["type"] == "song" for item in page["sections"][0]["items"])
        if schema["version"] == 69:
            assert db.execute("SELECT tracksComplete, otherVersions FROM album").fetchone() == (1, "[]")
            assert db.execute("SELECT count(*) FROM cached_audio WHERE kind='DOWNLOAD'").fetchone()[0] == 3

with tempfile.TemporaryDirectory() as work:
    path = Path(work) / "song.db"
    with closing(sqlite3.connect(path)) as db, db:
        create_schema(db)
    check(path)
    print(f'Fixture contract passed for schema {schema["version"]}, rollback journal')

    source = Path(work) / "android.db"
    snapshot = Path(work) / "snapshot.db"
    # Emulate force-stopped Android: copy the main database and committed WAL,
    # without copying the process-specific shared-memory file.
    with closing(sqlite3.connect(source)) as db:
        assert db.execute("PRAGMA journal_mode=WAL").fetchone()[0] == "wal"
        db.execute("PRAGMA wal_autocheckpoint=0")
        with db:
            create_schema(db)
        wal = Path(str(source) + "-wal")
        assert wal.stat().st_size > 32, "Expected real committed WAL frames"
        shutil.copyfile(source, snapshot)
        shutil.copyfile(wal, Path(str(snapshot) + "-wal"))
    check(snapshot)
    print(f'Fixture contract passed for schema {schema["version"]}, copied WAL')
