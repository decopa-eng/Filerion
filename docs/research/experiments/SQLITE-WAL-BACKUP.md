# Host-only SQLite WAL backup experiment — 2026-12-26

FIND-053; synthetic temporary directory only. Linux Python stdlib sqlite3, SQLite 3.46.1. Reproducer executed:

```python
import sqlite3, tempfile, pathlib, shutil
with tempfile.TemporaryDirectory() as d:
    p = pathlib.Path(d)
    db = p / "live.db"
    c = sqlite3.connect(db)
    print("sqlite", sqlite3.sqlite_version)
    print("journal", c.execute("PRAGMA journal_mode=WAL").fetchone())
    c.execute("PRAGMA wal_autocheckpoint=0")
    c.execute("CREATE TABLE t(v TEXT)")
    c.commit()
    c.execute("PRAGMA wal_checkpoint(TRUNCATE)")
    c.execute("INSERT INTO t VALUES (?)", ("committed",))
    c.commit()
    shutil.copyfile(db, p / "raw.db")
    raw = sqlite3.connect(p / "raw.db")
    out = sqlite3.connect(p / "snapshot.db")
    c.backup(out)
    counts = [x.execute("SELECT count(*) FROM t").fetchone()[0] for x in (c, raw, out)]
    print("live/raw/snapshot", counts)
    print("wal_bytes", (p / "live.db-wal").stat().st_size)
    assert counts == [1, 0, 1]
    raw.close()
    out.close()
    c.close()
```

Observed: sqlite 3.46.1; journal ('wal',); live/raw/snapshot [1, 0, 1]; wal_bytes 4152; assertion passed. A committed row can be absent from the main database copy even though that copy opens successfully. The backup API captured the row under this specific workload. Not a concurrent stress test, corruption test, benchmark, Android test, or general third-party database access capability.
