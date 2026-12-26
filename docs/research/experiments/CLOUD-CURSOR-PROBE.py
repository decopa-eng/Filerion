"""Research-only SQLite cursor transaction probe; no network or user data."""
import json
import os
import sqlite3
import subprocess
import sys
import tempfile
from pathlib import Path


def connect(path):
    db = sqlite3.connect(path)
    db.execute('PRAGMA synchronous=FULL')
    return db


def apply(path, scope, expected, stop):
    with connect(path) as db:
        db.execute('BEGIN IMMEDIATE')
        row = db.execute('SELECT token FROM cursor WHERE scope=?', (scope,)).fetchone()
        if row != (expected,):
            return 'stale'
        db.execute('INSERT OR REPLACE INTO item VALUES (?, ?, ?)', (scope, 'file', 'v2'))
        if stop == 'after_item':
            os._exit(73)
        db.execute('UPDATE cursor SET token=? WHERE scope=?', ('next', scope))
        if stop == 'after_cursor':
            os._exit(73)
        db.commit()
        if stop == 'after_commit':
            os._exit(73)
    return 'applied'


def observe(path):
    with connect(path) as db:
        return (db.execute('SELECT scope, token FROM cursor ORDER BY scope').fetchall(),
                db.execute('SELECT scope, id, version FROM item ORDER BY scope').fetchall())


def main():
    results = {}
    for phase in ('after_item', 'after_cursor', 'after_commit', 'normal'):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / 'index.db'
            with connect(path) as db:
                db.execute('PRAGMA journal_mode=WAL')
                db.execute('CREATE TABLE cursor(scope TEXT PRIMARY KEY, token TEXT)')
                db.execute('CREATE TABLE item(scope TEXT, id TEXT, version TEXT, PRIMARY KEY(scope,id))')
                db.executemany('INSERT INTO cursor VALUES (?, ?)', [('a', 'old'), ('b', 'old')])
                db.executemany('INSERT INTO item VALUES (?, ?, ?)', [('a', 'file', 'v1'), ('b', 'file', 'v9')])
            p = subprocess.run([sys.executable, __file__, '--worker', str(path), phase], timeout=10, check=False)
            committed = phase in ('after_commit', 'normal')
            assert p.returncode == (0 if phase == 'normal' else 73)
            assert observe(path) == ([('a', 'next' if committed else 'old'), ('b', 'old')],
                                     [('a', 'file', 'v2' if committed else 'v1'), ('b', 'file', 'v9')])
            assert apply(path, 'a', 'old', 'normal') == ('stale' if committed else 'applied')
            assert apply(path, 'a', 'old', 'normal') == 'stale'
            assert observe(path) == ([('a', 'next'), ('b', 'old')], [('a', 'file', 'v2'), ('b', 'file', 'v9')])
            results[phase] = 'committed' if committed else 'rolled_back'
    print(json.dumps({'sqlite': sqlite3.sqlite_version, 'phases': results,
                      'scope_isolation_cases': 4, 'stale_page_rejections': 6}, sort_keys=True))


if __name__ == '__main__':
    if len(sys.argv) == 4 and sys.argv[1] == '--worker':
        apply(Path(sys.argv[2]), 'a', 'old', sys.argv[3])
    else:
        main()
