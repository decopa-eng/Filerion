#!/usr/bin/env python3
"""DEP-011 exact source and publisher observations; no upstream execution/adoption."""
import io
import json
import os
import re
import subprocess
import tempfile
import time
import zipfile
from pathlib import Path
from probe_connect_candidate import fetch, sha
from probe_vault_publisher import gpg, verify

ROOT=Path(__file__).resolve().parents[1]
COORD="com.github.mwiede:jsch:2.28.9"
TAG="jsch-2.28.9"
TAG_OBJECT="e5b2909f4078ef9d03ce63b623ac1412494c7629"
SOURCE="1f1070c5fa44503d6a127be0191e022804a5e9d1"
TREE="f0c0b6d70bbad12087c8434ac204461ebb65ed8e"
SIGNER="D4D4DEC73685B1A135E45E5C47933D17F199636B"
JAR="c474d2eaebc8b7d9ff019d9bec37ede5d8d9a102ceae5fcec39b79cee0402c98"
POM="f1e21f184bad33aad425b1467d025db8637cc3c74596fc339514471b04c85dcb"
NOTICES={"LICENSE.txt","LICENSE.JZlib.txt","LICENSE.jBCrypt.txt"}

def emit(name,value):
    print(name+" "+json.dumps(value,sort_keys=True),flush=True)

def public_fetch(url,path):
    # These are fixed public locations; no redirects, credentials or TOFU.
    if url not in ("https://github.com/mwiede.gpg",
                    "https://keys.openpgp.org/vks/v1/by-fingerprint/"+SIGNER):
        raise ValueError("Key origin")
    p=subprocess.run(["curl","--disable","--noproxy","*","--fail","--silent",
        "--show-error","--proto","=https","--connect-timeout","10","--max-time","20",
        "--max-filesize","262144","--output",str(path),"--write-out","%{http_code}",url],
        capture_output=True,text=True,timeout=25)
    return p.returncode==0 and p.stdout.strip()=="200" and path.is_file() and 0<path.stat().st_size<=262144

