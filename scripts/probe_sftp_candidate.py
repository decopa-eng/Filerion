#!/usr/bin/env python3
"""Exact JSch artifact, license inventory and disposable loopback OpenSSH fixture.
No app dependency, device install, system account change or real credential.
"""
import base64
from contextlib import ExitStack
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path
from probe_connect_candidate import fetch, sha, META, LIMIT
from probe_patch_candidates import coordinates

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT/"docs/quality/CONNECT-REMOTE-PASSIVE-52132974410.json"
PROBE = ROOT/"docs/quality/probes/JschSftpProbe.java"
CARRIER = ROOT/"docs/quality/probes/JschReadChannelCandidate.java"
COORD = "com.github.mwiede:jsch:2.28.9"

def run(args, **kwargs):
    return subprocess.run(args,check=True,timeout=kwargs.pop("timeout",30),
                          stdin=subprocess.DEVNULL,**kwargs)

def main():
    if (os.environ.get("GITHUB_REPOSITORY"),os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion","refs/heads/main","github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    evidence=json.loads(EVIDENCE.read_text())
    if evidence["conclusion"]!="success" or evidence["observed"]!=3:
        raise ValueError("Missing passive evidence")
    row=next(r for r in evidence["records"] if r["coordinate"]==COORD)
    with tempfile.TemporaryDirectory(prefix="filerion-sftp-",dir="/tmp") as temp, ExitStack() as cleanup:
        folder=Path(temp)
        jar=folder/"jsch.jar"
        pom=fetch(row["origin"]+".pom",folder/"jsch.pom",META,time.monotonic()+60)
        binary=fetch(row["origin"]+".jar",jar,LIMIT,time.monotonic()+60)
        if sha(pom)!=row["pom_sha256"] or (len(binary),sha(binary))!=(row["jar_bytes"],row["jar_sha256"]):
            raise ValueError("Artifact drift")
        if b"<!DOCTYPE" in pom.upper() or b"<!ENTITY" in pom.upper() or b"\x00" in pom:
            raise ValueError("POM declaration")
        model=ET.fromstring(pom)
        ns=model.tag[:-len("project")]
        if ":".join(coordinates(model))!=COORD or model.find(ns+"parent") is not None:
            raise ValueError("Unexpected POM model")
        # Exact published POM has no runtime dependency or active profile to resolve.
        if model.findall(ns+"dependencies/"+ns+"dependency") or model.findall(ns+"profiles/"+ns+"profile"):
            raise ValueError("Unexpected dependency/profile model")
        licenses=[]
        with zipfile.ZipFile(jar) as archive:
            for lead in row["jar"]["license_notice_leads"]:
                data=archive.read(lead["member"])
                if len(data)!=lead["bytes"] or sha(data)!=lead["sha256"]:
                    raise ValueError("License drift")
                text=data.decode("utf-8",errors="strict")
                if "Copyright" not in text or "AS IS" not in text:
                    raise ValueError("Unreviewed license text")
                licenses.append({**lead,"text":text})
        if len(licenses)!=3:
            raise ValueError("License inventory")
        print("SFTP_EXACT_MODEL "+json.dumps({"coordinate":COORD,"jar_sha256":sha(binary),
              "pom_sha256":sha(pom),"published_runtime_dependencies":0,
              "license_texts":licenses,"publisher_trust_verified":False}),flush=True)
        # Prefer the installed server. If absent, use the distro's authenticated
        # APT package index and extract the binary privately, never apt install.
        # No service registration, account changes or global configuration.
        if shutil.which("sudo") is None:
            raise ValueError("Disposable runner privilege separation unavailable")
        sshd=Path("/usr/sbin/sshd")
        if not sshd.is_file():
            packages=folder/"packages"; packages.mkdir()
            run(["apt-get","download","openssh-server"],cwd=packages,timeout=60)
            archives=list(packages.glob("openssh-server_*.deb"))
            if len(archives)!=1 or not 0<archives[0].stat().st_size<=24_000_000:
                raise ValueError("Unexpected OpenSSH package")
            package=archives[0]
            identity=run(["dpkg-deb","-f",str(package),"Package"],capture_output=True,text=True).stdout.strip()
            if identity!="openssh-server": raise ValueError("Unexpected package identity")
            version=run(["dpkg-deb","-f",str(package),"Version"],capture_output=True,text=True).stdout.strip()
            print("SFTP_SERVER_PACKAGE "+json.dumps({"package":identity,"version":version,
                  "sha256":sha(package.read_bytes()),"installed":False}),flush=True)
            extracted=folder/"openssh"; extracted.mkdir()
            run(["dpkg-deb","-x",str(package),str(extracted)])
            sshd=extracted/"usr/sbin/sshd"
            if not sshd.is_file() or sshd.is_symlink():
                raise ValueError("Extracted server unavailable")
        privilege=Path("/run/sshd")
        if not privilege.exists():
            run(["sudo","-n","mkdir","-m","0755",str(privilege)])
            cleanup.callback(run,["sudo","-n","rmdir",str(privilege)])
        if not privilege.is_dir() or privilege.is_symlink() or privilege.stat().st_uid!=0:
            raise ValueError("Unexpected privilege-separation directory")
        user=run(["id","-un"],capture_output=True,text=True).stdout.strip()
        if not re.fullmatch(r"[a-zA-Z_][a-zA-Z0-9_.-]{0,63}",user) or user=="root":
            raise ValueError("Unexpected fixture account")
        key=folder/"client"
        host=folder/"host"
        for path in (key,host):
            run(["ssh-keygen","-q","-t","ecdsa","-b","256","-m","PEM","-N","","-f",str(path)])
        # StrictModes checks every ancestor of AuthorizedKeysFile up to home.
        # /tmp is world-writable; keep this generated authorization under the
        # disposable runner's own home instead, without weakening StrictModes.
        authdir=Path(cleanup.enter_context(tempfile.TemporaryDirectory(
            prefix=".filerion-sftp-auth-",dir=Path.home())))
        authorized=authdir/"authorized_keys"
        authorized.write_bytes(key.with_suffix(".pub").read_bytes())
        authorized.chmod(0o600)
        pub=host.with_suffix(".pub").read_text().split()
        if pub[0]!="ecdsa-sha2-nistp256":
            raise ValueError("Unexpected host key type")
        digest=base64.b64encode(hashlib.sha256(base64.b64decode(pub[1],validate=True)).digest()).decode()
        data=folder/"files"; data.mkdir()
        (data/"payload.txt").write_bytes(b"FILERION-SFTP-FIXTURE\n")
        (data/"link.txt").symlink_to(data/"payload.txt")
        with socket.socket() as reserve:
            reserve.bind(("127.0.0.1",0))
            port=reserve.getsockname()[1]
        conf=folder/"sshd_config"
        conf.write_text("\n".join([
            f"Port {port}","ListenAddress 127.0.0.1","AddressFamily inet",
            f"HostKey {host}",f"PidFile {folder/'sshd.pid'}",
            f"AuthorizedKeysFile {authorized}",f"AllowUsers {user}",
            "PermitRootLogin no","PubkeyAuthentication yes","AuthenticationMethods publickey",
            "PasswordAuthentication no","KbdInteractiveAuthentication no","UsePAM yes",
            "StrictModes yes","PermitEmptyPasswords no","DisableForwarding yes",
            "PermitTTY no","PermitUserEnvironment no","X11Forwarding no",
            "LoginGraceTime 10","MaxAuthTries 1","MaxSessions 1","MaxStartups 2",
            "HostKeyAlgorithms ecdsa-sha2-nistp256","PubkeyAcceptedAlgorithms ecdsa-sha2-nistp256",
            "KexAlgorithms ecdh-sha2-nistp256",
            "Ciphers aes128-gcm@openssh.com","MACs hmac-sha2-256-etm@openssh.com",
            "Subsystem sftp internal-sftp","ForceCommand internal-sftp -R",
            "LogLevel VERBOSE",""
        ]))
        run(["sudo","-n",str(sshd),"-t","-f",str(conf)])
        java=Path(os.environ["JAVA_HOME_21_X64"])/"bin"
        classes=folder/"classes"; classes.mkdir()
        run([str(java/"javac"),"-encoding","UTF-8","-cp",str(jar),"-d",str(classes),str(CARRIER),str(PROBE)])
        with (folder/"server.log").open("wb") as log:
            server=subprocess.Popen(["sudo","-n",str(sshd),"-D","-e","-f",str(conf)],
                                    stdin=subprocess.DEVNULL,stdout=log,stderr=log)
            try:
                deadline=time.monotonic()+8
                while True:
                    if server.poll() is not None or time.monotonic()>=deadline:
                        raise ValueError("Loopback server unavailable")
                    try:
                        with socket.create_connection(("127.0.0.1",port),timeout=0.25): pass
                        break
                    except OSError: time.sleep(0.1)
                output=run([str(java/"java"),"-cp",str(classes)+os.pathsep+str(jar),
                    "JschSftpProbe",user,str(port),digest,str(data),str(key)],
                    timeout=35,capture_output=True,text=True)
                print(output.stdout,flush=True)
                if output.stdout.splitlines().count("SFTP_FIXTURE_RESULT 2/2")!=1:
                    raise ValueError("Fixture result missing")
            except subprocess.CalledProcessError as failure:
                # Only generated fixture credentials/paths are in scope.
                print((failure.stdout or "")[-4000:],(failure.stderr or "")[-4000:],flush=True)
                raise
            finally:
                if server.poll() is None:
                    server.terminate()
                    try: server.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        # Only the exact fixture process specified by its private pidfile.
                        pidfile=folder/"sshd.pid"
                        if pidfile.is_file():
                            pid=int(pidfile.read_text().strip())
                            cmd=Path(f"/proc/{pid}/cmdline").read_bytes()
                            if str(conf).encode() not in cmd:
                                raise ValueError("Unexpected fixture process identity")
                            run(["sudo","-n","kill","-TERM",str(pid)],timeout=5)
                        server.wait(timeout=5)
                # Generated fixture-only paths and diagnostics; never real accounts.
                log.flush()
                if (folder/"server.log").stat().st_size:
                    print((folder/"server.log").read_text(errors="replace")[-4000:],flush=True)
        print("SFTP_CANDIDATE_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],
            "coordinate":COORD,"fixture_checks":2,"scope":"JVM localhost public-key auth",
            "published_runtime_dependencies":0,"android_runtime":"not_run",
            "publisher_trust_verified":False,"dependency_adoption":False}),flush=True)

if __name__=="__main__":
    main()
