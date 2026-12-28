"""Bounded method-level evidence from local, synthetic-only Foundation JUnit reports."""
import re
import xml.etree.ElementTree as ET

_NAME = re.compile(r"[A-Za-z_$][A-Za-z0-9_$.]{0,255}\Z")
_KEYS = ("tests", "failures", "errors", "skipped")
_MAX_REPORT_BYTES = 2 * 1024 * 1024
_MAX_CASES = 10000


def collect(paths):
    """Return deterministic identities and counts; never emit test output or paths."""
    totals = dict.fromkeys(_KEYS, 0)
    cases = {}
    for path in sorted(paths):
        with path.open("rb") as stream:
            data = stream.read(_MAX_REPORT_BYTES + 1)
        if len(data) > _MAX_REPORT_BYTES or b"<!DOCTYPE" in data.upper() or b"<!ENTITY" in data.upper():
            raise ValueError("Unsupported JUnit report")
        root = ET.fromstring(data)
        if root.tag != "testsuite":
            raise ValueError("Unexpected JUnit report root")
        expected = {key: int(root.attrib[key]) for key in _KEYS}
        observed = dict.fromkeys(_KEYS, 0)
        for case in root.findall("testcase"):
            cls, method = case.attrib.get("classname", ""), case.attrib.get("name", "")
            if not cls.startswith("com.decopa.filerion.") or not _NAME.fullmatch(cls) or not _NAME.fullmatch(method):
                raise ValueError("Unexpected JUnit identity")
            key = (cls, method)
            if key in cases or len(cases) >= _MAX_CASES:
                raise ValueError("Duplicate or excessive JUnit identities")
            states = [child.tag for child in case if child.tag in ("failure", "error", "skipped")]
            if len(states) > 1:
                raise ValueError("Ambiguous JUnit outcome")
            state = states[0] if states else "passed"
            observed["tests"] += 1
            if state != "passed":
                observed[{"failure": "failures", "error": "errors", "skipped": "skipped"}[state]] += 1
            cases[key] = state
        if observed != expected:
            raise ValueError("JUnit report count mismatch")
        for key in _KEYS:
            totals[key] += observed[key]
    return totals, [{"class": cls, "method": method, "status": cases[(cls, method)]}
                    for cls, method in sorted(cases)]
