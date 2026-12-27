#!/usr/bin/env python3
"""Passive exact-coordinate candidate observations. No binary execution or adoption."""
import hashlib
import io
import json
import os
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from urllib.parse import urljoin
from probe_candidate_origin_license import jar_leads

CENTRAL = "https://repo.maven.apache.org/maven2"
GOOGLE = "https://dl.google.com/dl/android/maven2"
CANDIDATES = [
    (CENTRAL, "com.squareup.okhttp3", "okhttp-android", "5.5.1", "aar"),
    (CENTRAL, "com.squareup.okhttp3", "okhttp-jvm", "5.5.1", "jar"),
    (CENTRAL, "com.squareup.okio", "okio-jvm", "3.18.1", "jar"),
    (CENTRAL, "org.jetbrains.kotlin", "kotlin-stdlib", "2.1.21", "jar"),
    (GOOGLE, "androidx.annotation", "annotation-jvm", "1.10.0", "jar"),
    (GOOGLE, "androidx.startup", "startup-runtime", "1.2.0", "aar"),
]
NS = "{http://maven.apache.org/POM/4.0.0}"
LIMIT = 24_000_000
META = 2_000_000


def sha(data):
    return hashlib.sha256(data).hexdigest()


def fetch(url, path, limit, deadline):
    remaining = deadline - time.monotonic()
    if remaining <= 1 or not any(url.startswith(b + "/") for b in (CENTRAL, GOOGLE)):
        raise ValueError("Origin or time budget")
    # No redirect, ambient curl config, credentials or local proxy.
    p = subprocess.run(["curl", "--disable", "--noproxy", "*", "--fail", "--silent",
        "--show-error", "--proto", "=https", "--connect-timeout", "10",
        "--max-time", "25", "--retry", "1", "--retry-max-time", "45",
        "--max-filesize", str(limit), "--output", str(path), "--write-out", "%{http_code}", url],
        capture_output=True, text=True, timeout=min(60, remaining))
    if p.returncode or p.stdout.strip() != "200" or not path.is_file() or not 0 < path.stat().st_size <= limit:
        raise ValueError("Retrieval failed; HTTP " + p.stdout.strip())
    return path.read_bytes()


def parse_pom(raw, coordinate):
    if not raw or len(raw) > META or b"\x00" in raw:
        raise ValueError("POM encoding/size")
    raw.decode("utf-8", errors="strict")
    if b"<!DOCTYPE" in raw.upper() or b"<!ENTITY" in raw.upper():
        raise ValueError("POM declaration")
    root = ET.fromstring(raw)
    if root.tag != NS + "project":
        raise ValueError("POM root")
    def value(node, name):
        return node.findtext(NS + name)
    actual = tuple(value(root, x) for x in ("groupId", "artifactId", "version"))
    if actual != coordinate:
        raise ValueError("POM coordinate mismatch")
    deps = []
    for node in root.findall(NS + "dependencies/" + NS + "dependency"):
        deps.append({k: value(node,k) for k in ("groupId","artifactId","version","scope","type","optional")})
    if len(deps) > 128:
        raise ValueError("POM dependency count")
    return {"packaging":value(root,"packaging") or "jar","literal_dependencies":deps,
            "license_declarations":[{k:value(n,k) for k in ("name","url")}
            for n in root.findall(NS+"licenses/"+NS+"license")],
            "scm":root.findtext(NS+"scm/"+NS+"url"),
            "effective_graph_resolved":False}


# Explicit known Kotlin platform-to-root publication candidates. Never follow an
# arbitrary metadata URL: fetch the computed Maven coordinate only.
ROOT_MODULES = {
    ("com.squareup.okhttp3","okhttp-android"): "okhttp",
    ("com.squareup.okhttp3","okhttp-jvm"): "okhttp",
    ("com.squareup.okio","okio-jvm"): "okio",
    ("androidx.annotation","annotation-jvm"): "annotation",
}


def module_url(base, coordinate):
    g,a,v = coordinate
    return f"{base}/{g.replace('.','/')}/{a}/{v}/{a}-{v}.module"


def identity(component):
    return tuple(component.get(k) for k in ("group","module","version"))


