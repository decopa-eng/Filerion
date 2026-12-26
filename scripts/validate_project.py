#!/usr/bin/env python3
"""Validate canonical FILERION planning registries. Standard library only."""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FILES = {
    "wp": ("docs/project/work-packages.json", "packages"),
    "r": ("docs/research/topics.json", "topics"),
    "src": ("docs/research/sources.json", "sources"),
    "find": ("docs/project/findings.json", "findings"),
    "dep": ("docs/project/third-party.json", "components"),
    "adr": ("docs/project/decisions.json", "decisions"),
}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def load(path, key):
    rows = json.loads((ROOT / path).read_text(encoding="utf-8"))[key]
    result = {row["id"]: row for row in rows}
    require(len(result) == len(rows), f"Duplicate IDs: {path}")
    return result

def record_path(value, message):
    require(isinstance(value, str) and bool(value), message)
    path = (ROOT / value).resolve()
    require(not Path(value).is_absolute() and path.is_relative_to(ROOT) and path.is_file() and path.stat().st_size > 0, message)

def graph(rows):
    visited, active = set(), set()
    def walk(key):
        require(key in rows, f"Unknown dependency: {key}")
        require(key not in active, f"Dependency cycle: {key}")
        if key in visited:
            return
        active.add(key)
        for dep in rows[key]["depends_on"]:
            walk(dep)
        active.remove(key)
        visited.add(key)
    for key in rows:
        walk(key)

