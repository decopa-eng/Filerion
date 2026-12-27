#!/usr/bin/env python3
"""Temporary Android candidate packaging trial; no install, release, or production import."""
import json
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_graph import validate, artifact_key, content_identity
from probe_connect_candidate import sha

ROOT=Path(__file__).resolve().parents[1]
A="{http://schemas.android.com/apk/res/android}"
T="{http://schemas.android.com/tools}"
PROVIDER="androidx.startup.InitializationProvider"
INITIALIZER="okhttp3.internal.platform.PlatformInitializer"
PKG="com.decopa.filerion"

def manifest_summary(root, guarded):
    if root.tag!="manifest" or root.get("package")!=PKG:
        raise ValueError("Manifest identity")
    permissions=[e.get(A+"name") for e in root if e.tag.startswith("uses-permission")]
    app=root.find("application")
    if app is None:
        raise ValueError("Missing application")
    components=[(e.tag,e.get(A+"name")) for e in app if e.tag in
                ("activity","activity-alias","provider","service","receiver")]
    activities=app.findall("activity")
    names=[e.get(A+"name","") for e in activities]
    normalized=[PKG+n if n.startswith(".") else n for n in names]
    if sorted(normalized)!=[PKG+".ConnectActivity",PKG+".MainActivity"]:
        raise ValueError("Activity inventory")
    connect=activities[normalized.index(PKG+".ConnectActivity")]
    if connect.get(A+"exported")!="false" or connect.find("intent-filter") is not None:
        raise ValueError("Unexpected Connect activity exposure")
    other=[(k,n) for k,n in components if k!="activity"]
    providers=app.findall("provider")
    if guarded:
        if permissions or other or app.get(A+"usesCleartextTraffic")!="false" or app.get(A+"name") not in (
                PKG+".ConnectProbeApplication",".ConnectProbeApplication"):
            raise ValueError("Guarded manifest has unexpected capability")
    else:
        if permissions!=["android.permission.INTERNET"] or other!=[("provider",PROVIDER)]:
            raise ValueError("Raw manifest capability drift")
        provider=providers[0]
        if provider.get(A+"exported")!="false" or provider.get(A+"authorities")!=PKG+".androidx-startup":
            raise ValueError("Unexpected startup provider")
        metadata=provider.findall("meta-data")
        if len(metadata)!=1 or metadata[0].get(A+"name")!=INITIALIZER or metadata[0].get(A+"value")!="androidx.startup":
            raise ValueError("Unexpected initializer")
    return {"permissions":permissions,"components":components,"application":app.get(A+"name"),
            "cleartext":app.get(A+"usesCleartextTraffic")}

def assert_graph(expected, actual, allow_startup_edge=False):
    def artifacts(g):
        return {artifact_key(a):content_identity(a) for a in g["artifacts"]}
    def edges(g):
        return sorted(json.dumps(e,sort_keys=True) for e in g["edges"])
    desired=list(expected["edges"])
    if allow_startup_edge:
        desired.append({"from":"project::app","to":"androidx.startup:startup-runtime:1.2.0",
                        "requested":"androidx.startup:startup-runtime:1.2.0","constraint":False})
    if (set(actual["nodes"])!=set(expected["nodes"]) or
            edges(actual)!=edges({"edges":desired}) or artifacts(actual)!=artifacts(expected)):
        raise ValueError("Candidate graph drift")



def guarded_source(text):
    ET.register_namespace("android", A[1:-1])
    ET.register_namespace("tools", T[1:-1])
    root=ET.fromstring(text)
    apps=root.findall("application")
    if root.tag!="manifest" or len(apps)!=1:
        raise ValueError("Manifest source drift")
    app=apps[0]
    if (app.get(A+"usesCleartextTraffic")!="false" or A+"name" in app.attrib or
            any(e.tag.startswith("uses-permission") for e in root) or
            any(e.tag in ("provider","service","receiver","activity-alias") for e in app)):
        raise ValueError("Unexpected baseline capability")
    app.set(A+"name",".ConnectProbeApplication")
    root.insert(0,ET.Element("uses-permission",{A+"name":"android.permission.INTERNET",T+"node":"remove"}))
    ET.SubElement(app,"provider",{A+"name":PROVIDER,T+"node":"remove"})
    result=ET.tostring(root,encoding="unicode")
    ET.fromstring(result)
    return result