def module_identity(md, coordinate, base, read_root):
    component = md.get("component")
    variants = md.get("variants")
    if not isinstance(component,dict) or not isinstance(variants,list) or len(variants)>128:
        raise ValueError("Module metadata shape")
    current = module_url(base,coordinate)
    if identity(component) == coordinate and component.get("url") is None:
        return {"kind":"direct","component":component}
    g,a,v = coordinate
    root_name = ROOT_MODULES.get((g,a))
    root = (g,root_name,v)
    if root_name is None or identity(component) != root or not isinstance(component.get("url"),str):
        raise ValueError("Unexpected module component")
    root_url = module_url(base,root)
    if urljoin(current,component["url"]) != root_url:
        raise ValueError("Unexpected module root URL")
    raw = read_root(root_url)
    parent = json.loads(raw)
    parent_component = parent.get("component",{})
    parent_variants = parent.get("variants",[])
    if identity(parent_component) != root or parent_component.get("url") is not None or not isinstance(parent_variants,list) or len(parent_variants)>128:
        raise ValueError("Unexpected root identity")
    backlinks = []
    for variant in parent_variants:
        link = variant.get("available-at")
        if isinstance(link,dict) and identity(link) == coordinate:
            if not isinstance(link.get("url"),str) or urljoin(root_url,link["url"]) != current:
                raise ValueError("Invalid root backlink")
            backlinks.append(variant.get("name"))
    if not backlinks:
        raise ValueError("Missing root backlink")
    return {"kind":"platform_publication","component":component,"root_url":root_url,
            "root_sha256":sha(raw),"root_backlinks":backlinks}


def aar_leads(raw, folder):
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        members = z.infolist()
        names = [m.filename for m in members]
        if not 1 <= len(names) <= 10000 or len(set(names)) != len(names):
            raise ValueError("AAR inventory")
        for name in names:
            if (not name or len(name) > 1024 or name.startswith("/") or "\\" in name or
                ".." in name.split("/") or any(ord(c) < 32 for c in name)):
                raise ValueError("AAR path")
        def bounded(name, limit):
            m = z.getinfo(name)
            if not 0 < m.file_size <= limit or m.flag_bits & 1:
                raise ValueError("AAR member bound")
            with z.open(m) as stream:
                data = stream.read(limit + 1)
            if len(data) != m.file_size:
                raise ValueError("AAR member size")
            return data
        manifest = bounded("AndroidManifest.xml", META)
        classes = bounded("classes.jar", LIMIT)
        path = folder / "nested.jar"
        path.write_bytes(classes)
        inner = jar_leads(path)
        key = "META-INF/com/android/build/gradle/aar-metadata.properties"
        meta = bounded(key, 8192).decode("utf-8") if key in names else None
        return {"members":len(names), "manifest_sha256":sha(manifest),
                "manifest_text":manifest.decode("utf-8",errors="replace") if len(manifest) <= 16384 else None,
                "aar_metadata":meta, "classes_sha256":sha(classes), "classes":inner,
                "extra_jars":[n for n in names if n.endswith(".jar") and n != "classes.jar"],
                "native_members":[n for n in names if n.endswith(".so")],
                "signature_verified":False,"license_cleared":False}


def osv(coords, deadline):
    payload = json.dumps({"queries":[{"package":{"ecosystem":"Maven","name":g+":"+a},"version":v}
                                    for g,a,v in coords]})
    remaining = deadline - time.monotonic()
    if remaining <= 1:
        raise ValueError("Advisory time budget")
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp)/"osv.json"
        p = subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent","--show-error",
            "--proto","=https","--connect-timeout","10","--max-time","30","--max-filesize",str(META),
            "--header","Content-Type: application/json","--data-binary",payload,
            "--output",str(path),"--write-out","%{http_code}","https://api.osv.dev/v1/querybatch"],
            capture_output=True,text=True,timeout=min(40,remaining))
        if p.returncode or p.stdout.strip() != "200" or not path.is_file() or not 0 < path.stat().st_size <= META:
            raise ValueError("Advisory query failed")
        data = json.loads(path.read_bytes())
    rows = data["results"]
    if not isinstance(rows,list) or len(rows) != len(coords):
        raise ValueError("Advisory result shape")
    out = []
    for c,row in zip(coords,rows):
        if not isinstance(row,dict) or row.get("next_page_token"):
            raise ValueError("Incomplete advisory result")
        ids = [v["id"] for v in row.get("vulns",[])]
        if len(ids) > 256 or any(not re.fullmatch(r"[A-Za-z0-9_.:-]{1,160}",x) for x in ids):
            raise ValueError("Advisory identifiers")
        out.append({"coordinate":":".join(c),"advisories":sorted(set(ids))})
    return out


