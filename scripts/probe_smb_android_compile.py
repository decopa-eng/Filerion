#!/usr/bin/env python3
"""Compile exact SMB bridge against Android; no APK, DEX, install, runtime or dependency adoption."""
import json
import os
import re
import shutil
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from probe_toolchain import fetch as fetch_toolchain, verify_sha
from probe_connect_candidate import CENTRAL, fetch, sha, LIMIT
from probe_sdk import properties, license_fingerprint
from probe_connect_graph import validate, TASK
from smb_candidate_inputs import candidate_rows, OLD, NEW

ROOT=Path(__file__).resolve().parents[1]
PKG="com.decopa.filerion.smbcompile"
PROBES=ROOT/"docs/quality/probes"
ANDROID="{http://schemas.android.com/apk/res/android}"

def run(cmd, **kwargs):
    return subprocess.run(cmd,check=True,stdin=subprocess.DEVNULL,timeout=kwargs.pop("timeout",420),**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    records=candidate_rows()
    profile=json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p=profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"])!=("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain drift")
    sdk=Path(os.environ["ANDROID_HOME"])
    android_jar=sdk/"platforms/android-37.0/android.jar"
    if properties(android_jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("SDK revision drift")
    verify_sha(android_jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before=license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-smb-compile-") as tmp:
        work=Path(tmp); proj=work/"project"; proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app=proj/"app"
        libs=app/"candidate-libs"; libs.mkdir()
        jar_hashes={}
        jar_paths=[]
        src=app/"src/main/java/com/decopa/filerion/core"
        for name in ("SmbEncryptedTransportCandidate.java","SmbReadScopeCandidate.java","SmbScopedDiskCandidate.java"):
            (src/name).write_text("package com.decopa.filerion.core;\n"+(PROBES/name).read_text())
        shutil.copy2(PROBES/"SmbLoopbackTransport.kt",src/"SmbLoopbackTransport.kt")
        build=app/"build.gradle.kts"
        original=build.read_text()
        old_id='applicationId = "com.decopa.filerion"'
        if original.count(old_id)!=1: raise ValueError("Application ID drift")
        manifest=ET.parse(app/"src/main/AndroidManifest.xml").getroot()
        if any(x.tag.startswith("uses-permission") for x in manifest):
            raise ValueError("Baseline permission drift")
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch_toolchain("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
             "--stacktrace","--project-dir",str(proj),"--write-verification-metadata","sha256"]
        # Actual Maven graph for the explicit isolated version override.
        build.write_text(original+'\n'
            'dependencies { add("implementation", "com.hierynomus:smbj:0.15.0")\n'
            '    add("implementation", "org.bouncycastle:bcprov-jdk18on:1.87") { version { strictly("1.87") } }\n}\n'
            +TASK.read_text())
        proc=run(cmd+["--no-configuration-cache",":app:connectGraphProbe"],env=env,capture_output=True,text=True)
        lines=[line for line in proc.stdout.splitlines() if line.startswith("CONNECT_GRAPH ")]
        if len(lines)!=1: raise ValueError("Missing BC upgrade graph")
        graph=validate(json.loads(lines[0].split(" ",1)[1]))
        prior=json.loads((ROOT/"docs/quality/SMB-GRAPH-LICENSE-52150715112-PARTIAL.json").read_text())["graphs"][1]
        old={x["coordinate"]:x for x in prior["artifacts"]}
        expected={k:v for k,v in old.items() if k!=OLD}
        upgrade=next(r for r in records if r["coordinate"]==NEW)
        expected[NEW]={"coordinate":NEW,"name":"bcprov-jdk18on-1.87.jar",
                       "bytes":upgrade["jar_bytes"],"sha256":upgrade["jar_sha256"]}
        if ({x["coordinate"]:x for x in graph["artifacts"]}!=expected or
            len(graph["artifacts"])!=len(expected) or
            set(graph["nodes"])!=(set(prior["nodes"])-{OLD})|{NEW}):
            raise ValueError("Unexpected version graph delta")
        # Keep all prior non-BC edges exactly, permit the explicit root edge
        # and the existing SMBJ request to resolve only to BC 1.87.
        stable=lambda g: sorted(json.dumps(e,sort_keys=True) for e in g["edges"]
                                 if e["to"] not in (OLD,NEW))
        changed=[e for e in graph["edges"] if e["to"]==NEW]
        if (stable(graph)!=stable(prior) or len(changed)!=2 or
            {e["from"] for e in changed}!={"project::app","com.hierynomus:smbj:0.15.0"} or
            any(e["from"]=="com.hierynomus:smbj:0.15.0" and e["requested"]!=OLD for e in changed)):
            raise ValueError("Unexpected BC dependency edges")
        print("SMB_BC187_RESOLVED_GRAPH "+json.dumps(graph),flush=True)
        # Reuse the exact resolved JARs for the compile-only candidate; do not
        # download the same bytes again or include old BC on its classpath.
        for row in records:
            group,artifact,version=row["coordinate"].split(":")
            name=expected[row["coordinate"]]["name"]
            cache=work/"gradle-home/caches/modules-2/files-2.1"/group/artifact/version
            matches=list(cache.glob("*/"+name))
            if len(matches)!=1: raise ValueError("Missing resolved JAR")
            raw=matches[0].read_bytes()
            if (len(raw),sha(raw))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("SMB artifact drift")
            (libs/name).write_bytes(raw)
            jar_hashes[row["coordinate"]]=sha(raw)
            jar_paths.append("candidate-libs/"+name)
        build.write_text(original.replace(old_id,f'applicationId = "{PKG}"')+
            '\ndependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
        run(cmd+[":app:compileDebugKotlin",":app:compileDebugJavaWithJavac"],env=env)
        if list((app/"build/outputs").rglob("*.apk")):
            raise ValueError("Unexpected APK output")
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license state changed")
        print("SMB_ANDROID_COMPILE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "jar_sha256":jar_hashes,"kotlin":"compiled","java":"compiled","apk":"not_built",
            "permissions_added":0,"android_runtime":"not_run","dependency_adoption":False,
            "license_clearance":False,"publisher_trust_verified":False,"effective_graph_resolved":True}),flush=True)

if __name__=="__main__": main()
