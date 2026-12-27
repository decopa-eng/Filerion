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
    proof=json.loads((ROOT/"docs/quality/SMB-SERVER-52148429684.json").read_text())
    root=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    deps=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())
    records=[r for r in root["records"] if r["coordinate"]=="com.hierynomus:smbj:0.15.0"]+deps["records"]
    if proof["conclusion"]!="success" or proof["actual_smb_session"]!="passed" or len(records)!=5 or (
        {r["coordinate"]:r["jar_sha256"] for r in records}!=proof["jar_sha256"]):
        raise ValueError("Missing actual SMB and exact artifact evidence")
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
        deadline=time.monotonic()+220
        for row in records:
            _,artifact,version=row["coordinate"].split(":")
            jar=libs/(artifact+"-"+version+".jar")
            raw=fetch(row["origin"]+".jar",jar,LIMIT,deadline)
            if (len(raw),sha(raw))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("SMB artifact drift")
            jar_hashes[row["coordinate"]]=sha(raw)
            jar_paths.append("candidate-libs/"+jar.name)
        src=app/"src/main/java/com/decopa/filerion/core"
        for name in ("SmbEncryptedTransportCandidate.java","SmbReadScopeCandidate.java","SmbScopedDiskCandidate.java"):
            (src/name).write_text("package com.decopa.filerion.core;\n"+(PROBES/name).read_text())
        shutil.copy2(PROBES/"SmbLoopbackTransport.kt",src/"SmbLoopbackTransport.kt")
        build=app/"build.gradle.kts"
        original=build.read_text()
        old='applicationId = "com.decopa.filerion"'
        if original.count(old)!=1: raise ValueError("Application ID drift")
        build.write_text(original.replace(old,f'applicationId = "{PKG}"')+
            '\ndependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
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
        run(cmd+[":app:compileDebugKotlin",":app:compileDebugJavaWithJavac"],env=env)
        if list((app/"build/outputs").rglob("*.apk")):
            raise ValueError("Unexpected APK output")
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license state changed")
        print("SMB_ANDROID_COMPILE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "jar_sha256":jar_hashes,"kotlin":"compiled","java":"compiled","apk":"not_built",
            "permissions_added":0,"android_runtime":"not_run","dependency_adoption":False,
            "license_clearance":False,"publisher_trust_verified":False}),flush=True)

if __name__=="__main__": main()
