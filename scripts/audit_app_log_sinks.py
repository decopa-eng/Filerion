"""Read-only lexical log-sink inventory of the exact tracked Android source.

This is triage, not a redaction test or proof of absent runtime logging.
Never emit matched source text, values, exceptions or file contents.
"""
import hashlib
import json
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parent.parent
RULES = {
    "platform_log": r"\b(?:android\s*\.\s*util\s*\.\s*(?:Log|Slog)|(?:Log|Slog)\s*\.\s*(?:v|d|i|w|e|wtf|println|isLoggable|getStackTraceString)|__android_log_\w+)\b",
    "console": r"\b(?:System\s*\.\s*(?:out|err)|(?:print|println|printf|fprintf|fputs|puts)\s*\(|printStackTrace\s*\()",
    "logging_library": r"\b(?:Timber|Crashlytics|FirebaseAnalytics|Sentry|SLF4J|LoggerFactory|java\s*\.\s*util\s*\.\s*logging|org\s*\.\s*slf4j|LogManager|logback|log4j|HttpLoggingInterceptor|Telemetry|Analytics)\b",
    "exception_detail": r"\b(?:localizedMessage|stackTrace|stackTraceToString)\b|\b(?:e|ex|exception|error|failure|t|throwable|cause)\s*\.\s*message\b",
    "diagnostic_reference": r"\b(?:debugLog|logger|logging|logcat|diagnostic|diagnostics)\b",
}
PATTERNS = {key: re.compile(value, re.IGNORECASE) for key, value in RULES.items()}
SOURCE_SUFFIXES = {".kt", ".java", ".c", ".cc", ".cpp", ".cxx", ".h", ".hpp", ".rs", ".xml", ".aidl", ".kts", ".gradle", ".pro", ".toml", ".properties"}


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT)


def scope(path):
    parts = Path(path).parts
    if parts[:2] == ("app", "src"):
        return len(parts) >= 4 and not parts[2].startswith(("test", "androidTest")) and Path(path).suffix in SOURCE_SUFFIXES
    return path in {"app/build.gradle.kts", "settings.gradle.kts", "build.gradle.kts", "gradle.properties", "app/proguard-rules.pro", "gradle/libs.versions.toml"}


def scan(text):
    hits = set()
    for category, pattern in PATTERNS.items():
        for match in pattern.finditer(text):
            hits.add((text.count("\n", 0, match.start()) + 1, category))
    return sorted(hits)


def main():
    # A few sentinels establish detector operation, not application behavior.
    assert (1, "platform_log") in scan("android.util.Log.d(tag, value)")
    assert (1, "console") in scan("System.err.println(secret)")
    assert (1, "logging_library") in scan("import org.slf4j.LoggerFactory")
    assert (1, "exception_detail") in scan("exception.message")
    assert not scan("val x = 1")
    head = git("rev-parse", "HEAD").decode("ascii").strip()
    inventory = []
    matches = []
    for item in git("ls-tree", "-rz", "HEAD").split(b"\0"):
        if not item:
            continue
        meta, raw_path = item.split(b"\t", 1)
        mode, kind, sha = meta.decode("ascii").split()
        path = raw_path.decode("utf-8")
        if not scope(path):
            continue
        if kind != "blob" or mode not in {"100644", "100755"}:
            raise SystemExit("Unexpected tracked source object")
        raw = (ROOT / path).read_bytes()
        actual = hashlib.sha1(b"blob " + str(len(raw)).encode("ascii") + b"\0" + raw).hexdigest()
        if actual != sha:
            raise SystemExit("Source differs from exact tracked object")
        inventory.append((path, sha, len(raw)))
        for line, category in scan(raw.decode("utf-8")):
            matches.append({"path": path, "line": line, "category": category})
    if not inventory or not any(p[0].endswith("/MainActivity.kt") for p in inventory):
        raise SystemExit("Missing application source inventory")
    manifest = json.dumps(inventory, ensure_ascii=True, separators=(",", ":")).encode("ascii")
    result = {
        "commit": head,
        "files": len(inventory),
        "bytes": sum(row[2] for row in inventory),
        "inventory_sha256": hashlib.sha256(manifest).hexdigest(),
        "matches": len(matches),
        "scope": "tracked app source/config only; lexical candidates; excludes test, build output, third-party bytecode, OS and provider logging",
        "product_status": "not_run",
    }
    print("APP_LOG_SINK_INVENTORY " + json.dumps(result, sort_keys=True))
    for hit in matches:
        print("APP_LOG_SINK_CANDIDATE " + json.dumps(hit, sort_keys=True))


if __name__ == "__main__":
    main()
