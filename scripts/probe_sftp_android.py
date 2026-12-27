#!/usr/bin/env python3
"""Package exact previously qualified JSch and isolated LAN SFTP UI in a temporary APK.
No install, production dependency, actual remote connection, runtime test or release.
"""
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
from probe_connect_candidate import fetch, sha, LIMIT
from probe_sdk import properties, license_fingerprint

ROOT=Path(__file__).resolve().parents[1]
PKG="com.decopa.filerion.sftptest"
PROBES=ROOT/"docs/quality/probes"
ANDROID="{http://schemas.android.com/apk/res/android}"

def run(cmd, **kwargs):
    return subprocess.run(cmd,check=True,stdin=subprocess.DEVNULL,timeout=kwargs.pop("timeout",420),**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    proof=json.loads((ROOT/"docs/quality/SFTP-CANDIDATE-52135790568.json").read_text())
    passive=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    row=next(r for r in passive["records"] if r["coordinate"]=="com.github.mwiede:jsch:2.28.9")
    model=proof["exact_model"]
    if (proof["conclusion"]!="success" or proof["fixture_checks"]!=2 or
        model["published_runtime_dependencies"]!=0 or model["jar_sha256"]!=row["jar_sha256"] or
        model["pom_sha256"]!=row["pom_sha256"]):
        raise ValueError("Missing exact SFTP evidence")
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
    with tempfile.TemporaryDirectory(prefix="filerion-sftp-android-") as tmp:
        work=Path(tmp); proj=work/"project"; proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app=proj/"app"
        libs=app/"candidate-libs"; libs.mkdir()
        jar=libs/"jsch-2.28.9.jar"
        binary=fetch(row["origin"]+".jar",jar,LIMIT,time.monotonic()+60)
        if (len(binary),sha(binary))!=(row["jar_bytes"],row["jar_sha256"]):
            raise ValueError("Exact JSch JAR drift")
        # Only a hash-verified local file dependency: no remote transitive resolution.
        notices=app/"src/main/assets/third-party/jsch-2.28.9"; notices.mkdir(parents=True)
        expected={}
        with zipfile.ZipFile(jar) as archive:
            for lead in model["license_texts"]:
                name=Path(lead["member"]).name
                if name not in {"LICENSE.txt","LICENSE.JZlib.txt","LICENSE.jBCrypt.txt"}:
                    raise ValueError("Unexpected notice")
                data=archive.read(lead["member"])
                if sha(data)!=lead["sha256"] or len(data)!=lead["bytes"]:
                    raise ValueError("Notice drift")
                (notices/name).write_bytes(data)
                expected["assets/third-party/jsch-2.28.9/"+name]=data
        if len(expected)!=3: raise ValueError("Notice count")
        src=app/"src/main/java/com/decopa/filerion/core"
        carrier=(PROBES/"JschReadChannelCandidate.java").read_text()
        (src/"JschReadChannelCandidate.java").write_text("package com.decopa.filerion.core;\n"+carrier)
        shutil.copy2(PROBES/"JschLoopbackTransport.kt",src/"JschLoopbackTransport.kt")
        shutil.copy2(PROBES/"JschLanTransport.kt",src/"JschLanTransport.kt")
        shutil.copy2(PROBES/"SftpCandidateActivity.kt",src.parent/"SftpCandidateActivity.kt")
        build=app/"build.gradle.kts"
        original=build.read_text()
        old='applicationId = "com.decopa.filerion"'
        if original.count(old)!=1: raise ValueError("Application ID drift")
        build.write_text(original.replace(old,f'applicationId = "{PKG}"')+
            '\ndependencies { add("implementation", files("candidate-libs/jsch-2.28.9.jar")) }\n')
        manifest=ET.parse(app/"src/main/AndroidManifest.xml").getroot()
        if any(x.tag.startswith("uses-permission") for x in manifest):
            raise ValueError("Baseline permission drift")
        # Network permission and entry point exist ONLY in this temporary candidate.
        candidate_permissions=["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"]
        manifest_path=app/"src/main/AndroidManifest.xml"
        original_manifest=manifest_path.read_text()
        marker='    <activity android:name=".ConnectActivity" android:exported="false"/>'
        if original_manifest.count(marker)!=1: raise ValueError("Connect entry drift")
        permission_xml="".join(f'    <uses-permission android:name="{name}"/>\n' for name in candidate_permissions)
        manifest_path.write_text(original_manifest.replace("    <application ",permission_xml+"    <application ",1)
            .replace(marker,marker+'\n        <activity android:name=".SftpCandidateActivity" android:exported="false"/>',1))
        connect=src.parent/"ConnectActivity.kt"
        content=connect.read_text()
        anchor="        val origin = field(R.string.connect_origin,"
        if content.count(anchor)!=1: raise ValueError("Connect form drift")
        connect.write_text(content.replace(anchor,
            '        button(root,R.string.sftp_candidate_title,!preparing) {\n'
            '            startActivity(Intent(this,SftpCandidateActivity::class.java))\n        }\n'+anchor,1))
        for locale in ("values","values-tr"):
            strings=app/"src/main/res"/locale/"strings.xml"
            content=strings.read_text()
            extra=(PROBES/("sftp-candidate-"+locale+".xml")).read_text()
            if content.count("</resources>")!=1: raise ValueError("String resource drift")
            strings.write_text(content.replace("</resources>",extra+"\n</resources>"))
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch_toolchain("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
             "--stacktrace","--project-dir",str(proj),"--write-verification-metadata","sha256"]
        for task in (":app:assembleDebug",":app:lintDebug"):
            run(cmd+[task],env=env)
            print("SFTP_ANDROID_TASK "+json.dumps({"task":task,"result":"success"}),flush=True)
        apks=list((app/"build/outputs/apk/debug").glob("*.apk"))
        if len(apks)!=1: raise ValueError("APK count")
        apk=apks[0]; bt=sdk/"build-tools/36.0.0"
        badging=subprocess.check_output([str(bt/"aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        permissions=[re.search(r"name='([^']+)'",x).group(1) for x in badging.splitlines()
                     if x.startswith("uses-permission")]
        if (f"package: name='{PKG}'" not in badging or "sdkVersion:'29'" not in badging or
            sorted(permissions)!=sorted(candidate_permissions)):
            raise ValueError("APK permission/identity drift")
        xmltree=subprocess.check_output([str(bt/"aapt"),"dump","xmltree",str(apk),"AndroidManifest.xml"],text=True,timeout=30)
        if not re.search(r'android:usesCleartextTraffic(?:\([^)]*\))?=\(type 0x12\)0x0\b',xmltree):
            raise ValueError("Cleartext policy drift")
        if re.search(r'(?m)^\s*E: (provider|service|receiver|activity-alias)\b',xmltree):
            raise ValueError("Unexpected component")
        activity_names=re.findall(r'(?m)^\s*A: android:name(?:\([^)]*\))?="(com\.decopa\.filerion\.[^"]+Activity)"',xmltree)
        if sorted(activity_names)!=sorted("com.decopa.filerion."+n for n in
            ("MainActivity","ConnectActivity","PeerPairingActivity","PeerTransferActivity","SftpCandidateActivity")):
            raise ValueError("Activity inventory drift")
        run([str(bt/"apksigner"),"verify",str(apk)],timeout=30)
        # Verify actual class definitions via dexdump, not a mere source import.
        needed={"Lcom/jcraft/jsch/Session;","Lcom/decopa/filerion/core/JschReadChannelCandidate;",
                "Lcom/decopa/filerion/core/JschLoopbackTransport;",
                "Lcom/decopa/filerion/core/JschLanTransport;","Lcom/decopa/filerion/SftpCandidateActivity;"}
        found=set()
        with zipfile.ZipFile(apk) as archive:
            for name,data in expected.items():
                if archive.read(name)!=data: raise ValueError("Packaged notice drift")
            for name in archive.namelist():
                if not re.fullmatch(r"classes[0-9]*\.dex",name): continue
                dex=work/name; dex.write_bytes(archive.read(name))
                dump=work/"dexdump.txt"
                with dump.open("w") as out:
                    run([str(bt/"dexdump"),"-f",str(dex)],stdout=out,timeout=60)
                with dump.open(errors="replace") as lines:
                    for line in lines:
                        if "Class descriptor" in line:
                            for descriptor in needed:
                                if "'"+descriptor+"'" in line: found.add(descriptor)
        if found!=needed: raise ValueError("Expected DEX definitions missing")
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        print("SFTP_ANDROID_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "package":PKG,"jar_sha256":sha(binary),"apk_sha256":sha(apk.read_bytes()),
            "apk_bytes":apk.stat().st_size,"permissions":candidate_permissions,"packaged_notices":len(expected),
            "dex_definitions":sorted(found),"lint":"passed","debug_signature_verified":True,
            "android_runtime":"not_run","dependency_adoption":False,"publisher_trust_verified":False}),flush=True)

if __name__=="__main__":
    main()