def members(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        info=[i for i in z.infolist() if not i.is_dir()]
        if len(info)>4000 or sum(i.file_size for i in info)>40_000_000:
            raise ValueError("Archive budget")
        names=[i.filename for i in info]
        if len(names)!=len(set(names)) or any(n.startswith("/") or "\\" in n or
            any(p in ("",".","..") for p in n.split("/")) for n in names):
            raise ValueError("Archive names")
        return {i.filename:z.read(i) for i in info}

def java_path(name):
    # Compare class/source names, not bytecode equivalence; retain MR variants.
    if name.startswith("META-INF/versions/"):
        name=name.split("/",3)[3]
    return name.split("$",1)[0].removesuffix(".class")+".java"

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    passive=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    row=next(r for r in passive["records"] if r["coordinate"]==COORD)
    if row["jar_sha256"]!=JAR or row["pom_sha256"]!=POM:
        raise ValueError("Exact prior input drift")
    deadline=time.monotonic()+300
    with tempfile.TemporaryDirectory(prefix="filerion-jsch-origin-") as tmp:
        w=Path(tmp); artifacts={}
        for suffix,limit in ((".jar",2_000_000),(".pom",200_000),("-sources.jar",3_000_000)):
            path=w/("jsch"+suffix)
            raw=fetch(row["origin"]+suffix,path,limit,deadline)
            artifacts[suffix]=(path,raw)
        if sha(artifacts[".jar"][1])!=JAR or sha(artifacts[".pom"][1])!=POM:
            raise ValueError("Pinned artifact drift")
        binary=members(artifacts[".jar"][1]); sources=members(artifacts["-sources.jar"][1])
        repo=w/"upstream"; repo.mkdir()
        env={**os.environ,"GIT_CONFIG_NOSYSTEM":"1","GIT_CONFIG_GLOBAL":"/dev/null",
             "GIT_TERMINAL_PROMPT":"0","GIT_LFS_SKIP_SMUDGE":"1"}
        def git(*args):
            return subprocess.check_output(["git","-c","credential.helper=",
                "-c","core.hooksPath=/dev/null",*args],cwd=repo,env=env,timeout=45)
        git("init","-q")
        git("fetch","--no-tags","--depth=1","https://github.com/mwiede/jsch.git",
            "refs/tags/"+TAG+":refs/tags/"+TAG)
        if git("rev-parse","refs/tags/"+TAG).decode().strip()!=TAG_OBJECT or \
            git("rev-parse",TAG+"^{commit}").decode().strip()!=SOURCE or \
            git("rev-parse",SOURCE+"^{tree}").decode().strip()!=TREE:
            raise ValueError("Official tag/tree drift")
        upstream=members(git("archive","--format=zip",SOURCE))
        by_suffix={}
        for path,data in upstream.items():
            if path.startswith("src/main/") and path.endswith(".java"):
                suffix=path[path.index("/",9)+1:]
                by_suffix.setdefault(suffix,[]).append((path,data))
        mapping={"exact":[],"normalized_line_endings":[],"unmatched":[]}
        for name,data in sorted(sources.items()):
            if not name.endswith(".java"): continue
            suffix=name.split("/",3)[3] if name.startswith("META-INF/versions/") else name
            candidates=by_suffix.get(suffix,[])
            matches=[p for p,b in candidates if b==data]
            normalized=[p for p,b in candidates if b.replace(b"\r\n",b"\n")==data.replace(b"\r\n",b"\n")]
            if matches: mapping["exact"].append({"member":name,"paths":matches})
            elif normalized: mapping["normalized_line_endings"].append({"member":name,"paths":normalized})
            else: mapping["unmatched"].append({"member":name,"candidate_paths":[p for p,_ in candidates]})
        java_names={n.split("/",3)[3] if n.startswith("META-INF/versions/") else n
                    for n in sources if n.endswith(".java")}
        missing=sorted(n for n in binary if n.endswith(".class") and java_path(n) not in java_names)
        notices=[]
        for name in sorted(NOTICES):
            blob=binary["META-INF/"+name]
            retained=(ROOT/"docs/research/notices/jsch-2.28.9"/name).read_bytes()
            if blob!=retained: raise ValueError("Retained binary notice drift")
            source_matches=[n for n in (name,"META-INF/"+name) if sources.get(n)==blob]
            notices.append({"name":name,"sha256":sha(blob),"source_matches":source_matches,
                            "upstream_exact":upstream.get(name)==blob})
        emit("JSCH_SOURCE",{"commit":os.environ["GITHUB_SHA"],"source_commit":SOURCE,"tag_object":TAG_OBJECT,
            "tree":TREE,"sources_sha256":sha(artifacts["-sources.jar"][1]),
            "source_mapping":mapping,"class_members_without_named_source":missing,"notices":notices,
            "binary_equivalence":False,"per_file_license_clearance":False})
        # Account-published key and keyserver fingerprint lookup are different
        # leads. Neither an unknown commit key nor a keyserver is self-authenticating.
        signatures={}
        for suffix,(path,raw) in artifacts.items():
            sig=w/("jsch"+suffix+".asc")
            try:
                signatures[suffix]=fetch(row["origin"]+suffix+".asc",sig,32768,deadline)
            except Exception:
                signatures[suffix]=None
        results=[]
        for label,url in (("upstream_account","https://github.com/mwiede.gpg"),
                          ("fingerprint_lookup","https://keys.openpgp.org/vks/v1/by-fingerprint/"+SIGNER)):
            key=w/(label+".asc"); home=w/label; home.mkdir(mode=0o700)
            if not public_fetch(url,key):
                results.append({"lead":label,"retrieved":False}); continue
            imported=gpg(home,["--import",str(key)])
            listed=gpg(home,["--with-colons","--fingerprint","--fingerprint","--list-keys"])
            parent=None; primary=None; kind=None
            for line in listed.stdout.splitlines():
                fields=line.split(":")
                if fields[0] in ("pub","sub"): kind=fields[0]
                elif fields[0]=="fpr" and kind and len(fields)>9:
                    if kind=="pub": parent=fields[9]
                    if fields[9]==SIGNER: primary=parent
                    kind=None
            checks={}
            if imported.returncode==0 and listed.returncode==0 and primary:
                for suffix,(path,raw) in artifacts.items():
                    checks[suffix]=verify(home,w/("jsch"+suffix+".asc"),path,SIGNER,primary) \
                        if signatures[suffix] is not None else {"signature_verified":False,"missing":True}
            results.append({"lead":label,"retrieved":True,"certificate_sha256":sha(key.read_bytes()),
                "primary":primary,"signer":SIGNER,"checks":checks})
        emit("JSCH_PUBLISHER",{"commit":os.environ["GITHUB_SHA"],"coordinate":COORD,
            "signature_availability":{k:v is not None for k,v in signatures.items()},
            "key_leads":results,"publisher_trust_verified":False,"dependency_adoption":False,
            "distribution_clearance":False,"source_build_equivalence":False})

if __name__=="__main__":
    main()
