#!/usr/bin/env python3
"""Measure isolated zero-permission SMB debug APK, then conservative R8 variant.
No install, user entry, upload, release or runtime qualification.
"""
import json
import sys
import hashlib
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
from smb_candidate_inputs import candidate_rows, NEW

ROOT=Path(__file__).resolve().parents[1]
PKG="com.decopa.filerion.smbpackage"
PROBES=ROOT/"docs/quality/probes"
ANDROID="{http://schemas.android.com/apk/res/android}"

def run(cmd, **kwargs):
    return subprocess.run(cmd,check=True,stdin=subprocess.DEVNULL,timeout=kwargs.pop("timeout",420),**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    global PKG
    if sys.argv[1:] not in ([],["--lan-ui"]): raise SystemExit("Unexpected arguments")
    lan_ui=sys.argv[1:]==["--lan-ui"]
    if lan_ui: PKG="com.decopa.filerion.smbtest"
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
    with tempfile.TemporaryDirectory(prefix="filerion-smb-package-") as tmp:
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
        candidate_permissions=["android.permission.INTERNET","android.permission.ACCESS_LOCAL_NETWORK","android.permission.ACCESS_NETWORK_STATE"] if lan_ui else []
        if lan_ui:
            shutil.copy2(PROBES/"SmbLanTransport.kt",src/"SmbLanTransport.kt")
            shutil.copy2(PROBES/"SmbNetworkApproval.kt",src/"SmbNetworkApproval.kt")
            shutil.copy2(PROBES/"SmbCandidateActivity.kt",src.parent/"SmbCandidateActivity.kt")
            manifest_path=app/"src/main/AndroidManifest.xml"
            original_manifest=manifest_path.read_text()
            marker='    <activity android:name=".ConnectActivity" android:exported="false"/>'
            if original_manifest.count(marker)!=1: raise ValueError("Connect entry drift")
            permission_xml="".join(f'    <uses-permission android:name="{name}"/>\n' for name in candidate_permissions)
            manifest_path.write_text(original_manifest.replace("    <application ",permission_xml+"    <application ",1)
                .replace(marker,marker+'\n        <activity android:name=".SmbCandidateActivity" android:exported="false"/>',1))
            connect=src.parent/"ConnectActivity.kt"
            content=connect.read_text()
            anchor="        val origin = field(R.string.connect_origin,"
            if content.count(anchor)!=1: raise ValueError("Connect form drift")
            connect.write_text(content.replace(anchor,
                '        button(root,R.string.smb_candidate_title,!preparing) {\n'
                '            startActivity(Intent(this,SmbCandidateActivity::class.java))\n        }\n'+anchor,1))
            for locale in ("values","values-tr"):
                path=app/"src/main/res"/locale/"strings.xml"
                content=path.read_text()
                extra=(PROBES/("smb-candidate-"+locale+".xml")).read_text()
                if content.count("</resources>")!=1: raise ValueError("String resource drift")
                path.write_text(content.replace("</resources>",extra+"\n</resources>"))
        java=os.environ["JAVA_HOME_21_X64"]
        env={**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
             "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch_toolchain("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd=[str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
             "--stacktrace","--project-dir",str(proj),"--write-verification-metadata","sha256"]
        proof=json.loads((ROOT/"docs/quality/SMB-ANDROID-COMPILE-52155716024.json").read_text())
        server=json.loads((ROOT/"docs/quality/SMB-SERVER-52155715867.json").read_text())
        inventory=json.loads((ROOT/"docs/quality/SMB-NOTICE-INVENTORY-BC187.json").read_text())
        exact={r["coordinate"]:r["jar_sha256"] for r in records}
        if (proof["conclusion"]!="success" or not proof["effective_graph_resolved"] or
            server["conclusion"]!="success" or server["actual_smb_session"]!="passed" or
            proof["jar_sha256"]!=exact or server["jar_sha256"]!=exact or
            {a["coordinate"]:a["jar_sha256"] for a in inventory["artifacts"]}!=exact):
            raise ValueError("Missing exact BC 1.87 qualification")
        deadline=time.monotonic()+150
        for row in records:
            _,artifact,version=row["coordinate"].split(":")
            jar=libs/(artifact+"-"+version+".jar")
            raw=fetch(row["origin"]+".jar",jar,LIMIT,deadline)
            if (len(raw),sha(raw))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("SMB artifact drift")
            jar_hashes[row["coordinate"]]=sha(raw)
            jar_paths.append("candidate-libs/"+jar.name)
        expected={}
        for artifact in inventory["artifacts"]:
            for item in artifact["files"]:
                path=ROOT/item["source"]
                if not path.resolve().is_relative_to(ROOT/"docs/research/notices") or path.is_symlink():
                    raise ValueError("Notice source path")
                raw=path.read_bytes()
                blob=hashlib.sha1(("blob "+str(len(raw))+"\0").encode("ascii")+raw).hexdigest()
                if (not 0<len(raw)<=65536 or
                    ("git_blob" in item and blob!=item["git_blob"]) or
                    ("sha256" in item and sha(raw)!=item["sha256"]) or
                    ("git_blob" not in item and "sha256" not in item) or
                    not re.fullmatch(r"assets/third-party/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+",item["asset"]) or
                    item["asset"] in expected):
                    raise ValueError("Notice source identity")
                dest=app/"src/main"/item["asset"]
                dest.parent.mkdir(parents=True,exist_ok=True)
                if dest.exists(): raise ValueError("Unexpected asset collision")
                dest.write_bytes(raw)
                expected[item["asset"]]=raw
        if len(expected)!=8: raise ValueError("Notice count")
        # Exact license resources are retained byte-for-byte as assets. Strip
        # BC original JAR signature metadata from transformed APK only; the
        # original signed JAR is never modified. No broad resource exclusion.
        base=(original.replace(old_id,f'applicationId = "{PKG}"')+
            '\nconfigure<com.android.build.api.dsl.ApplicationExtension> {\n'
            '    packaging.resources.excludes.addAll(setOf("META-INF/LICENSE.txt", "META-INF/LICENSE.md", '
            '"META-INF/BCRSA204.RSA", "META-INF/BCRSA204.SF"))\n}\n'
            +'dependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
        # No additional Activity or permission. Retain the actual application
        # and bridge APIs in the R8 measurement so it cannot shrink away SMB
        # as an unreachable experiment. Preserve MBassador reflection targets.
        rules=app/"smb-measure.pro"
        rules.write_text("""-keep class com.decopa.filerion.** { *; }
-keep class net.engio.mbassy.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
# Preserve reflection-based close/logoff/tree-disconnect handlers.
-keepclassmembers class com.hierynomus.smbj.** {
    @net.engio.mbassy.listener.Handler <methods>;
}
# Keep the measured required classes; keepnames alone allows deletion.
-keep class com.hierynomus.smbj.SMBClient { *; }
-keep class com.hierynomus.security.bc.BCSecurityProvider { *; }
-keep class org.bouncycastle.crypto.digests.MD4Digest { *; }
-keep class org.bouncycastle.crypto.modes.GCMBlockCipher { *; }
# Measurement only: exact missing optional desktop GSS / expression language
# types from 52156851199. No wildcard or global warning suppression.
# SMBJ detects Android, and the candidate explicitly selects NTLMv2.
# Its three pinned event handlers have no EL condition or filters.
# These rules are NOT evidence of successful Android execution.
-dontwarn javax.el.BeanELResolver
-dontwarn javax.el.ELContext
-dontwarn javax.el.ELResolver
-dontwarn javax.el.ExpressionFactory
-dontwarn javax.el.FunctionMapper
-dontwarn javax.el.ValueExpression
-dontwarn javax.el.VariableMapper
-dontwarn org.ietf.jgss.GSSContext
-dontwarn org.ietf.jgss.GSSCredential
-dontwarn org.ietf.jgss.GSSException
-dontwarn org.ietf.jgss.GSSManager
-dontwarn org.ietf.jgss.GSSName
-dontwarn org.ietf.jgss.Oid
""")
        needed={"Lcom/decopa/filerion/core/SmbLoopbackTransport;",
                "Lcom/decopa/filerion/core/SmbEncryptedTransportCandidate;",
                "Lcom/decopa/filerion/core/SmbScopedDiskCandidate;",
                "Lcom/decopa/filerion/core/SmbReadScopeCandidate;",
                "Lcom/hierynomus/smbj/SMBClient;",
                "Lcom/hierynomus/security/bc/BCSecurityProvider;",
                "Lorg/bouncycastle/crypto/digests/MD4Digest;",
                "Lorg/bouncycastle/crypto/modes/GCMBlockCipher;"}
        if lan_ui: needed.update({"Lcom/decopa/filerion/core/SmbLanTransport;","Lcom/decopa/filerion/core/SmbNetworkApproval;","Lcom/decopa/filerion/SmbCandidateActivity;"})
        bt=sdk/"build-tools/36.0.0"
        def inspect(label):
            apks=list((app/"build/outputs/apk/debug").glob("*.apk"))
            if len(apks)!=1: raise ValueError("APK count")
            apk=apks[0]
            badging=run([str(bt/"aapt"),"dump","badging",str(apk)],capture_output=True,text=True,timeout=30).stdout
            permissions=[re.search(r"name='([^']+)'",line).group(1) for line in badging.splitlines()
                         if line.startswith("uses-permission")]
            if (f"package: name='{PKG}'" not in badging or "sdkVersion:'29'" not in badging or
                sorted(permissions)!=sorted(candidate_permissions)):
                raise ValueError("APK identity/permission drift")
            tree=run([str(bt/"aapt"),"dump","xmltree",str(apk),"AndroidManifest.xml"],capture_output=True,text=True,timeout=30).stdout
            if not re.search(r'android:usesCleartextTraffic(?:\([^)]*\))?=\(type 0x12\)0x0\b',tree):
                raise ValueError("Cleartext policy drift")
            if re.search(r'(?m)^\s*E: (provider|service|receiver|activity-alias)\b',tree):
                raise ValueError("Unexpected component")
            names=re.findall(r'(?m)^\s*A: android:name(?:\([^)]*\))?="(com\.decopa\.filerion\.[^"]+Activity)"',tree)
            activities=["MainActivity","ConnectActivity","PeerPairingActivity","PeerTransferActivity"]
            if lan_ui: activities.append("SmbCandidateActivity")
            if sorted(names)!=sorted("com.decopa.filerion."+n for n in activities):
                raise ValueError("Activity inventory drift")
            run([str(bt/"apksigner"),"verify",str(apk)],timeout=30)
            found=set(); definitions=0; dex_bytes=0
            with zipfile.ZipFile(apk) as archive:
                if len(set(archive.namelist()))!=len(archive.namelist()): raise ValueError("Duplicate APK entries")
                for name,data in expected.items():
                    if archive.read(name)!=data: raise ValueError("Packaged notice drift")
                dex_names=[n for n in archive.namelist() if re.fullmatch(r"classes[0-9]*\.dex",n)]
                if not 1<=len(dex_names)<=16: raise ValueError("DEX count")
                for name in dex_names:
                    dex=work/name; data=archive.read(name)
                    dex_bytes+=len(data); dex.write_bytes(data)
                    dump=work/"dexdump.txt"
                    with dump.open("w") as out:
                        run([str(bt/"dexdump"),"-f",str(dex)],stdout=out,timeout=90)
                    with dump.open(errors="replace") as stream:
                        for line in stream:
                            if "Class descriptor" in line:
                                definitions+=1
                                for descriptor in needed:
                                    if "'"+descriptor+"'" in line: found.add(descriptor)
                    dump.unlink(); dex.unlink()
            if found!=needed: raise ValueError("Expected retained definitions missing: "+str(sorted(needed-found)))
            if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
            result={"commit":os.environ["GITHUB_SHA"],"variant":label,"package":PKG,
                "jar_sha256":jar_hashes,"apk_bytes":apk.stat().st_size,"apk_sha256":sha(apk.read_bytes()),
                "dex_bytes":dex_bytes,"dex_definitions":definitions,"required_definitions":sorted(found),
                "permissions":len(permissions),"permission_names":permissions,"packaged_notices":len(expected),"debug_signature_verified":True,
                "android_runtime":"not_run","dependency_adoption":False,"distribution_clearance":False}
            print("SMB_ANDROID_PACKAGE_VARIANT "+json.dumps(result),flush=True)
            return result
        build.write_text(base)
        run(cmd+[":app:assembleDebug"],env=env)
        run(cmd+[":app:lintDebug"],env=env)
        unshrunk=inspect("lan_ui_unshrunk" if lan_ui else "unshrunk")
        if lan_ui:
            print("SMB_ANDROID_LAN_RESULT "+json.dumps({**unshrunk,"lint":"passed",
                "r8":"not_attempted","actual_lan_runtime":"not_run"}),flush=True)
            return
        # Same debug signing/manifest/resources; change only minification.
        shutil.rmtree(app/"build/outputs/apk/debug")
        build.write_text(base+'\nconfigure<com.android.build.api.dsl.ApplicationExtension> {\n'
            '    buildTypes.getByName("debug").apply {\n'
            '        isMinifyEnabled = true\n'
            '        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "smb-measure.pro")\n'
            '    }\n}\n')
        run(cmd+[":app:assembleDebug"],env=env)
        shrunk=inspect("r8")
        print("SMB_ANDROID_PACKAGE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "unshrunk_bytes":unshrunk["apk_bytes"],"r8_bytes":shrunk["apk_bytes"],
            "saved_bytes":unshrunk["apk_bytes"]-shrunk["apk_bytes"],
            "unshrunk_dex_bytes":unshrunk["dex_bytes"],"r8_dex_bytes":shrunk["dex_bytes"],
            "lint_unshrunk":"passed","permissions":0,"packaged_notices":8,
            "r8_runtime":"not_run","r8_optional_missing_class_rules":13,
            "r8_runtime_qualification_required":True,
            "dependency_adoption":False,"distribution_clearance":False}),flush=True)

if __name__=="__main__": main()
