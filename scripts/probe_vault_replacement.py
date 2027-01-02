#!/usr/bin/env python3
"""Qualify replacement graph, targeted Tink integration and one R8 diagnostic.
Private disposable build only; no upload, install, release or adoption.
"""
import json
import os
import shutil
import re
import zipfile
import struct
import collections
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from probe_toolchain import fetch as fetch_toolchain, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_candidate import fetch, sha, LIMIT, osv
from probe_connect_graph import validate, TASK
from probe_vault_notices import scan_source, scan_binary
from probe_smb_graph_license import read_notices
from probe_vault_streaming_fixture import EVIDENCE, EXPECTED

ROOT = Path(__file__).resolve().parents[1]
PROBES = ROOT / "docs/quality/probes"
PKG = "com.decopa.filerion.vaultcandidate"
AX0 = "androidx.annotation:annotation-jvm:1.8.2"
AX = "androidx.annotation:annotation-jvm:1.10.0"
TINK = "com.google.crypto.tink:tink-android:1.24.0"
AX_ORIGIN = "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.10.0/annotation-jvm-1.10.0"
PAIR = ROOT / "docs/quality/VAULT-CERTIFIED-KEYS-53282886900.json"
NEW = ROOT / "docs/quality/VAULT-ANDROIDX-REPLACEMENT-SIGNATURE-53285860669.json"
TEST = "com.decopa.filerion.core.TinkVaultBackupCandidateTest"


def run(cmd, **kwargs):
    return subprocess.run(cmd, check=True, stdin=subprocess.DEVNULL,
                          timeout=kwargs.pop("timeout", 420), **kwargs)


def zip_accounting(apk):
    """Account for every physical byte without extracting archive paths.
    Non-member gaps can include alignment, signing blocks, descriptors or
    stale bytes; the gap measurement alone does not identify their origin."""
    total = apk.stat().st_size
    if not 0 < total <= 128 * 1024 * 1024:
        raise ValueError("APK size bound")
    raw = apk.read_bytes()
    if len(raw) != total:
        raise ValueError("APK changed")
    with zipfile.ZipFile(apk) as archive:
        members = archive.infolist()
        names = [m.filename for m in members]
        if not 0 < len(members) <= 10000 or len(set(names)) != len(names):
            raise ValueError("ZIP member inventory")
        central = archive.start_dir
        if not 0 < central < total:
            raise ValueError("Central directory offset")
        ordered = sorted(members, key=lambda m:m.header_offset)
        prev = 0
        gaps = []
        headers = 0
        payload = 0
        groups = collections.Counter()
        details = []
        for m in ordered:
            pos = m.header_offset
            if not prev <= pos <= central - 30:
                raise ValueError("Overlapping or invalid ZIP member")
            if pos > prev:
                gaps.append({"offset":prev,"bytes":pos-prev})
            if raw[pos:pos+4] != b"PK\x03\x04":
                raise ValueError("Local header signature")
            name_len, extra_len = struct.unpack_from("<HH",raw,pos+26)
            header = 30 + name_len + extra_len
            end = pos + header + m.compress_size
            if end > central or m.compress_size < 0:
                raise ValueError("ZIP data range")
            headers += header
            payload += m.compress_size
            name = m.filename
            if re.fullmatch(r"classes(?:[2-9][0-9]*|1[0-9]+)?\.dex", name):
                group = "dex"
            elif name.startswith("res/") or name == "resources.arsc":
                group = "resources"
            elif name.startswith("assets/"):
                group = "assets"
            elif name.startswith("lib/"):
                group = "native"
            elif name.startswith("META-INF/"):
                group = "meta_inf"
            else:
                group = "other"
            groups[group] += m.compress_size
            details.append({"name":name,"compressed_bytes":m.compress_size,
                            "uncompressed_bytes":m.file_size,"method":m.compress_type,
                            "local_offset":pos,"local_header_bytes":header})
            prev = end
        if prev < central:
            gaps.append({"offset":prev,"bytes":central-prev})
        gap_bytes = sum(g["bytes"] for g in gaps)
        tail = total-central
        if payload+headers+gap_bytes+tail != total or sum(groups.values()) != payload:
            raise ValueError("ZIP byte accounting mismatch")
        return {"total_bytes":total,"member_payload_bytes":payload,
                "local_header_bytes":headers,"inter_member_gap_bytes":gap_bytes,
                "central_directory_and_tail_bytes":tail,"central_offset":central,
                "payload_by_group":dict(sorted(groups.items())),
                "largest_gaps":sorted(gaps,key=lambda g:g["bytes"],reverse=True)[:12],
                "members":details,
                "nested_archives":[m.filename for m in members if m.filename.endswith((".jar",".zip",".aar",".apk"))]}