def self_test():
    def reject(fn):
        try:
            fn()
        except (ValueError, KeyError, ET.ParseError, zipfile.BadZipFile):
            return
        raise AssertionError("Expected rejection")
    p = b'<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>g</groupId><artifactId>a</artifactId><version>1</version></project>'
    assert parse_pom(p,("g","a","1"))["packaging"] == "jar"
    reject(lambda: parse_pom(p,("g","a","2")))
    reject(lambda: parse_pom(b'<!DOCTYPE project>'+p,("g","a","1")))
    reject(lambda: parse_pom(b"\x00"+p,("g","a","1")))
    with tempfile.TemporaryDirectory() as tmp:
        folder = Path(tmp)
        inner = io.BytesIO()
        with zipfile.ZipFile(inner,"w") as z:
            z.writestr("META-INF/LICENSE.txt","synthetic")
        def archive(extra=None, classes=True):
            out = io.BytesIO()
            with zipfile.ZipFile(out,"w") as z:
                z.writestr("AndroidManifest.xml","<manifest/>")
                if classes:
                    z.writestr("classes.jar",inner.getvalue())
                if extra:
                    z.writestr(extra,"x")
            return out.getvalue()
        assert aar_leads(archive(),folder)["classes"]["license_notice_leads"][0]["sha256"] == sha(b"synthetic")
        reject(lambda: aar_leads(archive("../escape"),folder))
        reject(lambda: aar_leads(archive(classes=False),folder))
    c = ("com.squareup.okhttp3","okhttp-android","5.5.1")
    r = {"group":c[0],"module":"okhttp","version":c[2]}
    direct = {"group":c[0],"module":c[1],"version":c[2]}
    assert module_identity({"component":direct,"variants":[]},c,CENTRAL,
                           lambda _: None)["kind"] == "direct"
    platform = {"component":{**r,"url":"../../okhttp/5.5.1/okhttp-5.5.1.module"},"variants":[]}
    parent = {"component":r,"variants":[{"name":"androidApi",
              "available-at":{**direct,"url":"../../okhttp-android/5.5.1/okhttp-android-5.5.1.module"}}]}
    assert module_identity(platform,c,CENTRAL,lambda _:json.dumps(parent).encode())["kind"] == "platform_publication"
    reject(lambda: module_identity({"component":{**r,"url":"https://other.example/x"},"variants":[]},c,CENTRAL,lambda _:None))
    reject(lambda: module_identity(platform,c,CENTRAL,lambda _:json.dumps({"component":r,"variants":[]}).encode()))
    reject(lambda: module_identity({"component":{**direct,"version":"wrong"},"variants":[]},c,CENTRAL,lambda _:None))
    print("CONNECT_CANDIDATE_FIXTURES 12/12 passed",flush=True)


def main():
    self_test()
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    deadline = time.monotonic()+360
    records = []
    with tempfile.TemporaryDirectory(prefix="filerion-connect-passive-") as tmp:
        folder = Path(tmp)
        for base,g,a,v,ext in CANDIDATES:
            stem = a+"-"+v
            root = f"{base}/{g.replace('.','/')}/{a}/{v}/{stem}"
            pom = fetch(root+".pom",folder/"candidate.pom",META,deadline)
            metadata = parse_pom(pom,(g,a,v))
            module = fetch(root+".module",folder/"candidate.module",META,deadline)
            md = json.loads(module)
            print("CONNECT_MODULE_OBSERVED "+json.dumps({"coordinate":":".join((g,a,v)),
                  "component":md.get("component"),"sha256":sha(module)},ensure_ascii=True),flush=True)
            publication = module_identity(md,(g,a,v),base,
                lambda url: fetch(url,folder/"root.module",META,deadline))
            binary = fetch(root+"."+ext,folder/("candidate."+ext),LIMIT,deadline)
            # Same-repository hash observation is not independent publisher trust.
            leads = aar_leads(binary,folder) if ext == "aar" else jar_leads(folder/"candidate.jar")
            row = {"coordinate":":".join((g,a,v)),"origin":root,"pom_sha256":sha(pom),
                   "module_sha256":sha(module),"binary_sha256":sha(binary),"binary_bytes":len(binary),
                   "metadata":metadata,"publication":publication,"variants":[{"name":x.get("name"),"attributes":x.get("attributes"),
                    "dependencies":x.get("dependencies"),"dependencyConstraints":x.get("dependencyConstraints"),
                    "available-at":x.get("available-at")} for x in md.get("variants",[])],
                   "archive":leads,"publisher_signature_verified":False}
            records.append(row)
            print("CONNECT_CANDIDATE "+json.dumps(row,ensure_ascii=True),flush=True)
    result = osv([(g,a,v) for _,g,a,v,_ in CANDIDATES],deadline)
    print("CONNECT_ADVISORY "+json.dumps(result),flush=True)
    print("CONNECT_PASSIVE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"coordinates":len(records),
          "osv_queries":len(result),"matched_coordinates":sum(bool(x["advisories"]) for x in result),
          "effective_graph_resolved":False,"publisher_trust_verified":False,
          "binary_executed":False,"dependency_adoption":False}),flush=True)


if __name__ == "__main__":
    main()
