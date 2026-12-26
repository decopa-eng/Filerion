"""Research-only Linux filesystem probe; all data are disposable fixtures."""
import errno, hashlib, json, os, subprocess, sys, tempfile
from pathlib import Path

PAYLOAD = b'new content' * 1024
OLD = b'original target'
PHASES = ('intent', 'partial', 'flushed', 'verified', 'published', 'dir_synced')

def digest(p):
    return hashlib.sha256(p.read_bytes()).digest()

def sync_dir(p):
    fd = os.open(p, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)

def worker(root, stop):
    source, stage, target = (root / x for x in ('source', 'stage', 'target'))
    def checkpoint(phase):
        if stop == phase:
            os._exit(73)
    with (root / 'intent').open('xb') as f:
        f.write(b'copy-only')
        f.flush()
        os.fsync(f.fileno())
    sync_dir(root)
    checkpoint('intent')
    with source.open('rb') as inp, stage.open('xb') as f:
        f.write(inp.read(512))
        f.flush()
        checkpoint('partial')
        if stop == 'enospc':
            raise OSError(errno.ENOSPC, 'injected')
        while chunk := inp.read(4096):
            f.write(chunk)
        f.flush()
        if stop == 'eio':
            raise OSError(errno.EIO, 'injected')
        os.fsync(f.fileno())
    checkpoint('flushed')
    if digest(stage) != digest(source):
        raise ValueError('content mismatch')
    checkpoint('verified')
    os.link(stage, target)  # atomic no-replace publication on this filesystem
    checkpoint('published')
    sync_dir(root)
    checkpoint('dir_synced')
    # Deliberately no source deletion or automatic recovery mutation.

def main():
    results = {}
    for stop in (*PHASES, 'enospc', 'eio', 'conflict', 'normal'):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d)
            (p / 'source').write_bytes(PAYLOAD)
            if stop == 'conflict':
                (p / 'target').write_bytes(OLD)
            run = subprocess.run([sys.executable, __file__, '--worker', d, stop], capture_output=True, timeout=10)
            assert (p / 'source').read_bytes() == PAYLOAD
            assert (p / 'intent').read_bytes() == b'copy-only'
            if stop in ('published', 'dir_synced', 'normal'):
                assert (p / 'target').read_bytes() == PAYLOAD
            elif stop == 'conflict':
                assert (p / 'target').read_bytes() == OLD
                assert b'FileExistsError' in run.stderr
            else:
                assert not (p / 'target').exists()
            assert run.returncode == (73 if stop in PHASES else 0 if stop == 'normal' else 1)
            results[stop] = run.returncode
    with tempfile.TemporaryDirectory() as d:
        p = Path(d)
        source, moved, target = (p / x for x in ('source', 'moved', 'target'))
        source.write_bytes(b'AAAA')
        st = source.stat()
        source.write_bytes(b'BBBB')
        os.utime(source, ns=(st.st_atime_ns, st.st_mtime_ns))
        assert (source.stat().st_size, source.stat().st_mtime_ns) == (st.st_size, st.st_mtime_ns)
        assert source.read_bytes() != b'AAAA'
        results['same_size_mtime_change'] = 'observed'
        with source.open('rb') as opened:
            source.rename(moved)
            source.write_bytes(b'CCCC')
            assert opened.read() == b'BBBB'
            assert source.stat().st_ino != os.fstat(opened.fileno()).st_ino
            source.unlink()  # fixture only: path now names the replacement
            assert moved.read_bytes() == b'BBBB' and not source.exists()
        results['path_replacement_before_unlink'] = 'observed'
        os.link(moved, target)
        assert os.path.samefile(moved, target)
        results['hardlink_alias'] = 'observed'
        target.unlink()
        target.write_bytes(PAYLOAD)
        before = digest(target)
        target.write_bytes(OLD)
        assert digest(target) != before
        results['target_mutation_after_verification'] = 'observed'
    print(json.dumps(results, sort_keys=True))

if __name__ == '__main__':
    if len(sys.argv) == 4 and sys.argv[1] == '--worker':
        worker(Path(sys.argv[2]), sys.argv[3])
    else:
        main()
