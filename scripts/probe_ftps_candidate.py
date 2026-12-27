#!/usr/bin/env python3
"""Bounded exact-artifact FTPS trial. Generated certificates, loopback only.
No production dependency, real credentials, endpoint, package install or release.
"""
import json
import os
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from probe_connect_candidate import CENTRAL, META, LIMIT, fetch, sha, jar_leads, osv
from probe_patch_candidates import coordinates

ROOT=Path(__file__).resolve().parents[1]
COORDS=[("commons-net","commons-net","3.13.0"),("commons-io","commons-io","2.21.0")]
BODY=b"FILERION-FTPS-FIXTURE\n"

def run(args,**kwargs):
    return subprocess.run(args,check=True,stdin=subprocess.DEVNULL,timeout=kwargs.pop("timeout",30),**kwargs)

def artifact(coord,folder,deadline,prior=None):
    g,a,v=coord
    origin=f"{CENTRAL}/{g.replace('.', '/')}/{a}/{v}/{a}-{v}"
    pom=fetch(origin+".pom",folder/(a+".pom"),META,deadline)
    if b"<!DOCTYPE" in pom.upper() or b"<!ENTITY" in pom.upper() or b"\x00" in pom:
        raise ValueError("Unexpected POM")
    model=ET.fromstring(pom)
    if coordinates(model)!=coord: raise ValueError("POM identity")
    ns=model.tag[:-len("project")]
    deps=[]
    for d in model.findall(ns+"dependencies/"+ns+"dependency"):
        if d.findtext(ns+"scope")!="test":
            deps.append({k:d.findtext(ns+k) for k in ("groupId","artifactId","version","scope","optional")})
    expected=[{"groupId":"commons-io","artifactId":"commons-io","version":"2.21.0","scope":None,"optional":None}] if a=="commons-net" else []
    if deps!=expected: raise ValueError("Unexpected literal runtime dependency inventory")
    jar=folder/(a+".jar")
    raw=fetch(origin+".jar",jar,LIMIT,deadline)
    if prior and (sha(pom)!=prior["pom_sha256"] or sha(raw)!=prior["jar_sha256"] or len(raw)!=prior["jar_bytes"]):
        raise ValueError("Prior Commons Net artifact drift")
    leads=jar_leads(jar)
    notices=[]
    with zipfile.ZipFile(jar) as archive:
        for lead in leads["license_notice_leads"]:
            data=archive.read(lead["member"])
            if len(data)!=lead["bytes"] or sha(data)!=lead["sha256"]: raise ValueError("Notice drift")
            notices.append({**lead,"text":data.decode("utf-8",errors="strict")})
    if len(notices)<2: raise ValueError("Missing license notices")
    return jar,{"coordinate":":".join(coord),"pom_sha256":sha(pom),"jar_sha256":sha(raw),
        "jar_bytes":len(raw),"literal_runtime_dependencies":deps,"notices":notices,
        "effective_graph_resolved":False,"publisher_trust_verified":False}