def source_test(baseline):
    original=ET.fromstring(baseline)
    modified=ET.fromstring(guarded_source(baseline))
    app=modified.find("application")
    assert app.attrib=={**original.find("application").attrib,A+"name":".ConnectProbeApplication"}
    assert modified.find("uses-permission").attrib=={A+"name":"android.permission.INTERNET",T+"node":"remove"}
    assert app.find("provider").attrib=={A+"name":PROVIDER,T+"node":"remove"}
    assert [ET.tostring(e) for e in app.findall("activity")]==[ET.tostring(e) for e in original.find("application").findall("activity")]
    for invalid in (baseline.replace('usesCleartextTraffic="false"','usesCleartextTraffic="true"'),
                    baseline.replace('<application ','<application android:name=".Other" '),
                    baseline.replace('<application ','<uses-permission android:name="android.permission.INTERNET"/><application '),
                    baseline.replace('</application>','<provider android:name=".Other"/></application>'),
                    baseline.replace('</manifest>','<application/></manifest>')):
        if invalid==baseline:
            raise AssertionError("Source mutation not exercised")
        try:
            guarded_source(invalid)
        except ValueError:
            continue
        raise AssertionError("Expected source rejection")

def self_test():
    source_test((ROOT/"app/src/main/AndroidManifest.xml").read_text())
    raw=f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PKG}"><uses-permission android:name="android.permission.INTERNET"/><application><activity android:name=".MainActivity"/><activity android:name=".ConnectActivity" android:exported="false"/><provider android:name="{PROVIDER}" android:exported="false" android:authorities="{PKG}.androidx-startup"><meta-data android:name="{INITIALIZER}" android:value="androidx.startup"/></provider></application></manifest>'
    guarded=f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{PKG}"><application android:name=".ConnectProbeApplication" android:usesCleartextTraffic="false"><activity android:name=".MainActivity"/><activity android:name=".ConnectActivity" android:exported="false"/></application></manifest>'
    assert len(manifest_summary(ET.fromstring(raw),False)["permissions"])==1
    assert manifest_summary(ET.fromstring(guarded),True)["permissions"]==[]
    def reject(xml, flag):
        try:
            manifest_summary(ET.fromstring(xml),flag)
        except ValueError:
            return
        raise AssertionError("Expected manifest rejection")
    reject(raw.replace(f'android:name="{PROVIDER}" android:exported="false"',f'android:name="{PROVIDER}" android:exported="true"'),False)
    reject(guarded.replace('android:name=".ConnectActivity" android:exported="false"','android:name=".ConnectActivity" android:exported="true"'),True)
    reject(guarded.replace('<activity android:name=".ConnectActivity" android:exported="false"/>',''),True)
    reject(raw.replace(INITIALIZER,"unexpected"),False)
    reject(guarded.replace('usesCleartextTraffic="false"','usesCleartextTraffic="true"'),True)
    reject(guarded.replace("<application",'<uses-permission android:name="android.permission.INTERNET"/><application'),True)
    reject(guarded.replace("</application>",'<service android:name=".Unexpected"/></application>'),True)
    graph=json.loads((ROOT/"docs/quality/CONNECT-GRAPH-52050386951.json").read_text())
    expected=validate(next(g for g in graph["graphs"] if g["scope"]=="candidate"))
    assert_graph(expected,expected)
    edge={"from":"project::app","to":"androidx.startup:startup-runtime:1.2.0",
          "requested":"androidx.startup:startup-runtime:1.2.0","constraint":False}
    explicit={**expected,"edges":expected["edges"]+[edge]}
    assert_graph(expected,explicit,True)
    def reject_graph(actual,flag):
        try:
            assert_graph(expected,actual,flag)
        except ValueError:
            return
        raise AssertionError("Expected graph rejection")
    reject_graph(explicit,False)
    reject_graph(expected,True)
    reject_graph({**explicit,"artifacts":[{**explicit["artifacts"][0],"sha256":"0"*64}]+
                 explicit["artifacts"][1:]},True)
    print("CONNECT_ANDROID_FIXTURES 20/20 passed",flush=True)

