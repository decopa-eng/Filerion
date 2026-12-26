"""Host-only research: equivalent JVM digest workloads, not Android benchmarks."""
import hashlib
import json
import statistics
import subprocess
import tempfile
from pathlib import Path

JAVA = '''import java.security.MessageDigest;
import java.util.HexFormat;
public class ProbeJava {
    public static void main(String[] args) throws Exception {
        byte[] data = new byte[8 * 1024 * 1024];
        for (int i = 0; i < data.length; i++) data[i] = (byte)(i * 31 + 7);
        for (int chunk : new int[]{4096, 65536, 262144}) {
            for (int run = 0; run < 8; run++) {
                long start = System.nanoTime();
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                for (int i = 0; i < data.length; i += chunk)
                    md.update(data, i, Math.min(chunk, data.length - i));
                byte[] digest = md.digest();
                long elapsed = System.nanoTime() - start;
                System.out.println(chunk + " " + run + " " + elapsed + " " + HexFormat.of().formatHex(digest));
            }
        }
    }
}
'''
KOTLIN = '''import java.security.MessageDigest
import java.util.HexFormat
fun main() {
    val data = ByteArray(8 * 1024 * 1024) { (it * 31 + 7).toByte() }
    for (chunk in intArrayOf(4096, 65536, 262144)) {
        for (run in 0 until 8) {
            val start = System.nanoTime()
            val md = MessageDigest.getInstance("SHA-256")
            for (i in data.indices step chunk)
                md.update(data, i, minOf(chunk, data.size - i))
            val digest = md.digest()
            val elapsed = System.nanoTime() - start
            println("$chunk $run $elapsed ${HexFormat.of().formatHex(digest)}")
        }
    }
}
'''


def main():
    expected = hashlib.sha256(bytes((i * 31 + 7) & 255 for i in range(256)) * 32768).hexdigest()
    with tempfile.TemporaryDirectory() as d:
        p = Path(d)
        (p / 'ProbeJava.java').write_text(JAVA, encoding='utf-8')
        (p / 'ProbeKotlin.kt').write_text(KOTLIN, encoding='utf-8')
        subprocess.run(['javac', '--release', '17', 'ProbeJava.java'], cwd=p, check=True, timeout=60)
        subprocess.run(['kotlinc', 'ProbeKotlin.kt', '-jvm-target', '17', '-include-runtime', '-d', 'probe.jar'], cwd=p, check=True, timeout=60)
        samples = []
        for order in [('java', 'kotlin'), ('kotlin', 'java')]:
            for language in order:
                command = ['java', '-cp', str(p), 'ProbeJava'] if language == 'java' else ['java', '-jar', str(p / 'probe.jar')]
                output = subprocess.check_output(command, text=True, timeout=60)
                groups = {4096: [], 65536: [], 262144: []}
                for line in output.splitlines():
                    chunk, run, elapsed, digest = line.split()
                    assert digest == expected and int(elapsed) > 0
                    groups[int(chunk)].append((int(run), int(elapsed)))
                for chunk, rows in groups.items():
                    assert [run for run, _ in rows] == list(range(8))
                    measured = [ns for run, ns in rows if run >= 3]
                    samples.append({'language': language, 'chunk': chunk, 'warmup_ns': [ns for run, ns in rows if run < 3], 'measured_ns': measured, 'median_ns': int(statistics.median(measured))})
        print(json.dumps({'digest': expected, 'digest_checks': 96, 'measured_samples': 60, 'samples': samples}, sort_keys=True))


if __name__ == '__main__':
    main()