class Server:
    def __init__(self,control,data):
        self.control=control
        self.data=data
        self.listener=socket.socket()
        self.listener.bind(("127.0.0.1",0))
        self.listener.listen(1)
        self.listener.settimeout(15)
        self.port=self.listener.getsockname()[1]
        self.error=None
        self.thread=threading.Thread(target=self.serve,daemon=True)
        self.thread.start()

    @staticmethod
    def line(sock):
        raw=bytearray()
        while len(raw)<4096:
            byte=sock.recv(1)
            if not byte: return None
            raw.extend(byte)
            if raw.endswith(b"\r\n"): return bytes(raw[:-2]).decode("ascii")
        raise ValueError("Fixture command bound")

    def serve(self):
        conn=None
        passive=None
        try:
            conn,_=self.listener.accept()
            conn.settimeout(5)
            def reply(value): conn.sendall((value+"\r\n").encode("ascii"))
            reply("220 fixture")
            if self.line(conn)!="AUTH TLS": raise ValueError("AUTH TLS required")
            reply("234 TLS")
            conn=self.control.wrap_socket(conn,server_side=True)
            logged=False
            pbsz=False
            protected=False
            binary=False
            user=False
            for _ in range(24):
                command=self.line(conn)
                if command is None: break
                if command=="USER fixture":
                    user=True; reply("331 Password required")
                elif command=="PASS fixture-only" and user:
                    logged=True; reply("230 Logged in")
                elif command=="PBSZ 0" and logged:
                    pbsz=True; reply("200 PBSZ=0")
                elif command=="PROT P" and pbsz:
                    protected=True; reply("200 Protected")
                elif command=="TYPE I" and protected:
                    binary=True; reply("200 Binary")
                elif command=="EPSV" and binary and passive is None:
                    passive=socket.socket()
                    passive.bind(("127.0.0.1",0))
                    passive.listen(1); passive.settimeout(5)
                    reply(f"229 Entering Extended Passive Mode (|||{passive.getsockname()[1]}|)")
                elif command=="MLST /" and binary:
                    reply("250-Listing")
                    reply(" type=dir; /")
                    reply("250 End")
                elif command=="MLST /payload.txt" and binary:
                    reply("250-Listing")
                    reply(f" type=file;size={len(BODY)};modify=20261227123456;unique=fixture; /payload.txt")
                    reply("250 End")
                elif command in ("RETR /payload.txt","MLSD /") and passive is not None:
                    reply("150 Opening data")
                    raw,_=passive.accept()
                    raw.settimeout(5)
                    try:
                        with self.data.wrap_socket(raw,server_side=True) as tls:
                            payload=BODY if command.startswith("RETR ") else (
                                f"type=file;size={len(BODY)};modify=20261227123456;unique=fixture; payload.txt\r\n"
                            ).encode("ascii")
                            tls.sendall(payload)
                            try: tls.unwrap()
                            except (OSError,ssl.SSLError): pass
                    except (OSError,ssl.SSLError):
                        if self.data is self.control: raise
                    passive.close(); passive=None
                    try: reply("226 Complete")
                    except OSError:
                        if self.data is self.control: raise
                    if self.data is not self.control: break
                else:
                    raise ValueError("Unexpected fixture command")
        except Exception as failure:
            self.error=type(failure).__name__+": "+str(failure)[:160]
        finally:
            if passive is not None: passive.close()
            if conn is not None: conn.close()
            self.listener.close()

    def finish(self):
        self.thread.join(20)
        if self.thread.is_alive() or self.error: raise ValueError("Fixture server: "+str(self.error))

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT"))!=("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence=json.loads((ROOT/"docs/quality/FTPS-CANDIDATE-52139929322.json").read_text())
    if evidence["conclusion"]!="success": raise ValueError("Missing previous exact artifact evidence")
    with tempfile.TemporaryDirectory(prefix="filerion-ftps-") as temp:
        folder=Path(temp)
        rows=[]; jars=[]
        deadline=time.monotonic()+150
        for coord in COORDS:
            prior=next(r for r in evidence["artifacts"] if r["coordinate"]==":".join(coord))
            jar,row=artifact(coord,folder,deadline,prior)
            jars.append(str(jar)); rows.append(row)
            print("FTPS_ARTIFACT "+json.dumps(row),flush=True)
        advisory=osv(COORDS,time.monotonic()+40)
        print("FTPS_ADVISORY "+json.dumps(advisory),flush=True)
        if any(r["advisories"] for r in advisory): raise ValueError("Advisory review required")
        contexts=[]; certs=[]
        for i in range(2):
            cert=folder/f"cert{i}.pem"; key=folder/f"key{i}.pem"
            run(["openssl","req","-x509","-newkey","rsa:2048","-nodes","-days","1",
                "-subj",f"/CN=fixture-{i}","-addext","subjectAltName=IP:127.0.0.1",
                "-keyout",str(key),"-out",str(cert)],capture_output=True)
            ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.minimum_version=ssl.TLSVersion.TLSv1_2
            ctx.load_cert_chain(cert,key); contexts.append(ctx); certs.append(str(cert))
        java=Path(os.environ["JAVA_HOME_21_X64"])/"bin"
        classes=folder/"classes"; classes.mkdir()
        cp=os.pathsep.join(jars)
        run([str(java/"javac"),"-cp",cp,"-d",str(classes),str(ROOT/"docs/quality/probes/FtpsReadChannelCandidate.java"),
            str(ROOT/"docs/quality/probes/FtpsCandidateProbe.java")])
        valid=Server(contexts[0],contexts[0]); invalid=Server(contexts[0],contexts[1])
        try:
            output=run([str(java/"java"),"-cp",str(classes)+os.pathsep+cp,"FtpsCandidateProbe",
                str(valid.port),str(invalid.port),*certs],timeout=35,capture_output=True,text=True)
        except subprocess.CalledProcessError as failure:
            print((failure.stdout or "")[-2000:],(failure.stderr or "")[-3000:],flush=True)
            raise
        print(output.stdout,flush=True)
        valid.finish(); invalid.finish()
        if output.stdout.splitlines().count("FTPS_FIXTURE_RESULT 3/3")!=1: raise ValueError("Missing fixture result")
        print("FTPS_CANDIDATE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "fixture_checks":3,"scope":"JVM loopback explicit FTPS",
            "effective_graph_resolved":False,"publisher_trust_verified":False,
            "android_runtime":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__": main()