def main():
    self_test()
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT"))!=(
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    graph=json.loads((ROOT/"docs/quality/CONNECT-GRAPH-52050386951.json").read_text())
    functional=json.loads((ROOT/"docs/quality/CONNECT-FUNCTIONAL-52050905347.json").read_text())
    if graph["conclusion"]!="success" or functional["conclusion"]!="success" or functional["tests"]["tests"]!=7:
        raise ValueError("Missing candidate evidence")
    expected=validate(next(g for g in graph["graphs"] if g["scope"]=="candidate"))
    profile=json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p=profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"])!=("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain")
    sdk=Path(os.environ["ANDROID_HOME"])
    jar=sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("SDK")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before=license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-connect-android-") as tmp:
        work=Path(tmp)
        proj=work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        build=proj/"app/build.gradle.kts"
        build.write_text(build.read_text()+'\ndependencies { add("implementation", "com.squareup.okhttp3:okhttp:5.5.1") }\n'+
            (ROOT/"docs/quality/probes/ConnectGraphProbe.gradle.kts").read_text())
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--no-configuration-cache","--console=plain",
             "--project-dir",str(proj)]
        def check_graph(label, allow_startup_edge=False):
            proc=subprocess.run(cmd+[":app:connectGraphProbe"],env=env,stdin=subprocess.DEVNULL,
                                capture_output=True,text=True,timeout=300)
            if proc.returncode:
                print(proc.stdout[-12000:],proc.stderr[-12000:],flush=True)
                raise ValueError("Candidate graph resolution")
            lines=[x for x in proc.stdout.splitlines() if x.startswith("CONNECT_GRAPH ")]
            if len(lines)!=1:
                raise ValueError("Graph output")
            actual=validate(json.loads(lines[0].split(" ",1)[1]))
            assert_graph(expected,actual,allow_startup_edge)
            print("CONNECT_ANDROID_GRAPH_MATCH "+json.dumps({"scope":label,"nodes":len(actual["nodes"]),
                  "artifacts":len(actual["artifacts"]),"edges":len(actual["edges"])}),flush=True)
        check_graph("raw")
        def run(task):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=300)
        def inspect(label,guarded):
            run(":app:assembleDebug")
            manifests=list((proj/"app/build/intermediates/packaged_manifests/debug").rglob("AndroidManifest.xml"))
            if len(manifests)!=1:
                raise ValueError("Expected one packaged manifest")
            summary=manifest_summary(ET.parse(manifests[0]).getroot(),guarded)
            apks=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
            if len(apks)!=1:
                raise ValueError("Expected one APK")
            apk=apks[0]
            bt=sdk/"build-tools/36.0.0"
            badging=subprocess.check_output([str(bt/"aapt"),"dump","badging",str(apk)],text=True,timeout=30)
            if "package: name='com.decopa.filerion'" not in badging or "sdkVersion:'29'" not in badging:
                raise ValueError("APK identity")
            permissions=[line for line in badging.splitlines() if line.startswith("uses-permission")]
            if (guarded and permissions) or (not guarded and (len(permissions)!=1 or "android.permission.INTERNET" not in permissions[0])):
                raise ValueError("APK permission drift")
            xmltree=subprocess.check_output([str(bt/"aapt"),"dump","xmltree",str(apk),"AndroidManifest.xml"],text=True,timeout=30)
            if guarded and (PROVIDER in xmltree or INITIALIZER in xmltree or "ConnectProbeApplication" not in xmltree):
                raise ValueError("APK startup drift")
            if not guarded and (PROVIDER not in xmltree or INITIALIZER not in xmltree):
                raise ValueError("Raw APK startup drift")
            subprocess.run([str(bt/"apksigner"),"verify",str(apk)],check=True,timeout=30)
            data={"scope":label,"manifest":summary,"apk_bytes":apk.stat().st_size,
                  "apk_sha256":sha(apk.read_bytes()),"debug_signature_verified":True}
            print("CONNECT_ANDROID_PACKAGE "+json.dumps(data),flush=True)
            return data
        raw=inspect("raw_candidate",False)
        manifest=proj/"app/src/main/AndroidManifest.xml"
        manifest.write_text(guarded_source(manifest.read_text()))
        src=proj/"app/src/main/java/com/decopa/filerion"
        (src/"ConnectProbeApplication.kt").write_text(
            'package com.decopa.filerion\nimport android.app.Application\nimport okhttp3.OkHttp\n'
            'class ConnectProbeApplication : Application() {\n'
            '    override fun onCreate() { super.onCreate(); OkHttp.initialize(applicationContext) }\n}\n')
        shutil.copy2(ROOT/"docs/quality/probes/OkHttpDavProbe.kt",src/"core/OkHttpDavProbe.kt")
        # The manifest directly names the removal target. Make its existing runtime
        # artifact visible on the compile classpath; no new runtime artifact allowed.
        with build.open("a") as stream:
            stream.write('\ndependencies { add("implementation", "androidx.startup:startup-runtime:1.2.0") }\n')
        check_graph("guarded",True)
        guarded=inspect("guarded_candidate",True)
        run(":app:lintDebug")
    if license_fingerprint(sdk)!=before:
        raise ValueError("SDK license state changed")
    print("CONNECT_ANDROID_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "raw_apk_bytes":raw["apk_bytes"],"guarded_apk_bytes":guarded["apk_bytes"],
        "raw_permissions":1,"guarded_permissions":0,"manual_initialization_compiled":True,
        "lint":"passed","device_runtime":"not_run","dependency_adoption":False,
        "publisher_trust_verified":False}),flush=True)

if __name__=="__main__":
    main()
