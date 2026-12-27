#!/usr/bin/env python3
"""Package exact FTPS JARs and isolated LAN browser in a temporary APK.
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
from probe_connect_candidate import CENTRAL, fetch, sha, LIMIT
from probe_sdk import properties, license_fingerprint

ROOT=Path(__file__).resolve().parents[1]
PKG="com.decopa.filerion.ftpstest"
PROBES=ROOT/"docs/quality/probes"
ANDROID="{http://schemas.android.com/apk/res/android}"

def run(cmd, **kwargs):
    return subprocess.run(cmd,check=True,stdin=subprocess.DEVNULL,timeout=kwargs.pop("timeout",420),**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    proof=json.loads((ROOT/"docs/quality/FTPS-CANDIDATE-52139929322.json").read_text())
    prior=json.loads((ROOT/"docs/quality/FTPS-CANDIDATE-52138378924.json").read_text())
    coords={"commons-net:commons-net:3.13.0","commons-io:commons-io:2.21.0"}
    records=proof["artifacts"]
    if (proof["conclusion"]!="success" or proof["fixture_checks"]!=2 or
        proof["commit"]!="3e0618bcb615e4ed7f67a648b340429e8895da79" or
        len(records)!=2 or {r["coordinate"] for r in records}!=coords):
        raise ValueError("Missing exact FTPS evidence")
    for row in records:
        prev=next(r for r in prior["artifacts"] if r["coordinate"]==row["coordinate"])
        if any(prev[k]!=row[k] for k in ("jar_sha256","pom_sha256","jar_bytes")):
            raise ValueError("FTPS artifact drift")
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
    with tempfile.TemporaryDirectory(prefix="filerion-ftps-android-") as tmp:
        work=Path(tmp); proj=work/"project"; proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app=proj/"app"
        libs=app/"candidate-libs"; libs.mkdir()
        expected={}
        jar_hashes={}
        jar_paths=[]
        deadline=time.monotonic()+120
        for row in records:
            group,artifact,version=row["coordinate"].split(":")
            stem=artifact+"-"+version
            jar=libs/(stem+".jar")
            origin=f"{CENTRAL}/{group.replace('.', '/')}/{artifact}/{version}/{stem}"
            binary=fetch(origin+".jar",jar,LIMIT,deadline)
            if (len(binary),sha(binary))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("Exact FTPS JAR drift")
            jar_hashes[row["coordinate"]]=sha(binary)
            jar_paths.append("candidate-libs/"+jar.name)
            notices=app/"src/main/assets/third-party"/stem
            notices.mkdir(parents=True)
            if {lead["member"] for lead in row["notices"]}!={"META-INF/LICENSE.txt","META-INF/NOTICE.txt"} or len(row["notices"])!=2:
                raise ValueError("Unexpected notice inventory")
            with zipfile.ZipFile(jar) as archive:
                for lead in row["notices"]:
                    name=Path(lead["member"]).name
                    data=archive.read(lead["member"])
                    if sha(data)!=lead["sha256"] or len(data)!=lead["bytes"]:
                        raise ValueError("Notice drift")
                    (notices/name).write_bytes(data)
                    expected["assets/third-party/"+stem+"/"+name]=data
        if len(expected)!=4: raise ValueError("Notice count")
        src=app/"src/main/java/com/decopa/filerion/core"
        carrier=(PROBES/"FtpsReadChannelCandidate.java").read_text()
        (src/"FtpsReadChannelCandidate.java").write_text("package com.decopa.filerion.core;\n"+carrier)
        shutil.copy2(PROBES/"FtpsLoopbackTransport.kt",src/"FtpsLoopbackTransport.kt")
        shutil.copy2(PROBES/"FtpsLanTransport.kt",src/"FtpsLanTransport.kt")
        shutil.copy2(PROBES/"FtpsCandidateActivity.kt",src.parent/"FtpsCandidateActivity.kt")
        build=app/"build.gradle.kts"
        original=build.read_text()
        old='applicationId = "com.decopa.filerion"'
        if original.count(old)!=1: raise ValueError("Application ID drift")
        # Duplicate root license/notice resources are relocated byte-for-byte
        # into distinct audited assets; no broad resource exclusion.
        build.write_text(original.replace(old,f'applicationId = "{PKG}"')+
            '\nconfigure<com.android.build.api.dsl.ApplicationExtension> {\n'
            '    packaging.resources.excludes.addAll(setOf("META-INF/LICENSE.txt", "META-INF/NOTICE.txt"))\n}\n'
            +'dependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
        manifest=ET.parse(app/"src/main/AndroidManifest.xml").getroot()
        if any(x.tag.startswith("uses-permission") for x in manifest):
            raise ValueError("Baseline permission drift")
        candidate_permissions=["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK"]
        manifest_path=app/"src/main/AndroidManifest.xml"
        original_manifest=manifest_path.read_text()
        marker='    <activity android:name=".ConnectActivity" android:exported="false"/>'
        if original_manifest.count(marker)!=1: raise ValueError("Connect entry drift")
        permission_xml="".join(f'    <uses-permission android:name="{name}"/>\n' for name in candidate_permissions)
        manifest_path.write_text(original_manifest.replace("    <application ",permission_xml+"    <application ",1)
            .replace(marker,marker+'\n        <activity android:name=".FtpsCandidateActivity" android:exported="false"/>',1))
        connect=src.parent/"ConnectActivity.kt"
        content=connect.read_text()
        anchor="        val origin = field(R.string.connect_origin,"
        if content.count(anchor)!=1: raise ValueError("Connect form drift")
        connect.write_text(content.replace(anchor,
            '        button(root,R.string.ftps_candidate_title,!preparing) {\n'
            '            startActivity(Intent(this,FtpsCandidateActivity::class.java))\n        }\n'+anchor,1))
        for locale in ("values","values-tr"):
            strings=app/"src/main/res"/locale/"strings.xml"
            content=strings.read_text()
            extra=(PROBES/("ftps-candidate-"+locale+".xml")).read_text()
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
            print("FTPS_ANDROID_TASK "+json.dumps({"task":task,"result":"success"}),flush=True)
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
            ("MainActivity","ConnectActivity","PeerPairingActivity","PeerTransferActivity","FtpsCandidateActivity")):
            raise ValueError("Activity inventory drift")
        run([str(bt/"apksigner"),"verify",str(apk)],timeout=30)
        # Verify actual class definitions via dexdump, not a mere source import.
        needed={"Lorg/apache/commons/net/ftp/FTPSClient;","Lorg/apache/commons/io/IOUtils;",
                "Lcom/decopa/filerion/core/FtpsReadChannelCandidate;",
                "Lcom/decopa/filerion/core/FtpsLoopbackTransport;",
                "Lcom/decopa/filerion/core/FtpsLanTransport;","Lcom/decopa/filerion/FtpsCandidateActivity;"}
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
        print("FTPS_ANDROID_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "package":PKG,"jar_sha256":jar_hashes,"apk_sha256":sha(apk.read_bytes()),
            "apk_bytes":apk.stat().st_size,"permissions":candidate_permissions,"packaged_notices":len(expected),
            "dex_definitions":sorted(found),"lint":"passed","debug_signature_verified":True,
            "android_runtime":"not_run","dependency_adoption":False,"publisher_trust_verified":False}),flush=True)

if __name__=="__main__":
    main()
