"""Host-only ZIP staging policy probe using small synthetic fixtures."""
import io
import json
import stat
import tempfile
import unicodedata
import warnings
import zipfile
from pathlib import Path


class Rejected(Exception):
    pass


def check(entries, max_entries=8):
    if len(entries) > max_entries:
        raise Rejected('entries')
    seen = set()
    for e in entries:
        name = e.orig_filename
        parts = name.split('/')
        mode = stat.S_IFMT(e.external_attr >> 16)
        if any(not p or p in ('.', '..') or ':' in p or '\\' in p or '\x00' in p for p in parts):
            raise Rejected('name')
        if e.is_dir() or mode not in (0, stat.S_IFREG):
            raise Rejected('type')
        key = unicodedata.normalize('NFC', name).casefold()
        if key in seen or any(key.startswith(k + '/') or k.startswith(key + '/') for k in seen):
            raise Rejected('collision')
        seen.add(key)


def extract_probe(blob, root, limit=128, cancel=False):
    # Private fresh stage, never publish any user-facing destination.
    with tempfile.TemporaryDirectory(dir=root) as directory:
        stage = Path(directory)
        with zipfile.ZipFile(io.BytesIO(blob)) as z:
            entries = z.infolist()
            check(entries)
            total = 0
            for e in entries:
                if cancel:
                    raise Rejected('cancel')
                dest = stage.joinpath(*e.orig_filename.split('/'))
                dest.parent.mkdir(parents=True, exist_ok=True)
                with z.open(e) as inp, dest.open('xb') as out:
                    while chunk := inp.read(16):
                        total += len(chunk)
                        if total > limit:
                            raise Rejected('output')
                        out.write(chunk)
            return total


def archive(entries):
    b = io.BytesIO()
    with warnings.catch_warnings():
        warnings.simplefilter('ignore', UserWarning)
        with zipfile.ZipFile(b, 'w', compression=zipfile.ZIP_STORED) as z:
            for name, data in entries:
                z.writestr(name, data)
    return b.getvalue()


def main():
    link = zipfile.ZipInfo('link')
    link.create_system = 3
    link.external_attr = (stat.S_IFLNK | 0o777) << 16
    valid = archive([('folder/a.txt', b'abc'), ('b.txt', b'def')])
    corrupt = bytearray(archive([('crc.txt', b'UNIQUE_CRC_PAYLOAD')]))
    pos = corrupt.index(b'UNIQUE_CRC_PAYLOAD')
    corrupt[pos] ^= 1
    cases = [
        ('valid', valid, None, False),
        ('parent', archive([('../outside', b'x')]), 'name', False),
        ('absolute', archive([('/outside', b'x')]), 'name', False),
        ('drive', archive([('C:/outside', b'x')]), 'name', False),
        ('backslash', archive([('a\\b', b'x')]), 'name', False),
        ('duplicate', archive([('a', b'x'), ('a', b'y')]), 'collision', False),
        ('case', archive([('A', b'x'), ('a', b'y')]), 'collision', False),
        ('unicode', archive([('café', b'x'), ('cafe\u0301', b'y')]), 'collision', False),
        ('prefix', archive([('a', b'x'), ('a/b', b'y')]), 'collision', False),
        ('symlink', archive([(link, b'outside')]), 'type', False),
        ('entries', archive([(str(i), b'x') for i in range(9)]), 'entries', False),
        ('output', archive([('large', b'x' * 129)]), 'output', False),
        ('aggregate', archive([('a', b'x' * 80), ('b', b'y' * 80)]), 'output', False),
        ('crc', bytes(corrupt), 'badzip', False),
        ('truncated', valid[:-10], 'badzip', False),
        ('cancel', valid, 'cancel', True),
    ]
    results = {}
    with tempfile.TemporaryDirectory() as d:
        root = Path(d)
        marker = root / 'outside'
        marker.write_bytes(b'unchanged')
        for name, blob, expected, cancel in cases:
            try:
                n = extract_probe(blob, root, cancel=cancel)
                assert n == 6
                actual = None
            except Rejected as e:
                actual = str(e)
            except zipfile.BadZipFile:
                actual = 'badzip'
            assert actual == expected, (name, actual, expected)
            assert marker.read_bytes() == b'unchanged'
            assert list(root.iterdir()) == [marker]
            results[name] = actual or 'accepted'
    print(json.dumps(results, sort_keys=True))


if __name__ == '__main__':
    main()
