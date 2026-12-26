#!/usr/bin/env python3
"""Metadata-only investigation of RUN-068 drift; never admits a candidate."""
import json
import os
import re
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_toolchain import fetch, digest
from probe_patch_candidates import coordinates
from probe_dependency_advisories import collect

ROOT = Path(__file__).resolve().parents[1]
BASE = "https://repo.maven.apache.org/maven2"
VERSIONS = ("32.0.1-jre", "33.4.0-jre", "33.7.2-jre")
KEY = re.compile(r"[A-Za-z0-9_.+-]+:[A-Za-z0-9_.+-]+")
TOKEN = re.compile(r"[A-Za-z0-9_.+-]{1,100}")


def pom_rows(root):
    coordinate = coordinates(root)
    ns = root.tag[:-len("project")]
    def field(node, key):
        found = node.findall(ns + key)
        if len(found) > 1:
            raise ValueError("Duplicate POM field")
        return found[0].text.strip() if found and found[0].text else None
    rows = []
    for kind, path in (("direct", "dependencies/dependency"),
                       ("managed", "dependencyManagement/dependencies/dependency")):
        for dep in root.findall("/".join(ns + x for x in path.split("/"))):
            key = str(field(dep, "groupId")) + ":" + str(field(dep, "artifactId"))
            if not KEY.fullmatch(key) or len(rows) >= 200:
                raise ValueError("Invalid POM dependency")
            rows.append({"kind": kind, "key": key, "version_literal": field(dep, "version"),
                         "scope": field(dep, "scope"), "optional": field(dep, "optional")})
    parent = root.find(ns + "parent")
    return {"coordinate": ":".join(coordinate), "dependencies": rows,
            "parent": [field(parent, k) for k in ("groupId", "artifactId", "version")] if parent is not None else None}


def module_rows(data, version):
    component = data["component"]
    if (component.get("group"), component.get("module"), component.get("version")) != (
            "com.google.guava", "guava", version):
        raise ValueError("Module coordinate mismatch")
    variants = data["variants"]
    if not isinstance(variants, list) or not 1 <= len(variants) <= 64:
        raise ValueError("Variant budget")
    result = []
    names = set()
    for variant in variants:
        name = variant["name"]
        if not isinstance(name, str) or not name or len(name) > 150 or name in names:
            raise ValueError("Invalid variant name")
        names.add(name)
        deps = []
        for kind in ("dependencies", "dependencyConstraints"):
            for dep in variant.get(kind, []):
                key = dep["group"] + ":" + dep["module"]
                if not KEY.fullmatch(key) or len(deps) >= 200:
                    raise ValueError("Dependency budget")
                deps.append({"kind": kind, "key": key, "version": dep.get("version"),
                             "excludes": dep.get("excludes", [])})
        result.append({"name": name, "attributes": variant.get("attributes", {}),
                       "dependencies": deps, "available_at": variant.get("available-at")})
    return result


def self_test():
    xml = '<project><groupId>g</groupId><artifactId>a</artifactId><version>1</version><dependencies><dependency><groupId>g</groupId><artifactId>b</artifactId><version>${v}</version></dependency></dependencies></project>'
    assert pom_rows(ET.fromstring(xml))["dependencies"][0]["version_literal"] == "${v}"
    assert pom_rows(ET.fromstring(xml.replace("<dependencies>", "<dependencyManagement><dependencies>").replace("</dependencies>", "</dependencies></dependencyManagement>")))["dependencies"][0]["kind"] == "managed"
    data = {"component": {"group": "com.google.guava", "module": "guava", "version": "1"},
            "variants": [{"name": "runtime", "dependencies": [{"group": "g", "module": "a",
                                                               "version": {"requires": "2"}}]}]}
    assert module_rows(data, "1")[0]["dependencies"][0]["version"] == {"requires": "2"}
    for bad in ({**data, "variants": []}, {**data, "variants": data["variants"] * 2},
                {**data, "component": {**data["component"], "version": "2"}}):
        try:
            module_rows(bad, "1")
        except ValueError:
            continue
        raise AssertionError("Invalid module accepted")
    print("GUAVA_METADATA_FIXTURES 6 passed", flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    evidence = json.loads((ROOT / "docs/research/experiments/UTP-GUAVA-RUN-068-FAILURE.json").read_text())
    if evidence["run"] != "RUN-068" or evidence["conclusion"] != "failure" or len(evidence["exact_deltas"]) != 52:
        raise ValueError("Invalid failed graph evidence")
    added = sorted({c for r in evidence["exact_deltas"] for c in r["added"]})
    removed = sorted({c for r in evidence["exact_deltas"] for c in r["removed"]})
    if len(added) != 5 or len(removed) > 15:
        raise ValueError("Review changed delta inventory")
    observed = []
    with tempfile.TemporaryDirectory(prefix="filerion-guava-metadata-") as tmp:
        tmp = Path(tmp)
        for version in VERSIONS:
            url = f"{BASE}/com/google/guava/guava/{version}/guava-{version}"
            p = tmp / (version + ".pom")
            fetch(url + ".pom", p, 2_000_000, 45)
            row = pom_rows(ET.parse(p).getroot())
            if row["coordinate"] != "com.google.guava:guava:" + version:
                raise ValueError("POM coordinate mismatch")
            row.update(url=url + ".pom", sha256_observed=digest(p))
            parent = row["parent"]
            if parent:
                if any(not isinstance(v, str) or not TOKEN.fullmatch(v) for v in parent):
                    raise ValueError("Unresolved parent coordinate")
                g, a, v = parent
                u = f"{BASE}/{g.replace('.', '/')}/{a}/{v}/{a}-{v}.pom"
                pp = tmp / (version + "-parent.pom")
                fetch(u, pp, 2_000_000, 45)
                parent_row = pom_rows(ET.parse(pp).getroot())
                if parent_row["coordinate"] != ":".join(parent):
                    raise ValueError("Parent mismatch")
                parent_row.update(url=u, sha256_observed=digest(pp))
                row["parent_observed"] = parent_row
            m = tmp / (version + ".module")
            try:
                fetch(url + ".module", m, 2_000_000, 45)
            except Exception as exc:
                row["module"] = {"observed": False, "error_type": type(exc).__name__}
            else:
                row["module"] = {"observed": True, "url": url + ".module",
                                 "sha256_observed": digest(m),
                                 "variants": module_rows(json.loads(m.read_text()), version)}
            observed.append(row)
            print("GUAVA_METADATA " + json.dumps(row, sort_keys=True), flush=True)
    queries = [{"package": {"name": c.rsplit(":", 1)[0], "ecosystem": "Maven"},
                "version": c.rsplit(":", 1)[1]} for c in added]
    matches = collect(queries)
    result = {"pom_count": len(observed), "module_count": sum(r["module"]["observed"] for r in observed),
              "removed_coordinates": removed, "added_advisories": {c: matches[i] for i, c in enumerate(added)},
              "causal_graph_verified": False, "comparator_relaxed": False,
              "device_runtime": "not_run", "dependency_adoption": False}
    print("GUAVA_METADATA_SCOPE " + json.dumps(result, sort_keys=True), flush=True)
    if any(matches.values()):
        raise SystemExit("Added coordinate advisory match; retain blocker")


if __name__ == "__main__":
    main()
