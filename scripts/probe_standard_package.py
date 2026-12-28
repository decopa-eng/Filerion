#!/usr/bin/env python3
"""Paired standard debug APK size diagnostic, no adoption or distribution."""
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_vault_package import zip_accounting

ROOT = Path(__file__).resolve().parents[1]
SOURCE = "485e40389920d4d6fd70edd52a855a072ba6dd9b"
PKG = "com.decopa.filerion"


def run(cmd, **kwargs):
    return subprocess.run(cmd, check=True, stdin=subprocess.DEVNULL,
                          timeout=kwargs.pop("timeout", 420), **kwargs)


def output(cmd):
    return run(cmd, capture_output=True, text=True, timeout=30).stdout


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def manifest_signature(tree):
    # Resource table IDs can move under shrinking; only allow normalization
    # of the three display-only application resource references. Every other
    # attribute, component and intent filter remains exact.
    return re.sub(r"(?m)^(\s*A: android:(?:theme|icon|label)(?:\([^)]*\))?=)@0x[0-9a-fA-F]+(\s*)$",
                  r"\1@resource\2", tree)


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    # Check accepted source identity, not just the commit carrying this probe.
    run(["git","diff","--quiet",SOURCE,"HEAD","--","app","settings.gradle.kts",
         "gradle.properties"],cwd=ROOT,timeout=30)
    evidence = json.loads((ROOT/"docs/quality/EXPERT-BUILD-52268494488.json").read_text())
    if (evidence["commit"] != SOURCE or evidence["conclusion"] != "success" or
        evidence["unit_tests"] != {"tests":693,"failures":0,"errors":0,"skipped":0} or
        evidence["permissions"] != 0 or evidence["debug_signature_verified"] is not True):
        raise ValueError("Missing accepted baseline evidence")
    profile=json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p=profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain drift")
    sdk=Path(os.environ["ANDROID_HOME"])
    jar=sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("SDK revision drift")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before=license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-standard-package-") as tmp:
        work=Path(tmp)
        proj=work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app=proj/"app"
        build=app/"build.gradle.kts"
        original=build.read_text()
        if "isMinifyEnabled" in original or "isShrinkResources" in original:
            raise ValueError("Unreviewed shrink configuration")
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
             "--stacktrace","--project-dir",str(proj),"--no-build-cache",
             "--no-configuration-cache","--write-verification-metadata","sha256"]
        tools=sdk/"build-tools/36.0.0"
        # No broad keep or missing-class suppression. Keep names for this
        # diagnostic, rather than add obfuscation as another variable.
        (app/"size-probe.pro").write_text("-dontobfuscate\n")

        def package(label, shrunk):
            build.write_text(original+(
                '\nconfigure<com.android.build.api.dsl.ApplicationExtension> {\n'
                '    buildTypes.getByName("debug") {\n'
                '        isMinifyEnabled = true\n'
                '        isShrinkResources = true\n'
                '        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "size-probe.pro")\n'
                '    }\n}\n' if shrunk else ""))
            for directory in (app/"build",proj/".gradle"):
                if directory.exists():
                    shutil.rmtree(directory)
            run(cmd+[":app:assembleDebug",":app:lintDebug"],env=env)
            apks=list((app/"build/outputs/apk/debug").glob("*.apk"))
            if len(apks)!=1:
                raise ValueError("Unexpected APK inventory")
            apk=work/(label+".apk")
            shutil.copy2(apks[0],apk)
            accounting=zip_accounting(apk)
            original_hash=sha(apk)
            badging=output([str(tools/"aapt"),"dump","badging",str(apk)])
            if (not badging.startswith("package: name='"+PKG+"'") or
                "sdkVersion:'29'" not in badging or "targetSdkVersion:'37'" not in badging or
                any(line.startswith("uses-permission") for line in badging.splitlines())):
                raise ValueError("APK identity/permission drift")
            tree=output([str(tools/"aapt"),"dump","xmltree",str(apk),"AndroidManifest.xml"])
            if not re.search(r'android:usesCleartextTraffic(?:\([^)]*\))?=\(type 0x12\)0x0\b',tree):
                raise ValueError("Cleartext boundary drift")
            if not re.search(r'android:allowBackup(?:\([^)]*\))?=\(type 0x12\)0x0\b',tree):
                raise ValueError("Backup boundary drift")
            blocks=re.split(r"(?m)^\s*E: activity\b[^\n]*\n",tree)[1:]
            expected={"MainActivity":True,"VaultInspectionActivity":False,
                "DocumentComparisonActivity":False,"ConnectActivity":False,
                "PeerPairingActivity":False,"PeerTransferActivity":False}
            if len(blocks)!=len(expected):
                raise ValueError("Activity inventory drift")
            for name, exported in expected.items():
                hits=[part for part in blocks if '="'+PKG+"."+name+'"' in part]
                flag="0xffffffff" if exported else "0x0"
                if len(hits)!=1 or not re.search(
                    r"android:exported(?:\([^)]*\))?=\(type 0x12\)"+flag+r"\b",hits[0]):
                    raise ValueError("Activity export boundary drift: "+name)
            sig=output([str(tools/"apksigner"),"verify","--print-certs",str(apk)])
            cert=re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$",sig)
            if len(cert)!=1:
                raise ValueError("Signer evidence")
            if shrunk and not (app/"build/outputs/mapping/debug/mapping.txt").is_file():
                raise ValueError("R8 mapping missing")
            if sha(apk)!=original_hash or not accounting["payload_by_group"].get("dex"):
                raise ValueError("APK evidence drift")
            item={"variant":label,"apk_bytes":accounting["total_bytes"],
                  "apk_sha256":original_hash,"debug_signer_sha256":cert[0].lower(),
                  "permissions":0,"lint":"passed","debug_signature_verified":True,
                  "minified":shrunk,"resource_shrunk":shrunk,"obfuscation":False,
                  "zip_accounting":{k:v for k,v in accounting.items() if k!="members"}}
            print("STANDARD_PACKAGE_VARIANT "+json.dumps(item),flush=True)
            return item,manifest_signature(tree)

        a,manifest_a=package("unminified",False)
        b,manifest_b=package("r8_resource_diagnostic",True)
        if (a["debug_signer_sha256"]!=b["debug_signer_sha256"] or manifest_a!=manifest_b):
            raise ValueError("Paired manifest or signer mismatch")
        if a["apk_sha256"]==b["apk_sha256"]:
            raise ValueError("Identical variant snapshots")
        x,y=a["zip_accounting"],b["zip_accounting"]
        keys=("member_payload_bytes","local_header_bytes","inter_member_gap_bytes",
              "central_directory_and_tail_bytes")
        delta={k:x[k]-y[k] for k in keys}
        saved=a["apk_bytes"]-b["apk_bytes"]
        if sum(delta.values())!=saved or license_fingerprint(sdk)!=before:
            raise ValueError("Accounting or SDK license drift")
        groups={k:x["payload_by_group"].get(k,0)-y["payload_by_group"].get(k,0)
                for k in sorted(set(x["payload_by_group"])|set(y["payload_by_group"]))}
        if sum(groups.values())!=delta["member_payload_bytes"]:
            raise ValueError("Group accounting mismatch")
        print("STANDARD_PACKAGE_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"accepted_source":SOURCE,
            "variants":[a,b],"apk_bytes_saved":saved,"byte_delta":delta,"group_delta":groups,
            "same_manifest_except_display_resource_ids":True,"same_debug_signer":True,
            "clean_build_outputs":True,"runtime":"not_run","release":"not_run",
            "distribution":"not_authorized","dependency_adoption":False,
            "optimization_adoption":False}),flush=True)


if __name__=="__main__":
    main()
