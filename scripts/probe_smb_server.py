#!/usr/bin/env python3
"""Actual isolated Samba fixture; reuse exact observed JARs without repeating synthetic checks."""
import json
import getpass
import re
import secrets
import selectors
import os
import subprocess
import tempfile
import time
from pathlib import Path
from probe_connect_candidate import fetch, sha, LIMIT

ROOT=Path(__file__).resolve().parents[1]
COORDS={"com.hierynomus:smbj:0.15.0","org.slf4j:slf4j-api:2.0.18",
        "org.bouncycastle:bcprov-jdk18on:1.85.2","net.engio:mbassador:1.3.2",
        "com.hierynomus:asn-one:0.6.0"}

def run(args,**kwargs):
    return subprocess.run(args,check=True,stdin=subprocess.DEVNULL,timeout=40,**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    root=json.loads((ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json").read_text())
    deps=json.loads((ROOT/"docs/quality/SMB-RUNTIME-52142648287.json").read_text())
    rows=[r for r in root["records"] if r["coordinate"]=="com.hierynomus:smbj:0.15.0"]+deps["records"]
    if root["conclusion"]!="success" or deps["conclusion"]!="success" or len(rows)!=5 or {r["coordinate"] for r in rows}!=COORDS:
        raise ValueError("Missing exact artifact observations")
    with tempfile.TemporaryDirectory(prefix="filerion-smb-server-",dir="/tmp") as temp:
        folder=Path(temp); jars=[]; hashes={}
        deadline=time.monotonic()+220
        for row in rows:
            _,artifact,version=row["coordinate"].split(":")
            jar=folder/(artifact+"-"+version+".jar")
            raw=fetch(row["origin"]+".jar",jar,LIMIT,deadline)
            if (len(raw),sha(raw))!=(row["jar_bytes"],row["jar_sha256"]):
                raise ValueError("SMB artifact drift")
            jars.append(str(jar)); hashes[row["coordinate"]]=sha(raw)
        java=Path(os.environ["JAVA_HOME_21_X64"])/"bin"
        classes=folder/"classes"; classes.mkdir()
        cp=os.pathsep.join(jars)
        probes=ROOT/"docs/quality/probes"
        run([str(java/"javac"),"-cp",cp,"-d",str(classes),
             str(probes/"SmbEncryptedTransportCandidate.java"),str(probes/"SmbReadScopeCandidate.java"),
             str(probes/"SmbScopedDiskCandidate.java"),str(probes/"SmbServerFixtureProbe.java")])
        print("SMB_SERVER_STAGE candidate_compiled",flush=True)
        account=getpass.getuser()
        if os.getuid()==0 or not re.fullmatch(r"[a-z_][a-z0-9_-]{0,31}",account):
            raise ValueError("Expected unprivileged hosted runner")
        share=folder/"share"; share.mkdir()
        files=share/"files"; files.mkdir()
        (files/"payload.txt").write_bytes(b"FILERION-SMB3-FIXTURE\n")
        (folder/"outside.txt").write_bytes(b"OUTSIDE-FIXTURE\n")
        (files/"outside-link.txt").symlink_to(folder/"outside.txt")
        (files/"payload.txt").chmod(0o444)
        files.chmod(0o555); share.chmod(0o555)
        server=folder/"server"; server.mkdir(mode=0o700)
        for name in ("private","state","lock","cache","pid","rpc"):
            (server/name).mkdir(mode=0o700)
        conf=f"""[global]
server role = standalone server
workgroup = WORKGROUP
security = user
map to guest = Never
restrict anonymous = 2
interfaces = 127.0.0.1
bind interfaces only = yes
smb ports = 1445
server min protocol = SMB3_11
server max protocol = SMB3_11
server signing = mandatory
smb encrypt = required
server multi channel support = no
load printers = no
disable spoolss = yes
ntlm auth = ntlmv2-only
private dir = {server}/private
state directory = {server}/state
lock directory = {server}/lock
cache directory = {server}/cache
pid directory = {server}/pid
ncalrpc dir = {server}/rpc
passdb backend = tdbsam:{server}/private/passdb.tdb
log file = {server}/smb.log
max log size = 128
[Documents]
path = {share}
valid users = {account}
read only = yes
guest ok = no
follow symlinks = no
wide links = no
"""
        (server/"smb.conf").write_text(conf)
        password=secrets.token_hex(24)
        # Observe whitelisted stage markers as they arrive, even if runner exits.
        # No unfiltered process output. The unshare parent kills the namespace
        # init if it exits; the PID namespace kills remaining descendants.
        host_net=os.readlink("/proc/self/ns/net")
        result=None
        matches=0
        try:
            with subprocess.Popen(["sudo","-n","unshare","--net","--pid","--fork",
                 "--kill-child=SIGKILL","--mount-proc","bash",
                 str(ROOT/"scripts/run_smb_server_namespace.sh"),str(folder),account,
                 str(java/"java"),str(classes)+os.pathsep+cp,host_net],
                 stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,
                 start_new_session=True) as proc:
                try:
                    proc.stdin.write((password+"\n").encode("ascii"))
                    proc.stdin.close()
                    stop=time.monotonic()+75
                    pending=bytearray()
                    total=0
                    with selectors.DefaultSelector() as select:
                        select.register(proc.stdout,selectors.EVENT_READ)
                        while True:
                            remaining=stop-time.monotonic()
                            if remaining<=0 or not select.select(remaining):
                                raise TimeoutError("Isolated fixture deadline")
                            chunk=os.read(proc.stdout.fileno(),4096)
                            if not chunk: break
                            total+=len(chunk)
                            if total>65536: raise ValueError("Fixture output bound")
                            pending.extend(chunk)
                            while b"\n" in pending:
                                line,_,tail=pending.partition(b"\n")
                                pending=bytearray(tail)
                                if re.fullmatch(rb"SMB_SERVER_(?:STAGE [a-z_]+|FIXTURE [a-z_]+ passed|RESULT 1/1)",line):
                                    print(line.decode("ascii"),flush=True)
                                    matches+=line==b"SMB_SERVER_RESULT 1/1"
                        if pending: raise ValueError("Unterminated fixture output")
                    result=proc.wait(timeout=max(1,stop-time.monotonic()))
                finally:
                    if proc.poll() is None:
                        proc.terminate()
                        try: proc.wait(timeout=3)
                        except subprocess.TimeoutExpired:
                            proc.kill(); proc.wait(timeout=3)
        finally:
            files.chmod(0o755); share.chmod(0o755)
        if result!=0 or matches!=1:
            raise ValueError("Actual isolated SMB fixture failed; last stage above")
        version=run(["smbd","--version"],capture_output=True,text=True).stdout.strip()
        print("SMB_SERVER_FIXTURE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "fixture_checks":1,"jar_sha256":hashes,"samba_version":version,
            "actual_smb_session":"passed","scope":"isolated SMB3.1.1 encrypted list/read/no-follow",
            "publisher_trust_verified":False,"effective_graph_resolved":False,
            "android_runtime":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__": main()