def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence = json.loads(EVIDENCE.read_text())
    rows = evidence["records"]
    if (evidence["conclusion"] != "success" or evidence["commit"] != "3996cd59ebc56ab7d3c32dbb80fe6e8d88c4ea73"
        or len(rows) != len(EXPECTED) or {r["coordinate"] for r in rows} != EXPECTED
        or evidence["matched_coordinates"] != 0):
        raise ValueError("Missing exact graph evidence")
    pairs = json.loads(PAIR.read_text())
    new = json.loads(NEW.read_text())
    if (pairs["run_id"] != 53282886900 or pairs["verified_binary_and_source_pairs"] != 4 or
        new["run_id"] != 53285860669 or new["scoped_key_guard_fixtures"] != 9 or
        not new["candidate"]["both_signatures_verified"] or new["candidate"]["coordinate"] != AX):
        raise ValueError("Exact signature receipt mismatch")
    prior = {r["coordinate"]: r for r in rows}
    signed = {r["coordinate"]: r for r in pairs["artifacts"] if r["both_signatures_verified"]}
    if set(signed) != set(prior) - {AX0}:
        raise ValueError("Prior signature scope")
    for coordinate, item in signed.items():
        r = prior[coordinate]
        if ([(o["artifact"],o["artifact_sha256"]) for o in item["observations"]] !=
            [(".jar",r["sha256"]),("-sources.jar",r["source_archive"]["sha256"])] or
            not all(o["signature_verified"] and o["strong_hash"] for o in item["observations"])):
            raise ValueError("Prior signed artifact drift")
    obs = {o["artifact"]:o for o in new["candidate"]["observations"]}
    if set(obs) != {".jar","-sources.jar"} or not all(
        o["signature_verified"] and o["signer_currently_valid"] for o in obs.values()):
        raise ValueError("Replacement signature scope")
    binary, source = obs[".jar"], obs["-sources.jar"]
    rows = [r for r in rows if r["coordinate"] != AX0] + [
        {"coordinate":AX,"name":"annotation-jvm-1.10.0.jar","bytes":binary["bytes"],
         "sha256":binary["artifact_sha256"],"origin":AX_ORIGIN,"packaging":"jar",
         "source_archive":{"sha256":source["artifact_sha256"],"bytes":source["bytes"]}}]
    previous = next(g for g in evidence["graphs"] if g["scope"] == "candidate")
    expected = {a["coordinate"]:(a["bytes"],a["sha256"]) for a in previous["artifacts"]}
    del expected[AX0]
    expected[AX] = (binary["bytes"],binary["artifact_sha256"])
    nodes = (set(previous["nodes"])-{AX0})|{AX}
    connect = json.loads((ROOT/"docs/quality/CONNECT-GRAPH-52050386951.json").read_text())
    matching = [a for g in connect["graphs"] for a in g["artifacts"] if a["coordinate"]==AX]
    if not matching or any((a["bytes"],a["sha256"])!=expected[AX] for a in matching):
        raise ValueError("Independent replacement artifact mismatch")
    profile = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Toolchain drift")
    sdk = Path(os.environ["ANDROID_HOME"])
    android_jar = sdk / "platforms/android-37.0/android.jar"
    if properties(android_jar.parent / "source.properties").get("Pkg.Revision") != "2":
        raise ValueError("SDK revision drift")
    verify_sha(android_jar, profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-vault-adapter-") as tmp:
        work = Path(tmp)
        proj = work / "project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name, proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        app = proj/"app"
        libs = app/"candidate-libs"
        libs.mkdir()
        manifest = ET.parse(app/"src/main/AndroidManifest.xml").getroot()
        if any(x.tag.startswith("uses-permission") for x in manifest):
            raise ValueError("Baseline permission drift")
        jar_paths = []
        local = {}
        hashes = {}
        deadline = time.monotonic()+180
        for i, row in enumerate(rows):
            if row["packaging"] != "jar":
                raise ValueError("Unexpected artifact type")
            path = libs/(str(i)+".jar")
            raw = fetch(row["origin"]+".jar",path,LIMIT,deadline)
            if (len(raw),sha(raw)) != (row["bytes"],row["sha256"]):
                raise ValueError("Artifact identity mismatch")
            hashes[row["coordinate"]] = sha(raw)
            local[row["coordinate"]] = path
            jar_paths.append("candidate-libs/"+path.name)
        src = app/"src/main/java/com/decopa/filerion/core"
        shutil.copy2(PROBES/"TinkVaultObjectCipherCandidate.kt",src/"TinkVaultObjectCipherCandidate.kt")
        build = app/"build.gradle.kts"
        original = build.read_text()
        old_id = 'applicationId = "com.decopa.filerion"'
        if original.count(old_id) != 1:
            raise ValueError("Application ID drift")
        build.write_text(original.replace(old_id,'applicationId = "com.decopa.filerion.vaultcandidate"')+
            '\ndependencies { add("implementation", files('+', '.join(json.dumps(p) for p in jar_paths)+')) }\n')
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch_toolchain("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        run(["unzip","-q",str(dist),"-d",str(work)],timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--console=plain",
               "--stacktrace","--project-dir",str(proj),"--no-configuration-cache","--no-build-cache"]
        candidate_build = build.read_text()
        # Resolve actual Maven selection before executing the exact local JAR set.
        build.write_text(original+'\ndependencies { add("implementation", "'+TINK+'")\n'+
            'constraints { add("implementation", "'+AX+'") { version { strictly("1.10.0") } } } }\n'+TASK.read_text())
        try:
            output=run(cmd+[":app:connectGraphProbe"],env=env,capture_output=True,text=True,timeout=300).stdout
        except subprocess.CalledProcessError as failure:
            print((failure.stdout or "")[-16000:],(failure.stderr or "")[-16000:],flush=True)
            raise
        lines=[l for l in output.splitlines() if l.startswith("CONNECT_GRAPH ")]
        if len(lines)!=1:
            raise ValueError("Graph result missing")
        graph=validate(json.loads(lines[0].split(" ",1)[1]))
        actual={a["coordinate"]:(a["bytes"],a["sha256"]) for a in graph["artifacts"]}
        if actual!=expected or set(graph["nodes"])!=nodes or len(graph["artifacts"])!=len(expected):
            print("VAULT_REPLACEMENT_GRAPH_MISMATCH "+json.dumps(graph),flush=True)
            raise ValueError("Unexpected selected graph")
        if not any(e["from"]==TINK and e["to"]==AX for e in graph["edges"]):
            raise ValueError("Missing transitive replacement")
        print("VAULT_REPLACEMENT_GRAPH "+json.dumps(graph),flush=True)
        advisory=osv([tuple(AX.split(":"))],time.monotonic()+60)
        if len(advisory)!=1 or advisory[0]["advisories"]:
            raise ValueError("Replacement advisory unresolved")
        print("VAULT_REPLACEMENT_ADVISORY "+json.dumps(advisory),flush=True)
        source_path=work/"annotation-sources.jar"
        raw=fetch(AX_ORIGIN+"-sources.jar",source_path,LIMIT,time.monotonic()+60)
        if (len(raw),sha(raw))!=(source["bytes"],source["artifact_sha256"]):
            raise ValueError("Replacement source identity")
        source_scan=scan_source(source_path)
        binary_scan=scan_binary(local[AX])
        notices=read_notices(local[AX],False)+read_notices(source_path,True)
        print("VAULT_REPLACEMENT_NOTICE "+json.dumps({"coordinate":AX,"source":source_scan,
            "binary":binary_scan,"notices":notices}),flush=True)
        if not notices or source_scan["unclassified_leading_headers"] or binary_scan["nested_archives"] or binary_scan["native_members"]:
            raise ValueError("Replacement notice/member residual")
        build.write_text(candidate_build)
        tests=app/"src/test/java/com/decopa/filerion/core"
        shutil.copy2(PROBES/"TinkVaultBackupCandidateTest.kt",tests/"TinkVaultBackupCandidateTest.kt")
        run(cmd+[":app:testDebugUnitTest","--tests",TEST],env=env)
        reports=list((app/"build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
        if len(reports)!=1:
            raise ValueError("Integration report inventory")
        report=ET.parse(reports[0]).getroot()
        result={k:int(report.attrib.get(k,"0")) for k in ("tests","failures","errors","skipped")}
        if report.attrib.get("name")!=TEST or result!={"tests":3,"failures":0,"errors":0,"skipped":0}:
            raise ValueError("Integration result")
        print("VAULT_REPLACEMENT_INTEGRATION "+json.dumps(result),flush=True)
        # Keep the same deliberately reachable Vault integration boundary in
        # both candidate variants. No obfuscation: this is diagnostic class
        # retention, not a claim about the final release configuration.
        rules = app/"vault-probe.pro"
        rules.write_text("""
-dontobfuscate
-keep class com.decopa.filerion.core.TinkVaultObjectCipherCandidate { *; }
-keep class com.decopa.filerion.core.TinkVaultObjectCipherCandidate$* { *; }
-keep class com.decopa.filerion.core.VaultObjectStore { *; }
""")
        notice_assets = app/"src/main/assets/vault-candidate-notices"
        notice_assets.mkdir(parents=True)
        notice_dir = ROOT/"docs/research/notices/vault"
        notice_hashes = {}
        for name in ("APACHE-2.0.txt","PROTOBUF-BSD-3-CLAUSE.txt",
                     "JSR305-CC-BY-2.5-ATTRIBUTION-LEAD.txt"):
            raw = (notice_dir/name).read_bytes()
            if not 0 < len(raw) <= 65536:
                raise ValueError("Notice lead bound")
            (notice_assets/name).write_bytes(raw)
            notice_hashes["assets/vault-candidate-notices/"+name] = sha(raw)

        def asset(name,raw):
            if not 0<len(raw)<=1024*1024 or (notice_assets/name).exists():
                raise ValueError("Notice asset bound")
            (notice_assets/name).write_bytes(raw)
            notice_hashes["assets/vault-candidate-notices/"+name]=sha(raw)
        asset("JSR305-HISTORICAL-RI-BSD-LICENSE.txt",
            (ROOT/"docs/research/JSR305-HISTORICAL-RI-BSD-LICENSE.txt").read_bytes())
        asset("HISTORICAL-CANDIDATE-HEADERS.md",
            (ROOT/"docs/quality/VAULT-CANDIDATE-NOTICE-HEADERS.md").read_bytes())
        for i,n in enumerate(notices):
            asset("ANDROIDX-1.10.0-NOTICE-"+str(i)+".txt",n["text"].encode("utf-8"))
        asset("ANDROIDX-1.10.0-SOURCE-HEADERS.json",json.dumps(source_scan,indent=2).encode("utf-8"))
        source_manifest={"status":"candidate_only_not_release","artifact_source_acquisition":[
            {"coordinate":r["coordinate"],"binary_url":r["origin"]+".jar","binary_sha256":r["sha256"],
             "source_url":r["origin"]+"-sources.jar","source_sha256":r["source_archive"]["sha256"]}
            for r in rows],
            "tink_upstream_commit":"e0367100a393d8d08bdd9a24a3c33d9d3fa1001b",
            "protobuf_upstream_commit":"6e1998413a5bca7c058b85999667893f167434bc",
            "jsr305":"Historical BSD evidence plus exact four CC-BY-2.5 headers; POM Apache-2.0. No candidate JAR/source redistribution. Attribution https://creativecommons.org/licenses/by/2.5/legalcode.",
            "historical_headers":"Includes previous AndroidX 1.8.2 as historical evidence; exact 1.10.0 source headers and notices separate.",
            "corresponding_source_clearance":False}
        asset("SOURCE-MANIFEST.json",json.dumps(source_manifest,indent=2).encode("utf-8"))

        def package(label, minified):
            build.write_text(candidate_build+(
                '\nconfigure<com.android.build.api.dsl.ApplicationExtension> {\n'
                '    buildTypes.getByName("debug") {\n'
                '        isMinifyEnabled = true\n'
                '        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "vault-probe.pro")\n'
                '    }\n}\n' if minified else ""))
            # Avoid AGP incremental package reuse between configurations.
            # Gradle dependency caches are shared, but build outputs are not.
            for directory in (app/"build",proj/".gradle"):
                if directory.exists():
                    shutil.rmtree(directory)
            run(cmd+[":app:assembleDebug"],env=env,timeout=420)
            apks = list((app/"build/outputs/apk/debug").glob("*.apk"))
            if len(apks)!=1:
                raise ValueError("Unexpected APK inventory")
            apk=work/(label+".apk")
            if apk.exists():
                raise ValueError("Snapshot already exists")
            shutil.copy2(apks[0],apk)
            accounting=zip_accounting(apk)
            original_hash=sha(apk.read_bytes())
            tools=sdk/"build-tools/36.0.0"
            badging=run([str(tools/"aapt"),"dump","badging",str(apk)],
                         capture_output=True,text=True,timeout=30).stdout
            if not badging.startswith("package: name='"+PKG+"'") or any(
                    line.startswith("uses-permission") for line in badging.splitlines()):
                raise ValueError("Package identity or permission drift")
            run([str(tools/"apksigner"),"verify",str(apk)],timeout=30)
            class_names=set()
            dex_bytes=0
            dex_compressed=0
            jsr_dex_descriptors=0
            with zipfile.ZipFile(apk) as archive:
                jsr_resources=[m.filename for m in archive.infolist() if "jsr305" in m.filename.lower()
                    and not m.filename.startswith("assets/vault-candidate-notices/")]
                dex=[m for m in archive.infolist() if re.fullmatch(r"classes(?:[2-9][0-9]*|1[0-9]+)?\.dex",m.filename)]
                if not dex or len(dex)>16:
                    raise ValueError("DEX inventory")
                for member in dex:
                    if not 0<member.file_size<=64*1024*1024:
                        raise ValueError("DEX bound")
                    dex_bytes+=member.file_size
                    dex_compressed+=member.compress_size
                    dex_path=work/member.filename
                    dex_raw=archive.read(member)
                    jsr_dex_descriptors+=dex_raw.count(b"Ljavax/annotation/")
                    dex_path.write_bytes(dex_raw)
                    dump=work/"dexdump.txt"
                    with dump.open("wb") as out:
                        run([str(tools/"dexdump"),str(dex_path)],stdout=out,timeout=60)
                    with dump.open(encoding="utf-8",errors="replace") as inp:
                        for line in inp:
                            match=re.match(r"\s*Class descriptor\s*:\s*'L([^']+);'",line)
                            if match:
                                name=match.group(1)
                                if name in class_names:
                                    raise ValueError("Duplicate class definition")
                                class_names.add(name)
                    dex_path.unlink()
                    dump.unlink()
                for name,expected in notice_hashes.items():
                    if sha(archive.read(name))!=expected:
                        raise ValueError("Packaged notice lead drift")
            required={"com/decopa/filerion/core/TinkVaultObjectCipherCandidate",
                      "com/decopa/filerion/core/VaultObjectStore",
                      "com/google/crypto/tink/streamingaead/AesGcmHkdfStreamingKey"}
            if not required.issubset(class_names):
                raise ValueError("Required Vault roots removed or inventory invalid")
            prefixes={"tink":"com/google/crypto/tink/","protobuf":"com/google/crypto/tink/shaded/protobuf/",
                      "gson":"com/google/gson/","jsr305":"javax/annotation/",
                      "androidx_annotation":"androidx/annotation/","errorprone":"com/google/errorprone/annotations/"}
            counts={k:sum(n.startswith(v) for n in class_names) for k,v in prefixes.items()}
            cc_classes=sorted(n for n in class_names if n.startswith("javax/annotation/concurrent/"))
            mapping=app/"build/outputs/mapping/debug/mapping.txt"
            if not minified or not mapping.is_file() or not 0<mapping.stat().st_size<=32*1024*1024:
                raise ValueError("R8 mapping evidence missing")
            jsr_mapping=sum("javax.annotation." in line for line in mapping.read_text().splitlines())
            if sha(apk.read_bytes()) != original_hash or accounting["payload_by_group"].get("dex") != dex_compressed:
                raise ValueError("APK snapshot or DEX accounting drift")
            print("VAULT_PACKAGE_ACCOUNTING "+json.dumps({"variant":label,"apk_sha256":original_hash,
                  **accounting}),flush=True)
            item={"variant":label,"apk_bytes":accounting["total_bytes"],"apk_sha256":original_hash,
                  "dex_bytes":dex_bytes,"dex_compressed_bytes":dex_compressed,
                  "defined_classes":len(class_names),"candidate_class_counts":counts,
                  "jsr305_concurrent_classes":cc_classes,"notice_lead_sha256":notice_hashes,
                  "jsr305_mapping_mentions":jsr_mapping,"jsr305_dex_descriptor_mentions":jsr_dex_descriptors,
                  "jsr305_named_resources":jsr_resources,"r8_mapping_sha256":sha(mapping.read_bytes()),
                  "permissions":0,"debug_signature_verified":True,
                  "minified":minified,"obfuscation":False,
                  "zip_accounting":{k:v for k,v in accounting.items() if k!="members"}}
            print("VAULT_PACKAGE_VARIANT "+json.dumps(item),flush=True)
            return item

        shrunk=package("r8_diagnostic",True)
        if license_fingerprint(sdk)!=before:
            raise ValueError("SDK license state changed")
        print("VAULT_REPLACEMENT_RESULT "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"jar_sha256":hashes,
            "graph_exact":True,"integration":result,"variant":shrunk,
            "distribution":"not_authorized","android_runtime":"not_run","release":"not_run",
            "license_clearance":False,"dependency_adoption":False}),flush=True)


if __name__ == "__main__":
    main()
