"""Research-only SQLite untrusted schema probe using disposable fixtures."""
import hashlib
import json
import sqlite3
import tempfile
from pathlib import Path


def main():
    with tempfile.TemporaryDirectory() as d:
        path = Path(d) / 'fixture.db'
        with sqlite3.connect(path) as db:
            db.execute('CREATE TABLE data(value TEXT)')
            db.execute('INSERT INTO data VALUES (?)', ('fixture',))
            db.execute('CREATE VIEW suspect AS SELECT probe(value) AS value FROM data')
        before = hashlib.sha256(path.read_bytes()).hexdigest()
        calls = []
        def probe(value):
            calls.append(value)
            return value
        with sqlite3.connect(path.as_uri() + '?mode=ro', uri=True) as db:
            db.create_function('probe', 1, probe)
            db.execute('PRAGMA trusted_schema=ON')
            assert db.execute('SELECT value FROM suspect').fetchone() == ('fixture',)
            assert calls == ['fixture']
            db.execute('PRAGMA trusted_schema=OFF')
            db.execute('PRAGMA query_only=ON')
            assert db.execute('SELECT value FROM data').fetchone() == ('fixture',)
            try:
                db.execute('SELECT value FROM suspect').fetchall()
            except sqlite3.OperationalError as e:
                assert 'unsafe use' in str(e).lower(), str(e)
            else:
                raise AssertionError('schema function unexpectedly permitted')
            assert calls == ['fixture']
            try:
                db.execute('DELETE FROM data')
            except sqlite3.OperationalError as e:
                assert 'readonly' in str(e).lower(), str(e)
            else:
                raise AssertionError('write unexpectedly permitted')
        assert before == hashlib.sha256(path.read_bytes()).hexdigest()
    print(json.dumps({'sqlite': sqlite3.sqlite_version, 'readonly_view_called_function': True,
                      'untrusted_schema_blocked': True, 'write_blocked': True,
                      'ordinary_read_allowed': True, 'original_hash_unchanged': True}, sort_keys=True))


if __name__ == '__main__':
    main()
