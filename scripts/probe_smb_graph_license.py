#!/usr/bin/env python3
"""Resolve SMB Android runtime graph and observe exact notices without APK or execution."""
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
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_connect_candidate import osv, fetch as fetch_candidate, sha, CENTRAL, LIMIT, META, NS
from probe_connect_graph import validate, COORD, TASK

ROOT=Path(__file__).resolve().parents[1]
EXPECTED={"com.hierynomus:smbj:0.15.0","org.slf4j:slf4j-api:2.0.18",
    "org.bouncycastle:bcprov-jdk18on:1.85.2","net.engio:mbassador:1.3.2",
    "com.hierynomus:asn-one:0.6.0"}
NOTICE=re.compile(r"(?:license|licence|notice|copying|copyright|license_header)(?:\\.(?:txt|md))?",re.I)

def read_notices(path,source):
    result=[]
    with zipfile.ZipFile(path) as z:
        members=z.infolist()
        if not 1<=len(members)<=50000 or len({m.filename for m in members})!=len(members):
            raise ValueError("Archive inventory")
        for m in members:
            if m.is_dir() or not NOTICE.fullmatch(m.filename.rsplit("/",1)[-1]): continue
            if len(result)>=16 or not 0<m.file_size<=65536: raise ValueError("Notice bound")
            raw=z.read(m)
            if len(raw)!=m.file_size: raise ValueError("Notice length")
            text=raw.decode("utf-8",errors="strict")
            if any(ord(c)<32 and c not in "\t\r\n" for c in text): raise ValueError("Notice encoding")
            result.append({"member":m.filename,"bytes":len(raw),"sha256":sha(raw),
                           "text":text,"source_archive":source})
    return result

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),os.environ.get("RUNNER_ENVIRONMENT")) != (
            "decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    root=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    deps=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())
    rows=[r for r in root["records"] if r["coordinate"]=="com.hierynomus:smbj:0.15.0"]+deps["records"]
    known={r["coordinate"]:r for r in rows}
    if root["conclusion"]!="success" or deps["conclusion"]!="success" or len(rows)!=5 or set(known)!=EXPECTED:
        raise ValueError("Unexpected exact SMB inventory")
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"],p["gradle"],p["agp"],p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected toolchain")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    verify_sha(jar,profile["observed_sdk_smoke"]["android_jar_sha256_observed"])
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-smb-graph-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name,proj/name)
        shutil.copytree(ROOT/"app",proj/"app",ignore=shutil.ignore_patterns("build",".gradle"))
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist = work/"gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip",dist,250_000_000,180)
        verify_sha(dist,p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd = [str(work/"gradle-9.5.1/bin/gradle"),"--no-daemon","--no-configuration-cache",
               "--console=plain","--project-dir",str(proj),":app:connectGraphProbe"]
        build = proj/"app/build.gradle.kts"
        original = build.read_text()
        task = TASK.read_text()
        def resolve(label,addition):
            build.write_text(original+"\n"+addition+"\n"+task)
            proc = subprocess.run(cmd,env=env,stdin=subprocess.DEVNULL,capture_output=True,text=True,timeout=300)
            if proc.returncode:
                print(proc.stdout[-12000:],proc.stderr[-12000:],flush=True)
                raise ValueError("Resolution failed: "+label)
            lines = [line for line in proc.stdout.splitlines() if line.startswith("CONNECT_GRAPH ")]
            if len(lines)!=1:
                raise ValueError("Missing graph result")
            data = validate(json.loads(lines[0].split(" ",1)[1]))
            print("SMB_RESOLVED_GRAPH "+json.dumps({"scope":label,**data}),flush=True)
            return data
        baseline = resolve("baseline","")
        candidate = resolve("candidate",'dependencies { add("implementation", "com.hierynomus:smbj:0.15.0") }')
        old={x["coordinate"]:x for x in baseline["artifacts"]}
        new={x["coordinate"]:x for x in candidate["artifacts"]}
        if len(old)!=len(baseline["artifacts"]) or len(new)!=len(candidate["artifacts"]):
            raise ValueError("Ambiguous artifact inventory")
        if any(new.get(k)!=v for k,v in old.items()):
            raise ValueError("Baseline artifact changed")
        added=set(new)-set(old)
        if added!=EXPECTED or set(candidate["nodes"])-set(baseline["nodes"])!=EXPECTED:
            raise ValueError("Unexpected resolved SMB graph")
        for coord,row in known.items():
            if (new[coord]["sha256"],new[coord]["bytes"])!=(row["jar_sha256"],row["jar_bytes"]):
                raise ValueError("Resolved artifact drift")
        conflict=[edge for edge in candidate["edges"] if edge["from"]=="com.hierynomus:asn-one:0.6.0"
                  and edge["requested"]=="org.slf4j:slf4j-api:1.7.13"]
        if len(conflict)!=1 or conflict[0]["to"]!="org.slf4j:slf4j-api:2.0.18":
            raise ValueError("Unexpected SLF4J selection")
        notices=[]
        deadline=time.monotonic()+150
        for coord,row in sorted(known.items()):
            group,artifact,version=coord.split(":")
            cache=work/"gradle-home/caches/modules-2/files-2.1"/group/artifact/version
            matches=list(cache.glob("*/"+new[coord]["name"]))
            if len(matches)!=1 or sha(matches[0].read_bytes())!=row["jar_sha256"]:
                raise ValueError("Missing verified Gradle JAR")
            entries=read_notices(matches[0],False)
            source=None
            if not entries:
                try:
                    path=work/(artifact+"-sources.jar")
                    raw=fetch_candidate(row["origin"]+"-sources.jar",path,LIMIT,deadline)
                    source={"sha256":sha(raw),"bytes":len(raw),"origin":row["origin"]+"-sources.jar"}
                    entries=read_notices(path,True)
                except (ValueError,OSError,zipfile.BadZipFile,UnicodeError) as failure:
                    source={"status":"unavailable_or_invalid","reason":str(failure)[:160]}
            item={"coordinate":coord,"notices":entries,"source_archive":source,
                  "license_clearance":False}
            notices.append(item)
            print("SMB_LICENSE_OBSERVATION "+json.dumps(item,ensure_ascii=True),flush=True)
        # SLF4J inherits license/metadata from its published parent.
        parent=fetch_candidate(CENTRAL+"/org/slf4j/slf4j-parent/2.0.18/slf4j-parent-2.0.18.pom",
            work/"slf4j-parent.pom",META,deadline)
        if b"<!DOCTYPE" in parent.upper() or b"<!ENTITY" in parent.upper() or b"\x00" in parent:
            raise ValueError("Parent POM declaration")
        model=ET.fromstring(parent)
        if tuple(model.findtext(NS+x) for x in ("groupId","artifactId","version"))!=("org.slf4j","slf4j-parent","2.0.18"):
            raise ValueError("Parent identity")
        print("SMB_PARENT_POM "+json.dumps({"coordinate":"org.slf4j:slf4j-parent:2.0.18",
            "sha256":sha(parent),"licenses":[{k:n.findtext(NS+k) for k in ("name","url")}
            for n in model.findall(NS+"licenses/"+NS+"license")]}),flush=True)
        coords = sorted({c for c in candidate["nodes"] if COORD.fullmatch(c)} |
                        {a["coordinate"] for a in candidate["artifacts"]})
        if len(coords)>64:
            raise ValueError("Advisory query bound")
        advisory = osv([tuple(c.split(":")) for c in coords],time.monotonic()+60)
        print("SMB_GRAPH_ADVISORY "+json.dumps(advisory),flush=True)
    if license_fingerprint(sdk)!=before:
        raise ValueError("SDK license state changed")
    print("SMB_GRAPH_LICENSE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
        "baseline_artifacts":len(old),"candidate_artifacts":len(new),
        "matched_exact_smb_artifacts":len(added),"slf4j_selected":"2.0.18",
        "license_text_observations":sum(bool(n["notices"]) for n in notices),
        "osv_queries":len(advisory),"matched_coordinates":sum(bool(x["advisories"]) for x in advisory),
        "effective_graph_resolved":True,"publisher_trust_verified":False,"license_clearance":False,
        "candidate_executed":False,"dependency_adoption":False}),flush=True)
    if any(x["advisories"] for x in advisory): raise ValueError("Advisory review required")

if __name__ == "__main__": main()
