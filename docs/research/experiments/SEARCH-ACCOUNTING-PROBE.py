"""Research-only synthetic Linux probe; no user data or production code."""
import json
import os
import sqlite3
import tempfile
import unicodedata
from pathlib import Path


def search_key(name, locale):
    # Normalize only the query key, never provider identity.
    name = unicodedata.normalize('NFC', name)
    if locale == 'tr':
        name = name.translate(str.maketrans({'I': 'ı', 'İ': 'i'}))
    return unicodedata.normalize('NFC', name.casefold())


def main():
    with sqlite3.connect(':memory:') as db:
        db.execute('CREATE TABLE files(id INTEGER PRIMARY KEY, name TEXT, sk TEXT, scope TEXT)')
        names = ['I', 'İ', 'ı', 'i', 'café', 'cafe\u0301', 'a%b', 'a_b', 'abc', 'xABx', 'a"b']
        db.executemany('INSERT INTO files VALUES (?, ?, ?, ?)', [(i, n, search_key(n, 'tr'), 'allowed') for i, n in enumerate(names)])
        db.execute('INSERT INTO files VALUES (99, ?, ?, ?)', ('private-ab', 'private-ab', 'revoked'))
        def find(q):
            # instr treats percent/underscore as literal, parameter binding protects SQL structure.
            return [r[0] for r in db.execute('SELECT id FROM files WHERE scope=? AND instr(sk, ?) > 0 ORDER BY id', ('allowed', search_key(q, 'tr')))]
        cases = [('I', [0, 2]), ('İ', [1, 3]), ('ı', [0, 2]), ('i', [1, 3]), ('café', [4, 5]), ('a%', [6]), ('a_', [7]), ('ab', [8, 9]), ('a"b', [10]), ("' OR 1=1 --", [])]
        for query, expected in cases:
            assert find(query) == expected, (query, find(query), expected)
        assert db.execute('SELECT id FROM files WHERE name=? COLLATE BINARY', ('café',)).fetchone() == (4,)
        assert db.execute('SELECT id FROM files WHERE name=? COLLATE BINARY', ('cafe\u0301',)).fetchone() == (5,)
        db.execute('DELETE FROM files WHERE scope=?', ('revoked',))
        assert db.execute('SELECT COUNT(*) FROM files WHERE id=99').fetchone() == (0,)
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        original, alias, copy, sparse = [root / n for n in ('original', 'alias', 'copy', 'sparse')]
        original.write_bytes(b'Z' * 8192)
        os.link(original, alias)
        copy.write_bytes(original.read_bytes())
        with sparse.open('wb') as out:
            out.seek(8 * 1024 * 1024 - 1)
            out.write(b'Z')
        stats = [p.stat() for p in (original, alias, copy, sparse)]
        unique = {(s.st_dev, s.st_ino): s for s in stats}
        assert len(unique) == 3
        assert stats[0].st_nlink == 2
        assert original.read_bytes() == copy.read_bytes()
        assert stats[0].st_ino != stats[2].st_ino
        assert stats[3].st_size == 8 * 1024 * 1024
        # Unlinking one hardlink leaves the other name and content intact.
        alias.unlink()
        assert original.stat().st_nlink == 1 and original.read_bytes() == b'Z' * 8192
        print(json.dumps({'sqlite': sqlite3.sqlite_version, 'query_cases': len(cases), 'exact_identity_cases': 2, 'scope_purge_cases': 1, 'paths': 4, 'unique_inodes': len(unique), 'logical_path_bytes': sum(s.st_size for s in stats), 'logical_unique_bytes': sum(s.st_size for s in unique.values()), 'reported_allocated_unique_bytes': sum(s.st_blocks * 512 for s in unique.values()), 'sparse_logical_bytes': stats[3].st_size, 'sparse_reported_allocated_bytes': stats[3].st_blocks * 512, 'alias_removal_preserves_content': True}, sort_keys=True))


if __name__ == '__main__':
    main()
