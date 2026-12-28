#!/usr/bin/env python3
"""Build actual debug application on the designated free runner; no release or upload."""
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from junit_evidence import collect as collect_junit_evidence
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint

ROOT = Path(__file__).resolve().parents[1]
# Update atomically whenever adding or removing production unit tests.
EXPECTED_UNIT_TESTS = 722

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"], p["gradle"], p["agp"], p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected evaluation profile")
    # Bounded security exception: the historical research profile is immutable.
    # No silent fallback to the affected distribution.
    security = json.loads((ROOT/"docs/quality/GRADLE-SECURITY-52285672861.json").read_text())
    graph = json.loads((ROOT/"docs/quality/PATCHED-GRADLE-GRAPH-52287893680.json").read_text())
    version = "9.9.4"
    checksum = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
    if (security["conclusion"] != "success" or security["gradle"] != version or
        security["gradle_zip_sha256_verified"] != checksum or
        security["agp"] != p["agp"] or security["kotlin"] != p["kotlin"] or
        graph["conclusion"] != "success" or graph["gradle"] != version or
        graph["app_source"] != security["app_source"] or
        not graph["runtime_graph_and_artifacts_equal"] or graph["matched_coordinates"] != 0):
        raise ValueError("Missing development security exception evidence")
    print("FOUNDATION_TOOLCHAIN " + json.dumps({"gradle":version,"sha256_expected":checksum,
          "agp":p["agp"],"kotlin":p["kotlin"],"documented_full_kgp_support":False,
          "scope":"development_only","release":"not_run"}),flush=True)
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    verify_sha(jar, profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-foundation-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name, proj/name)
        shutil.copytree(ROOT/"app", proj/"app", ignore=shutil.ignore_patterns("build",".gradle"))
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch(f"https://services.gradle.org/distributions/gradle-{version}-bin.zip",dist,250_000_000,180)
        verify_sha(dist,checksum)
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/f"gradle-{version}/bin/gradle"),"--no-daemon","--console=plain","--stacktrace",
             "--project-dir",str(proj),"--write-verification-metadata","sha256"]
        for task in (":app:assembleDebug",":app:testDebugUnitTest",":app:lintDebug"):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=420)
            print("FOUNDATION_TASK "+json.dumps({"task":task,"result":"success"}),flush=True)
            if task == ":app:testDebugUnitTest":
                results=list((proj/"app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
                totals={k:0 for k in ("tests","failures","errors","skipped")}
                for file in results:
                    root=ET.parse(file).getroot()
                    if root.tag != "testsuite":
                        raise ValueError("Unexpected JUnit report root")
                    for k in totals:
                        value = int(root.attrib[k])
                        if value < 0:
                            raise ValueError("Negative JUnit result count")
                        totals[k] += value
                print("FOUNDATION_UNIT_TEST_OBSERVED "+json.dumps({
                    "expected":EXPECTED_UNIT_TESTS, "reports":len(results), **totals}),flush=True)
                if not results or totals["tests"]!=EXPECTED_UNIT_TESTS or any(totals[k] for k in ("failures","errors","skipped")):
                    raise ValueError("Missing or failing Foundation tests")
                method_totals, methods = collect_junit_evidence(results)
                if method_totals != totals:
                    raise ValueError("Method evidence disagrees with aggregate")
                print("FOUNDATION_METHOD_INDEX "+json.dumps({
                    "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
                    "reports":len(results),"count":len(methods)}),flush=True)
                for offset in range(0,len(methods),25):
                    print("FOUNDATION_METHODS "+json.dumps({
                        "offset":offset,"cases":methods[offset:offset+25]},separators=(",",":")),flush=True)
                print("FOUNDATION_UNIT_TESTS "+json.dumps(totals),flush=True)
        apks=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
        if len(apks)!=1: raise ValueError("Expected one debug APK")
        apk=apks[0]
        badging=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        if "package: name='com.decopa.filerion'" not in badging or "sdkVersion:'29'" not in badging or any(line.startswith("uses-permission") for line in badging.splitlines()):
            raise ValueError("Unexpected APK identity or permissions")
        subprocess.run([str(sdk/"build-tools/36.0.0/apksigner"),"verify",str(apk)],check=True,timeout=30)
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        print("FOUNDATION_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"apk_sha256":hashlib.sha256(apk.read_bytes()).hexdigest(),"apk_bytes":apk.stat().st_size,"unit_tests":totals,"permissions":0,"debug_signature_verified":True,"device_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

        # Separate non-release, non-installing candidate; normal APK remains permission-free.
        manifest=proj/"app/src/main/AndroidManifest.xml"
        original=manifest.read_text()
        if "<uses-permission" in original or 'android:usesCleartextTraffic="false"' not in original:
            raise ValueError("Unexpected base manifest")
        candidate_permissions = ["android.permission.INTERNET", "android.permission.ACCESS_LOCAL_NETWORK"]
        permission_xml = "".join(f'    <uses-permission android:name="{name}"/>\n' for name in candidate_permissions)
        manifest.write_text(original.replace("    <application ",permission_xml+"    <application ",1))
        gradle=proj/"app/build.gradle.kts"
        source=gradle.read_text()
        if source.count('applicationId = "com.decopa.filerion"')!=1:
            raise ValueError("Unexpected application ID")
        gradle.write_text(source.replace('applicationId = "com.decopa.filerion"','applicationId = "com.decopa.filerion.connecttest"'))
        for folder in ("values","values-tr"):
            labels=proj/"app/src/main/res"/folder/"strings.xml"
            label_source=labels.read_text()
            old='<string name="app_name">FILERION</string>'
            if label_source.count(old)!=1: raise ValueError("Missing app label")
            labels.write_text(label_source.replace(old,'<string name="app_name">FILERION Connect test</string>'))
        for task in (":app:assembleDebug",":app:lintDebug"):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=420)
        candidate=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
        if len(candidate)!=1: raise ValueError("Expected one Connect candidate")
        apk=candidate[0]
        badging=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        permissions=[line for line in badging.splitlines() if line.startswith("uses-permission")]
        if ("package: name='com.decopa.filerion.connecttest'" not in badging or
                len(permissions)!=len(candidate_permissions) or
                not all(any(f"name='{name}'" in line for line in permissions) for name in candidate_permissions)):
            raise ValueError("Unexpected Connect candidate identity or permissions")
        xmltree=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","xmltree",str(apk),"AndroidManifest.xml"],text=True,timeout=30)
        if not re.search(r'android:usesCleartextTraffic(?:\([^)]*\))?=\(type 0x12\)0x0\b',xmltree):
            raise ValueError("Connect candidate cleartext setting")
        blocks=re.split(r'(?m)^\s*E: activity\b[^\n]*\n',xmltree)[1:]
        connect=[part for part in blocks if '="com.decopa.filerion.ConnectActivity"' in part]
        if len(connect)!=1 or not re.search(r'android:exported(?:\([^)]*\))?=\(type 0x12\)0x0\b',connect[0]):
            raise ValueError("Connect candidate activity export setting")
        subprocess.run([str(sdk/"build-tools/36.0.0/apksigner"),"verify",str(apk)],check=True,timeout=30)
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        print("CONNECT_UI_CANDIDATE "+json.dumps({"commit":os.environ["GITHUB_SHA"],"package":"com.decopa.filerion.connecttest","permissions":candidate_permissions,"apk_sha256":hashlib.sha256(apk.read_bytes()).hexdigest(),"apk_bytes":apk.stat().st_size,"lint":"passed","debug_signature_verified":True,"device_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__":
    main()
