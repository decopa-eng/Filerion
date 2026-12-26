#!/usr/bin/env python3
"""Hash-pinned POM ancestry and filename lead classification, not legal clearance."""
import json
import os
import re
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_candidate_origin_license import BASE, ROOT, fetch, pom_leads, tasks
from probe_patch_candidates import coordinates
from probe_toolchain import verify_sha

TOKEN = re.compile(r"[A-Za-z0-9_.+-]{1,150}")
HASH = re.compile(r"[a-f0-9]{64}")
MAX_DEPTH = 8
MAX_POMS = 64


def literal(c):
    return isinstance(c,str) and len(c.split(":")) == 3 and all(
        TOKEN.fullmatch(v) and ".." not in v for v in c.split(":"))


def parent_coordinate(root):
    ns = root.tag[:-len("project")]
    parents = root.findall(ns+"parent")
    if len(parents)>1:
        raise ValueError("Duplicate parent")
    if not parents:
        return None
    fields=[]
    for k in ("groupId","artifactId","version"):
        values=parents[0].findall(ns+k)
        if len(values)!=1 or not values[0].text:
            raise ValueError("Missing/duplicate parent field")
        fields.append(values[0].text.strip())
    return ":".join(fields)


def walk(start, pins, read):
    chain=[]
    seen=set()
    current=start
    while current is not None:
        if not literal(current):
            return {"chain":chain,"status":"nonliteral_parent","unresolved_parent":current}
        if current in seen:
            raise ValueError("Parent cycle")
        if len(chain)>=MAX_DEPTH:
            return {"chain":chain,"status":"depth_limit","unresolved_parent":current}
        if current not in pins:
            return {"chain":chain,"status":"unpinned_parent","unresolved_parent":current}
        seen.add(current)
        row=read(current,pins[current])
        if row["coordinate"]!=current or row["sha256"]!=pins[current]:
            raise ValueError("Parent identity/hash mismatch")
        chain.append(row)
        current=row["parent"]
    return {"chain":chain,"status":"literal_chain_complete","unresolved_parent":None}


def classify(leads):
    binary_suffixes=(".class",".jar",".zip",".so",".dll",".exe",".dex",".bin")
    text_suffixes=(".txt",".md",".rst",".html",".htm",".xml")
    out={"text_name_candidates":[],"binary_name_leads":[],"unknown_name_leads":[]}
    for row in leads:
        leaf=row["member"].rsplit("/",1)[-1].lower()
        if leaf.endswith(binary_suffixes):
            bucket="binary_name_leads"
        elif "." not in leaf or leaf.endswith(text_suffixes):
            bucket="text_name_candidates"
        else:
            bucket="unknown_name_leads"
        out[bucket].append(row)
    return out