def main():
    data = {name: load(*spec) for name, spec in FILES.items()}
    for key in ("wp", "r"):
        graph(data[key])
        for row in data[key].values():
            require(row["status"] in {"pending", "in_progress", "accepted", "blocked", "deferred"}, f"Invalid status: {row['id']}")
    packages = data["wp"]
    require(packages["WP-02"]["depends_on"] == ["WP-01"], "Research replan must follow discovery")
    require("WP-02" in packages["WP-03"]["depends_on"], "Foundation must follow research replan")
    require(packages["WP-13"]["depends_on"] == ["WP-03"], "Post-Foundation replan must follow Foundation")
    require("WP-13" in packages["WP-04"]["depends_on"], "SafeCore must follow post-Foundation replan")
    def ancestors(key):
        return {dep for parent in packages[key]["depends_on"] for dep in ({parent} | ancestors(parent))}
    for key in (f"WP-{i:02d}" for i in range(4, 13)):
        require("WP-13" in ancestors(key), f"Post-Foundation gate bypass: {key}")
    for key, row in packages.items():
        if row["status"] in {"accepted", "in_progress"}:
            require(all(packages[dep]["status"] == "accepted" for dep in row["depends_on"]), f"Unaccepted prerequisite: {key}")
    feature_data = json.loads((ROOT / "docs/product/features.json").read_text(encoding="utf-8"))
    feature_rows = feature_data["features"] + feature_data["core"]
    features = {row["id"] for row in feature_rows}
    require(len(features) == len(feature_rows), "Duplicate feature IDs")
    feature_topics = {row["id"]: set(row["research"]) for row in feature_rows}
    for key, topics in feature_topics.items():
        require(topics <= data["r"].keys(), f"Unknown feature research: {key}")
    for row in data["src"].values():
        require(set(row["topics"]) <= data["r"].keys(), row["id"])
        require(set(row["features"]) <= features, f"Unknown source feature: {row['id']}")
        for feature in row["features"]:
            require(set(row["topics"]) <= feature_topics[feature], f"Missing feature research link: {row['id']} / {feature}")
        for topic in row["topics"]:
            require(row["id"] in data["r"][topic]["evidence"], f"Missing reciprocal evidence: {row['id']} / {topic}")
    for row in data["r"].values():
        require(set(row["evidence"]) <= data["src"].keys(), row["id"])
        for source in row["evidence"]:
            require(row["id"] in data["src"][source]["topics"], f"Missing reciprocal topic: {row['id']} / {source}")
        if row.get("review_record"):
            record_path(row["review_record"], f"Invalid review record: {row['id']}")
    for row in data["find"].values():
        require(row["research"] in data["r"], row["id"])
        require(row.get("feature") is None or row["feature"] in features, f"Unknown finding feature: {row['id']}")
        require(set(row.get("evidence", [])) <= data["src"].keys(), f"Unknown finding evidence: {row['id']}")
        if row.get("feature"):
            require(row["research"] in feature_topics[row["feature"]], f"Missing finding feature research: {row['id']}")
    for row in data["adr"].values():
        require(set(row["sources"]) <= data["src"].keys(), row["id"])
        require(set(row["research"]) <= data["r"].keys(), row["id"])
    for row in data["dep"].values():
        require(row["source"] in data["src"], row["id"])
        require(type(row["adopted"]) is bool, f"Invalid adoption flag: {row['id']}")
        require(set(row.get("license_review_sources", [])) <= data["src"].keys(), f"Unknown license evidence: {row['id']}")
        if row.get("root_license_evidence"):
            evidence = row["root_license_evidence"]
            source = data["src"].get(evidence["source"])
            require(source is not None and re.fullmatch(r"[0-9a-f]{40}", evidence["blob_sha"]) and source.get("blob_sha") == evidence["blob_sha"], f"License blob mismatch: {row['id']}")
        if row.get("release_candidate"):
            release = row["release_candidate"]
            require(set(release["sources"]) <= data["src"].keys(), f"Unknown release evidence: {row['id']}")
            if row["adopted"]:
                require(release.get("adoption_blocked") is False and release.get("binary_verified") is True, f"Blocked release adoption: {row['id']}")
        if row["adopted"]:
            fields = json.loads((ROOT / FILES["dep"][0]).read_text(encoding="utf-8"))["adoption_required_fields"]
            require(all(row.get(k) not in (None, "", [], {}) for k in fields), f"Incomplete adoption: {row['id']}")
    research = data["r"]
    discovery = set(research) - {"R-20"}
    require(set(research["R-20"]["depends_on"]) == discovery, "R-20 must follow every discovery topic")
    for key, row in research.items():
        if row["status"] in {"accepted", "in_progress"}:
            require(all(research[dep]["status"] == "accepted" for dep in row["depends_on"]), f"Unaccepted research prerequisite: {key}")
        if row["status"] == "accepted":
            require(bool(row["evidence"]), f"Accepted research has no evidence: {key}")
            closure = row.get("closure_record")
            require(isinstance(closure, str) and bool(closure), f"Missing closure record: {key}")
            record_path(closure, f"Invalid closure record: {key}")
    if packages["WP-01"]["status"] == "accepted":
        require(all(research[key]["status"] == "accepted" for key in discovery), "WP-01 accepted before discovery closure")
    if research["R-20"]["status"] in {"accepted", "in_progress"}:
        require(packages["WP-01"]["status"] == "accepted", "R-20 started before WP-01 acceptance")
    if packages["WP-02"]["status"] == "accepted":
        require(research["R-20"]["status"] == "accepted", "WP-02 accepted before R-20 closure")
    state = (ROOT / "PROJECT-STATE.md").read_text(encoding="utf-8")
    require(re.search(rf"(?<!\d){len(data['src'])} sources\b", state), "Stale source count in PROJECT-STATE")
    require(re.search(rf"(?<!\d){len(data['find'])} findings\b", state), "Stale finding count in PROJECT-STATE")
    accepted = sum(research[key]["status"] == "accepted" for key in discovery)
    require(re.search(rf"(?<!\d){accepted}/{len(discovery)} discovery topics accepted\b", state), "Stale discovery acceptance count")
    print("Planning registries valid:", {name: len(rows) for name, rows in data.items()})

if __name__ == "__main__":
    main()
