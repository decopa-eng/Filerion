# Host-only SQLite FTS probe — 2026-12-26

Research experiment for FIND-050; synthetic strings, in-memory database only. Executed with Python stdlib sqlite3, SQLite 3.46.1, in the assistant's Linux container. Not a product dependency, performance benchmark or Android test.

Reproducer:
```python
import sqlite3
c = sqlite3.connect(":memory:")
print(sqlite3.sqlite_version)
c.execute("CREATE VIRTUAL TABLE ft USING fts5(name, tokenize='unicode61 remove_diacritics 1')")
names = ['I', 'İ', 'ı', 'i', 'café', 'cafe', 'cafe\u0301']
c.executemany("INSERT INTO ft(name) VALUES (?)", [(n,) for n in names])
for q in names:
    print(q, [r[0] for r in c.execute("SELECT name FROM ft WHERE ft MATCH ?", ('"' + q + '"',))])
c.execute("CREATE VIRTUAL TABLE tri USING fts5(name, tokenize='trigram')")
c.execute("INSERT INTO tri VALUES ('abcdef')")
for q in ['ab', 'abc', 'bcd']:
    print(q, c.execute("SELECT count(*) FROM tri WHERE tri MATCH ?", (q,)).fetchone()[0])
```

Observed: I, İ and i each matched I/İ/i; ı matched only ı. Each café/cafe/decomposed cafe matched all three accent forms. Trigram ab: 0, abc: 1, bcd: 1. This disproves a blanket assumption that default Unicode61 implements Turkish filename search or that trigram MATCH covers every substring. No timing, persistence, production dataset or device tests. Retest with chosen Android SQLite provider/version and locale contract.