def self_test():
    root=ET.fromstring("<project><parent><groupId>g</groupId><artifactId>p</artifactId><version>1</version></parent></project>")
    assert parent_coordinate(root)=="g:p:1"
    assert parent_coordinate(ET.fromstring("<project/>")) is None
    pins={"g:a:1":"a"*64,"g:p:1":"b"*64}
    def row(c,h):
        return {"coordinate":c,"sha256":h,"parent":"g:p:1" if c=="g:a:1" else None,"direct_license_declarations":[]}
    assert len(walk("g:a:1",pins,row)["chain"])==2
    assert walk("g:a:1",{"g:a:1":"a"*64},row)["status"]=="unpinned_parent"
    assert walk("g:a:1",pins,lambda c,h:{**row(c,h),"parent":"g:p:${version}"})["status"]=="nonliteral_parent"
    for read in (lambda c,h:{**row(c,h),"parent":c},lambda c,h:{**row(c,h),"sha256":"0"*64}):
        try: walk("g:a:1",pins,read)
        except ValueError: continue
        raise AssertionError("Invalid parent chain accepted")
    z=classify([{"member":"META-INF/LICENSE.md"},{"member":"org/bouncycastle/LICENSE.class"},{"member":"NOTICE.foo"}])
    assert all(len(v)==1 for v in z.values())
    print("LICENSE_PARENT_FIXTURES 8 passed",flush=True)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_test()
    folder=ROOT/"docs/research/experiments"
    base=json.loads((folder/"UTP-LISTENER-RUN-084.json").read_text())
    origin=json.loads((folder/"CANDIDATE-ORIGIN-RUN-088.json").read_text())
    planned=tasks(base)
    if origin["run"]!="RUN-088" or origin["conclusion"]!="success" or len(origin["observations"])!=43:
        raise ValueError("Missing origin evidence")
    pins={}
    def add(c,h):
        if not literal(c) or not HASH.fullmatch(h) or c in pins and pins[c]!=h:
            raise ValueError("Invalid or conflicting POM pin")
        pins[c]=h
    for row in base["inventory"]:
        c=row["coordinate"]
        g,a,v=c.split(":")
        for artifact in row["artifacts"]:
            if artifact["name"]==a+"-"+v+".pom" and len(artifact["sha256"])==1:
                add(c,artifact["sha256"][0])
    for c,files in planned:
        g,a,v=c.split(":")
        add(c,files[a+"-"+v+".pom"])
    jars={r["coordinate"]:r for r in origin["observations"] if "jar" in r}
    poms={r["coordinate"]:r for r in origin["observations"] if "pom_license_declarations" in r}
    if len(jars)!=21 or len(poms)!=21:
        raise ValueError("Origin coverage mismatch")
    if set(jars)!=set(c for c,_ in planned) or set(poms)!=set(jars):
        raise ValueError("Origin coordinate mismatch")
    cache={}
    deadline=time.monotonic()+360
    total=0
    outcomes=[]
    with tempfile.TemporaryDirectory(prefix="filerion-license-parent-") as tmp:
        def read(c,h):
            nonlocal total
            if c in cache:
                return cache[c]
            if len(cache)>=MAX_POMS:
                raise ValueError("Parent retrieval budget")
            g,a,v=c.split(":")
            name=a+"-"+v+".pom"
            path=Path(tmp)/str(len(cache))
            url=f"{BASE}/{g.replace('.','/')}/{a}/{v}/{name}"
            fetch(url,path,2_000_000,deadline)
            verify_sha(path,h)
            total+=path.stat().st_size
            if total>24_000_000:
                raise ValueError("Parent byte budget")
            root=ET.parse(path).getroot()
            if ":".join(coordinates(root))!=c:
                raise ValueError("POM identity mismatch")
            row={"coordinate":c,"sha256":h,"url":url,"parent":parent_coordinate(root),
                 "direct_license_declarations":pom_leads(path,c)}
            cache[c]=row
            return row
        for c,files in planned:
            g,a,v=c.split(":")
            if poms[c]["sha256"]!=files[a+"-"+v+".pom"] or jars[c]["sha256"]!=files[a+"-"+v+".jar"]:
                raise ValueError("Origin pin mismatch")
            chain=walk(c,pins,read)
            if chain["chain"][0]["direct_license_declarations"]!=poms[c]["pom_license_declarations"]:
                raise ValueError("Direct license declaration drift")
            leads=classify(jars[c]["jar"]["license_notice_leads"])
            outcome={"coordinate":c,**chain,**leads,
                     "ancestor_declaration_count":sum(len(r["direct_license_declarations"]) for r in chain["chain"][1:]),
                     "effective_license_verified":False,"license_clearance":False}
            outcomes.append(outcome)
            print("LICENSE_PARENT "+json.dumps(outcome,sort_keys=True),flush=True)
    print("LICENSE_PARENT_SCOPE "+json.dumps({"candidates":len(outcomes),"unique_poms":len(cache),
          "bytes":total,"complete_literal_chains":sum(r["status"]=="literal_chain_complete" for r in outcomes),
          "unresolved_chains":sum(r["status"]!="literal_chain_complete" for r in outcomes),
          "with_direct_declarations":sum(bool(r["chain"][0]["direct_license_declarations"]) for r in outcomes),
          "with_ancestor_declarations":sum(r["ancestor_declaration_count"]>0 for r in outcomes),
          "binary_name_leads":sum(len(r["binary_name_leads"]) for r in outcomes),
          "independent_publisher_trust":False,"effective_license_verified":False,
          "license_clearance":False,"dependency_adoption":False}),flush=True)


if __name__=="__main__":
    main()
