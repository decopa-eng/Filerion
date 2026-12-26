"""Research-only: conservative Windows-compatible name profile, not a filesystem driver."""
import re
import unicodedata
import json

MAX_FAT32 = (1 << 32) - 1
RESERVED = re.compile(r'^(CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])$', re.I)


def check_name(name):
    if not name or name in ('.', '..') or name.endswith((' ', '.')):
        return False
    if any(ord(c) < 32 or c in '<>:"/\\|?*' for c in name):
        return False
    if RESERVED.fullmatch(name.split('.')[0].rstrip(' ')):
        return False
    try:
        return len(name.encode('utf-16-le')) // 2 <= 255
    except UnicodeEncodeError:
        return False


def collision_candidates(names):
    groups = {}
    for name in names:
        key = unicodedata.normalize('NFC', name).casefold()
        groups.setdefault(key, []).append(name)
    return [v for v in groups.values() if len(v) > 1]


def main():
    valid = ['report.txt', 'İstanbul.txt', 'COM0', 'file name', 'a' * 255, '😀' * 127]
    invalid = ['', '.', '..', 'CON', 'con.txt', 'LPT¹.txt', 'COM9.log', 'a.', 'a ', 'x/y', 'x\\y', 'a:b', 'a?b', 'a\x00b', 'a' * 256, '😀' * 128, '\ud800']
    for name in valid:
        assert check_name(name), repr(name)
    for name in invalid:
        assert not check_name(name), repr(name)
    names = ['A.txt', 'a.txt', 'café', 'cafe\u0301', 'ß', 'ss', 'different']
    assert collision_candidates(names) == [names[:2], names[2:4], names[4:6]]
    assert len(set(names)) == 7
    sizes = [0, MAX_FAT32 - 1, MAX_FAT32, MAX_FAT32 + 1, 1 << 40]
    assert [0 <= n <= MAX_FAT32 for n in sizes] == [True, True, True, False, False]
    print(json.dumps({'valid_names': len(valid), 'invalid_names': len(invalid), 'collision_candidate_groups': 3, 'raw_names_preserved': 7, 'fat32_boundary_cases': len(sizes)}, sort_keys=True))


if __name__ == '__main__':
    main()
