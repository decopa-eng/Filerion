"""Synthetic host alias/listing checks; no Android or production provider."""
import itertools
import json
import os
import tempfile
from pathlib import Path


def may_replace(identity, decision, complete):
    return identity == 'distinct' and decision == 'replace' and complete is True


def main():
    cases = 0
    with tempfile.TemporaryDirectory() as d:
        root = Path(d)
        source = root / 'source'
        source.write_bytes(b'original')
        alias = root / 'alias'
        os.link(source, alias)
        target = root / 'target'
        target.write_bytes(b'existing')
        assert os.path.samefile(source, alias)
        assert not os.path.samefile(source, target)
        for identity, decision, complete in itertools.product(
                ('same', 'distinct', 'unknown'), ('skip', 'cancel', 'replace'), (False, True, None)):
            expected = (identity, decision, complete) == ('distinct', 'replace', True)
            assert may_replace(identity, decision, complete) == expected
            cases += 1
        # An incomplete listing is visible, never treated as the final tree.
        pages = [(('a',), True), (('a', 'b'), False)]
        assert not may_replace('distinct', 'replace', not pages[0][1])
        assert may_replace('distinct', 'replace', not pages[1][1])
        assert source.read_bytes() == alias.read_bytes() == b'original'
        assert target.read_bytes() == b'existing'
    print(json.dumps({'policy_cases': cases, 'host_identity_checks': 2,
                      'listing_checks': 2, 'originals_unchanged': True}, sort_keys=True))


if __name__ == '__main__':
    main()
