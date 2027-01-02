#!/usr/bin/env python3
"""Build actual debug application on the designated free runner; no release or upload."""
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import tempfile
import zipfile
import xml.etree.ElementTree as ET
from junit_evidence import collect as collect_junit_evidence
from pathlib import Path
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint

ROOT = Path(__file__).resolve().parents[1]
# Update atomically whenever adding or removing production unit tests.
EXPECTED_UNIT_TESTS = 931

# Reject removal of either explicit transfer exclusion, including future
# credential/device-protected domains. Build/lint and packaged manifest checks
# complement this source policy guard; they are not an actual OS restore test.
BACKUP_DOMAINS = {"root","file","database","sharedpref","external",
                  "device_root","device_file","device_database","device_sharedpref"}

# Fixed, reviewed paths only: observed installed inputs, not a full dependency
# graph or publisher attestation. Never print host paths or raw release files.
JDK_INPUTS = ("release","bin/java","lib/modules","lib/security/cacerts")
SDK_INPUTS = ("platforms/android-37.0/android.jar","build-tools/36.0.0/aapt",
              "build-tools/36.0.0/aapt2","build-tools/36.0.0/apksigner",
              "build-tools/36.0.0/lib/apksigner.jar","build-tools/36.0.0/d8",
              "build-tools/36.0.0/lib/d8.jar")
TOOL_INPUT_LIMIT = 256 * 1024 * 1024

def tool_file(root, relative, inspect=None):
    resolved = (root/relative).resolve(strict=True)
    external = not resolved.is_relative_to(root)
    if external and relative != "lib/security/cacerts":
        raise ValueError("Unexpected external tool input link: "+relative)
    attrs = resolved.stat()
    limit = 64 * 1024 if relative == "release" else TOOL_INPUT_LIMIT
    if not stat.S_ISREG(attrs.st_mode) or not 0 < attrs.st_size <= limit:
        raise ValueError("Invalid installed tool input: "+relative)
    def identity(value):
        return (value.st_dev,value.st_ino,value.st_size,value.st_mtime_ns,value.st_ctime_ns)
    digest = hashlib.sha256()
    count = 0
    with resolved.open("rb") as stream:
        if identity(os.fstat(stream.fileno())) != identity(attrs):
            raise ValueError("Installed tool input changed before read: "+relative)
        while True:
            block = stream.read(1024 * 1024)
            if not block:
                break
            count += len(block)
            if count > attrs.st_size:
                raise ValueError("Installed tool input grew: "+relative)
            digest.update(block)
        details = inspect(stream,count,digest.hexdigest()) if inspect is not None else None
        if identity(os.fstat(stream.fileno())) != identity(attrs):
            raise ValueError("Installed tool input changed while reading: "+relative)
    after = resolved.stat()
    if count != attrs.st_size or identity(after) != identity(attrs):
        raise ValueError("Installed tool input changed: "+relative)
    if (root/relative).resolve(strict=True) != resolved:
        raise ValueError("Installed tool input link changed: "+relative)
    record = {"path":relative,"bytes":count,"sha256_observed":digest.hexdigest(),
              "external_link":external}
    if inspect is not None:
        record["inspection"] = details
    return record

def observe_tool_inputs(java, sdk, historical):
    java = Path(java).resolve(strict=True)
    sdk = sdk.resolve(strict=True)
    jdk_files = [tool_file(java,name) for name in JDK_INPUTS]
    sdk_files = [tool_file(sdk,name) for name in SDK_INPUTS]
    def bounded_properties(path, root):
        resolved = path.resolve(strict=True)
        if not resolved.is_relative_to(root) or not resolved.is_file():
            raise ValueError("Invalid tool metadata path")
        with resolved.open("rb") as stream:
            raw = stream.read(64 * 1024 + 1)
        if len(raw) > 64 * 1024:
            raise ValueError("Tool metadata exceeds bound")
        return raw, dict(tuple(x.strip() for x in line.split("=",1))
                         for line in raw.decode("utf-8").splitlines()
                         if "=" in line and not line.startswith("#"))
    release_bytes, meta = bounded_properties(java/"release",java)
    if hashlib.sha256(release_bytes).hexdigest() != jdk_files[0]["sha256_observed"]:
        raise ValueError("JDK release metadata changed")
    _, sdk_meta = bounded_properties(sdk/"build-tools/36.0.0/source.properties",sdk)
    def field(key):
        value = meta.get(key,"").strip('"')
        if not re.fullmatch(r"[A-Za-z0-9 ._+()-]{1,100}",value):
            raise ValueError("Unsupported JDK release metadata: "+key)
        return value
    observed = {"jdk_version":field("JAVA_VERSION"),
                "jdk_runtime_version":field("JAVA_RUNTIME_VERSION"),
                "jdk_vendor":field("IMPLEMENTOR"),
                "jdk_files":jdk_files,
                "sdk_build_tools_revision":sdk_meta.get("Pkg.Revision"),
                "sdk_files":sdk_files}
    if not observed["jdk_version"].startswith("21.") or observed["sdk_build_tools_revision"] != "36.0.0":
        raise ValueError("Unexpected selected JDK or build tools revision")
    changed = []
    for key in ("jdk_files","sdk_files"):
        previous = {item["path"]:item for item in historical[key]}
        if len(previous) != len(historical[key]) or set(previous) != {item["path"] for item in observed[key]}:
            raise ValueError("Historical tool inventory scope mismatch")
        changed.extend(key+":"+item["path"] for item in observed[key] if previous[item["path"]] != item)
    changed.extend(key for key in ("jdk_version","jdk_runtime_version","jdk_vendor","sdk_build_tools_revision")
                   if historical[key] != observed[key])
    return observed, changed

# Historical standard-runtime artifacts already observed in graph run
# 52287893680. This is a selected-input comparison, not a complete graph
# or a publisher/notice/license attestation.
RUNTIME_JARS = {
    "org.jetbrains:annotations:13.0": "annotations-13.0.jar",
    "org.jetbrains.kotlin:kotlin-stdlib:2.4.20": "kotlin-stdlib-2.4.20.jar",
}

def embedded_notice_inventory(stream, count, sha256, expected):
    # Inspect the same descriptor only after its complete historical hash
    # and size match. No extraction, raw text, or archive paths are emitted.
    if count != expected["bytes"] or sha256 != expected["sha256"]:
        raise ValueError("Runtime cached JAR differs: "+expected["coordinate"])
    return notice_inventory(stream)

def notice_inventory(stream):
    # Bounded conventional names only; never extract or print notice text.
    stream.seek(0)
    pattern = re.compile(
        r"(?:META-INF/(?:licenses?/)?|)(?:LICENSE|NOTICE|COPYING|COPYRIGHT)"
        r"(?:[._-][A-Za-z0-9._-]{1,64})?", re.IGNORECASE | re.ASCII)
    records = []
    total = 0
    seen = set()
    with zipfile.ZipFile(stream) as jar:
        entries = jar.infolist()
        if len(entries) > 16384:
            raise ValueError("Archive entry inventory exceeds bound")
        for item in entries:
            if item.is_dir() or not pattern.fullmatch(item.filename):
                continue
            name = item.filename
            key = name.lower()
            if key in seen or len(records) >= 16:
                raise ValueError("Ambiguous or excessive embedded notice entries")
            if not 0 <= item.file_size <= 128 * 1024 or total+item.file_size > 512 * 1024:
                raise ValueError("Embedded notice exceeds bound")
            seen.add(key)
            with jar.open(item) as notice:
                data = notice.read(item.file_size+1)
                if len(data) != item.file_size or notice.read(1):
                    raise ValueError("Embedded notice length mismatch")
            total += len(data)
            records.append({"entry":name,"bytes":len(data),
                            "sha256":hashlib.sha256(data).hexdigest()})
    return {"entries":sorted(records,key=lambda item:item["entry"]),
            "status":"observed_entries" if records else "no_matching_entry",
            "scope":"embedded conventional license/notice filenames only"}

def observe_apk_notices(apk):
    # Reuse the actual APK fingerprint read; bind notice inspection to the
    # same file descriptor and check the path identity before returning.
    record = tool_file(apk.parent.resolve(strict=True),apk.name,
                       lambda stream,count,sha: notice_inventory(stream))
    return {"apk_sha256":record["sha256_observed"],"apk_bytes":record["bytes"],
            "embedded_notice_inventory":record["inspection"]}

def compare_packaged_notices(runtime_inputs, apk_observation):
    packaged = apk_observation["embedded_notice_inventory"]["entries"]
    matches = []
    source_inventories = []
    for artifact in runtime_inputs:
        inventory = artifact["embedded_notice_inventory"]
        source_inventories.append({"coordinate":artifact["coordinate"],
                                   "status":inventory["status"],
                                   "entry_count":len(inventory["entries"])})
        for entry in inventory["entries"]:
            same_bytes = [item["entry"] for item in packaged
                          if item["bytes"] == entry["bytes"] and
                          item["sha256"] == entry["sha256"]]
            matches.append({"coordinate":artifact["coordinate"],"source_entry":entry["entry"],
                            "source_sha256":entry["sha256"],
                            "matching_packaged_entries":sorted(same_bytes)})
    return {"apk_sha256":apk_observation["apk_sha256"],
            "apk_bytes":apk_observation["apk_bytes"],
            "embedded_notice_inventory":apk_observation["embedded_notice_inventory"],
            "source_inventories":source_inventories,
            "source_entry_comparison":matches,
            "comparison_status":("compared_observed_entries" if matches
                                 else "no_source_entries_to_compare"),
            "scope":"exact matching bytes under conventional notice filenames only",
            "license_clearance":False}

def check_runtime_inputs(project, gradle_home, graph):
    historical = graph["runtime_graph"]["artifacts"]
    expected = {item["coordinate"]: item for item in historical}
    if len(historical) != len(expected) or set(expected) != set(RUNTIME_JARS):
        raise ValueError("Historical runtime artifact scope changed")
    cache = (gradle_home/"caches/modules-2/files-2.1").resolve(strict=True)
    if not cache.is_relative_to(gradle_home.resolve(strict=True)):
        raise ValueError("Unexpected Gradle artifact cache location")
    metadata = (project/"gradle/verification-metadata.xml").resolve(strict=True)
    if not metadata.is_relative_to(project.resolve(strict=True)) or not metadata.is_file():
        raise ValueError("Unexpected verification metadata location")
    with metadata.open("rb") as stream:
        raw = stream.read(8 * 1024 * 1024 + 1)
    if len(raw) > 8 * 1024 * 1024 or b"<!DOCTYPE" in raw.upper():
        raise ValueError("Invalid verification metadata")
    root = ET.fromstring(raw)
    ns = "{https://schema.gradle.org/dependency-verification}"
    if root.tag != ns+"verification-metadata":
        raise ValueError("Unexpected verification metadata schema")
    components = root.findall(ns+"components")
    if len(components) != 1:
        raise ValueError("Missing or ambiguous verification components")
    observed = []
    for coordinate, name in sorted(RUNTIME_JARS.items()):
        group, module, version = coordinate.split(":")
        old = expected[coordinate]
        if (old["name"] != name or not 0 < old["bytes"] <= TOOL_INPUT_LIMIT or
                not re.fullmatch(r"[0-9a-f]{64}",old["sha256"])):
            raise ValueError("Malformed historical runtime input")
        matches = [item for item in components[0].findall(ns+"component")
                   if (item.get("group"),item.get("name"),item.get("version")) ==
                   (group,module,version)]
        if len(matches) != 1:
            raise ValueError("Missing or ambiguous runtime component: "+coordinate)
        artifacts = [item for item in matches[0].findall(ns+"artifact") if item.get("name")==name]
        if len(artifacts) != 1:
            raise ValueError("Missing or ambiguous runtime artifact metadata: "+coordinate)
        sums = artifacts[0].findall(ns+"sha256")
        if (len(sums) != 1 or sums[0].get("value") != old["sha256"] or
                len(sums[0]) != 0):
            raise ValueError("Runtime artifact metadata differs: "+coordinate)
        directory = cache/group/module/version
        if directory.resolve(strict=True) != directory:
            raise ValueError("Unexpected runtime cache coordinate link")
        files = list(directory.glob("*/"+name))
        if len(files) != 1 or not re.fullmatch(r"[0-9a-f]{40}",files[0].parent.name):
            raise ValueError("Missing or ambiguous runtime cached JAR: "+coordinate)
        relative = files[0].relative_to(cache).as_posix()
        record = tool_file(cache,relative,
            lambda stream,count,sha: embedded_notice_inventory(stream,count,sha,old))
        if record["bytes"] != old["bytes"] or record["sha256_observed"] != old["sha256"]:
            raise ValueError("Runtime cached JAR differs: "+coordinate)
        observed.append({"coordinate":coordinate,"name":name,"bytes":record["bytes"],
                         "sha256":record["sha256_observed"],"metadata_matches":True,
                         "embedded_notice_inventory":record["inspection"]})
    return observed

def check_backup_policy(project):
    main = project/"app/src/main"
    app = ET.parse(main/"AndroidManifest.xml").getroot().find("application")
    ns = "{http://schemas.android.com/apk/res/android}"
    if app is None or any(app.get(ns+name)!=value for name,value in {
            "allowBackup":"false", "fullBackupContent":"@xml/backup_rules",
            "dataExtractionRules":"@xml/data_extraction_rules"}.items()) or app.get(ns+"backupAgent") is not None:
        raise ValueError("Unexpected backup manifest policy")
    def exclusions(node):
        if node.attrib or len(node)!=len(BACKUP_DOMAINS) or any(
                child.tag!="exclude" or set(child.attrib)!={"domain","path"} or
                child.get("path")!="." or len(child) for child in node):
            raise ValueError("Unexpected backup rule")
        if {child.get("domain") for child in node}!=BACKUP_DOMAINS:
            raise ValueError("Incomplete backup exclusions")
    legacy = ET.parse(main/"res/xml/backup_rules.xml").getroot()
    modern = ET.parse(main/"res/xml/data_extraction_rules.xml").getroot()
    if legacy.tag!="full-backup-content" or modern.tag!="data-extraction-rules" or modern.attrib or [
            child.tag for child in modern]!=["cloud-backup","device-transfer"]:
        raise ValueError("Unexpected backup rule root or transfer modes")
    exclusions(legacy)
    for mode in modern:
        exclusions(mode)
    # Alternate resource qualifiers must not silently replace either policy.
    for name in ("backup_rules.xml","data_extraction_rules.xml"):
        if list((main/"res").glob("xml-*/"+name)):
            raise ValueError("Unreviewed alternate backup rules")
    print("FOUNDATION_BACKUP_SOURCE "+json.dumps({"allow_backup":False,
        "legacy_excluded_domains":sorted(BACKUP_DOMAINS),"cloud_excluded_domains":sorted(BACKUP_DOMAINS),
        "device_transfer_excluded_domains":sorted(BACKUP_DOMAINS),"cross_platform_opt_in":False,
        "device_restore":"not_run"}),flush=True)

# Keep the allowed debug surface explicit. Changes require review of the
# packaged identity, permissions and exported component policy together.
ACTIVITY_PREFIX = "com.decopa.filerion."
ACTIVITIES = {ACTIVITY_PREFIX+name: name == "MainActivity" for name in (
    "MainActivity","ProfileRecoveryActivity","VaultInspectionActivity","DocumentComparisonActivity","SelectedMediaActivity",
    "ConnectActivity","PeerPairingActivity","PeerTransferActivity")}

def packaged_identity(badging, package, expected_permissions):
    lines = badging.splitlines()
    def unique(prefix):
        values = [line for line in lines if line.startswith(prefix)]
        if len(values) != 1:
            raise ValueError("Missing or ambiguous APK identity field: "+prefix)
        return values[0]
    header = unique("package: ")
    fields = re.findall(r"(?:^| )([A-Za-z][A-Za-z0-9]*)='([^']*)'",header)
    identity = dict(fields)
    if len(fields) != len(identity) or any(identity.get(k) != v for k,v in {
            "name":package,"versionCode":"1","versionName":"0.1.0-dev"}.items()):
        raise ValueError("Unexpected APK package or version")
    if (unique("sdkVersion:") != "sdkVersion:'29'" or
            unique("targetSdkVersion:") != "targetSdkVersion:'37'" or
            unique("application-debuggable") != "application-debuggable"):
        raise ValueError("Unexpected APK SDK or debug identity")
    launch = unique("launchable-activity: ")
    if re.findall(r"(?:^| )name='([^']*)'",launch) != [ACTIVITY_PREFIX+"MainActivity"]:
        raise ValueError("Unexpected APK launcher")
    permissions = []
    for line in lines:
        if line.startswith("uses-permission"):
            match = re.fullmatch(r"uses-permission: name='([^']+)'",line)
            if match is None:
                raise ValueError("Unexpected packaged permission declaration")
            permissions.append(match.group(1))
    if sorted(permissions) != sorted(expected_permissions):
        raise ValueError("Unexpected APK permissions")
    return {"package":package,"version_code":1,"version_name":"0.1.0-dev",
            "min_sdk":29,"target_sdk":37,"debuggable":True,
            "launcher":ACTIVITY_PREFIX+"MainActivity","permissions":sorted(permissions)}

def packaged_tree(xmltree, expected_activities=None):
    if expected_activities is None:
        expected_activities = ACTIVITIES
    observed = {}
    isolated_pdf = False
    # AAPT xmltree emits element attributes before child elements.
    # Check application flags on that element, not a nested component.
    elements = re.split(r"(?m)^[ \t]*E: ",xmltree)
    applications = [element for element in elements[1:]
                    if element.splitlines()[0].split(" ",1)[0] == "application"]
    if len(applications) != 1:
        raise ValueError("Missing or ambiguous application element")
    application = applications[0]
    # A network security config can supersede usesCleartextTraffic on our
    # supported Android versions. No such override is currently approved.
    if re.search(r'(?m)^[ \t]*A: android:networkSecurityConfig(?:\([^)]*\))?=',application):
        raise ValueError("Unexpected network security config")
    if not re.search(r'(?m)^[ \t]*A: android:usesCleartextTraffic(?:\([^)]*\))?=\(type 0x12\)0x0\b',application):
        raise ValueError("Packaged cleartext traffic is not disabled")
    for element in elements[1:]:
        tag = element.splitlines()[0].split(" ",1)[0]
        if tag == "service":
            names = re.findall(r'(?m)^[ \t]*A: android:name(?:\([^)]*\))?="([^"]+)"',element)
            flags = re.findall(r'(?m)^[ \t]*A: android:exported(?:\([^)]*\))?=\(type 0x12\)(0x[0-9a-fA-F]+)\b',element)
            isolation = re.findall(r'(?m)^[ \t]*A: android:isolatedProcess(?:\([^)]*\))?=\(type 0x12\)(0x[0-9a-fA-F]+)\b',element)
            if (isolated_pdf or names != [ACTIVITY_PREFIX+"storage.PdfRenderService"] or
                    flags != ["0x0"] or len(isolation) != 1 or int(isolation[0],16) not in (1,0xffffffff)):
                raise ValueError("Unexpected PDF isolated service")
            isolated_pdf = True
            continue
        if tag in ("activity-alias","receiver","provider","instrumentation"):
            raise ValueError("Unexpected packaged component: "+tag)
        if tag != "activity":
            continue
        names = re.findall(r'(?m)^[ \t]*A: android:name(?:\([^)]*\))?="([^"]+)"',element)
        flags = re.findall(r'(?m)^[ \t]*A: android:exported(?:\([^)]*\))?=\(type 0x12\)(0x[0-9a-fA-F]+)\b',element)
        if len(names) != 1 or len(flags) != 1 or names[0] in observed:
            raise ValueError("Missing or ambiguous activity identity")
        value = int(flags[0],16)
        if value not in (0,1,0xffffffff):
            raise ValueError("Unexpected activity export boolean")
        observed[names[0]] = value != 0
    if not isolated_pdf:
        raise ValueError("Missing PDF isolated service")
    if observed != expected_activities:
        raise ValueError("Unexpected packaged activity surface")
    if not re.search(r'(?m)^[ \t]*A: android:allowBackup(?:\([^)]*\))?=\(type 0x12\)0x0\b',application):
        raise ValueError("Packaged allowBackup is not false")
    for name in ("fullBackupContent","dataExtractionRules"):
        if not re.search(r'(?m)^[ \t]*A: android:'+name+r'(?:\([^)]*\))?=@0x[0-9a-fA-F]+\b',application):
            raise ValueError("Packaged backup rules missing: "+name)
    if re.search(r'android:backupAgent(?:\([^)]*\))?=',xmltree):
        raise ValueError("Unexpected packaged backup agent")
    return observed

def check_packaged_manifest(sdk,apk,badging,package,expected_permissions):
    identity = packaged_identity(badging,package,expected_permissions)
    xmltree=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","xmltree",
        str(apk),"AndroidManifest.xml"],text=True,timeout=30)
    observed = packaged_tree(xmltree)
    print("FOUNDATION_PACKAGE_IDENTITY "+json.dumps({
        "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
        **identity,"activities":observed,"cleartext_traffic":False,
        "device_runtime":"not_run","release":"not_run"}),flush=True)
    print("FOUNDATION_BACKUP_MANIFEST "+json.dumps({"allow_backup":False,
        "rule_references_present":True,"device_restore":"not_run"}),flush=True)

def self_check_packaged_policy():
    # Small synthetic negative cases for the newly introduced manifest
    # policy. No SDK invocation, APK build, network or additional fixture.
    package = "com.decopa.filerion"
    badging = ("package: name='com.decopa.filerion' versionCode='1' versionName='0.1.0-dev'\n"
               "sdkVersion:'29'\ntargetSdkVersion:'37'\napplication-debuggable\n"
               "launchable-activity: name='com.decopa.filerion.MainActivity'\n")
    tree = ("E: manifest (line=1)\n  E: application (line=2)\n"
            "    A: android:usesCleartextTraffic=(type 0x12)0x0\n"
            "    A: android:allowBackup=(type 0x12)0x0\n"
            "    A: android:fullBackupContent=@0x7f010001\n"
            "    A: android:dataExtractionRules=@0x7f010002\n")
    for name in ("MainActivity","ProfileRecoveryActivity","VaultInspectionActivity","DocumentComparisonActivity","SelectedMediaActivity",
                 "ConnectActivity","PeerPairingActivity","PeerTransferActivity"):
        flag = "0xffffffff" if name == "MainActivity" else "0x0"
        tree += (f'    E: activity (line=3)\n      A: android:name="com.decopa.filerion.{name}"\n'
                 f"      A: android:exported=(type 0x12){flag}\n")
    tree += ('    E: service (line=4)\n      A: android:name="com.decopa.filerion.storage.PdfRenderService"\n'
             '      A: android:exported=(type 0x12)0x0\n'
             '      A: android:isolatedProcess=(type 0x12)0xffffffff\n')
    packaged_identity(badging,package,[])
    if packaged_tree(tree) != ACTIVITIES:
        raise ValueError("Packaged policy fixture invalid")
    cases = (
        (lambda: packaged_identity(badging.replace("name='com.decopa.filerion'",
                 "name='com.decopa.filerion.other'"),package,[]),"package or version"),
        (lambda: packaged_identity(badging+"uses-permission: name='android.permission.INTERNET'\n",
                 package,[]),"permissions"),
        (lambda: packaged_tree(tree.replace("    A: android:allowBackup=",
                 "    A: android:networkSecurityConfig=@0x7f010003\n    A: android:allowBackup=",1)),
                 "network security config"),
        (lambda: packaged_tree(tree.replace('      A: android:name="com.decopa.filerion.ConnectActivity"\n'
                 "      A: android:exported=(type 0x12)0x0",
                 '      A: android:name="com.decopa.filerion.ConnectActivity"\n'
                 "      A: android:exported=(type 0x12)0xffffffff")),"activity surface"),
        (lambda: packaged_tree(tree.replace('      A: android:name="com.decopa.filerion.SelectedMediaActivity"\n'
                 "      A: android:exported=(type 0x12)0x0",
                 '      A: android:name="com.decopa.filerion.SelectedMediaActivity"\n'
                 "      A: android:exported=(type 0x12)0xffffffff")),"activity surface"),
        (lambda: packaged_tree(tree.replace("android:isolatedProcess=(type 0x12)0xffffffff",
                 "android:isolatedProcess=(type 0x12)0x0")),"PDF isolated service"),
        (lambda: packaged_tree(tree+"    E: provider (line=4)\n"),"component"),
    )
    for action, expected in cases:
        try:
            action()
        except ValueError as exc:
            if expected not in str(exc):
                raise
        else:
            raise ValueError("Packaged policy accepted invalid fixture: "+expected)
    print("FOUNDATION_PACKAGE_POLICY_SELF_CHECK "+json.dumps({
        "positive":2,"rejected_mutations":len(cases),
        "scope":"synthetic policy parser only"}),flush=True)

def verified_debug_signer(sdk, apk, env):
    # Use the existing verification pass, not a second invocation. Only
    # normalized SHA-256 certificate identity is emitted, never raw DN/PEM.
    result = subprocess.run([str(sdk/"build-tools/36.0.0/apksigner"),"verify",
        "--verbose","--print-certs",str(apk)],env=env,stdin=subprocess.DEVNULL,
        capture_output=True,text=True,encoding="utf-8",timeout=30)
    if result.returncode != 0:
        raise ValueError("APK signature verification failed")
    lines = result.stdout.splitlines()
    counts = [line for line in lines if line.startswith("Number of signers:")]
    fingerprints = [line for line in lines if re.match(
        r"^Signer #[0-9]+ certificate SHA-256 digest:",line)]
    if counts != ["Number of signers: 1"] or len(fingerprints) != 1:
        raise ValueError("Expected exactly one observed debug signer")
    match = re.fullmatch(r"Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]{64})",
                         fingerprints[0])
    if match is None:
        raise ValueError("Malformed APK signer certificate fingerprint")
    return match.group(1).lower()

def main():
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
            os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    self_check_packaged_policy()
    check_backup_policy(ROOT)
    profile = json.loads((ROOT/"docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profile["candidate_profiles"][0]
    if (p["id"], p["gradle"], p["agp"], p["kotlin"]) != ("TC-A","9.5.1","9.3.1","2.4.20"):
        raise ValueError("Unexpected evaluation profile")
    # Bounded security exception: the historical research profile is immutable.
    # No silent fallback to the affected distribution.
    security = json.loads((ROOT/"docs/quality/GRADLE-SECURITY-52285672861.json").read_text())
    graph = json.loads((ROOT/"docs/quality/PATCHED-GRADLE-GRAPH-52287893680.json").read_text())
    version = "9.9.4"
    checksum = "b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b"
    if (security["conclusion"] != "success" or security["gradle"] != version or
        security["gradle_zip_sha256_verified"] != checksum or
        security["agp"] != p["agp"] or security["kotlin"] != p["kotlin"] or
        graph["conclusion"] != "success" or graph["gradle"] != version or
        graph["app_source"] != security["app_source"] or
        not graph["runtime_graph_and_artifacts_equal"] or graph["matched_coordinates"] != 0):
        raise ValueError("Missing development security exception evidence")
    print("FOUNDATION_TOOLCHAIN " + json.dumps({"gradle":version,"sha256_expected":checksum,
          "agp":p["agp"],"kotlin":p["kotlin"],"documented_full_kgp_support":False,
          "scope":"development_only","release":"not_run"}),flush=True)
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk/"platforms/android-37.0/android.jar"
    if properties(jar.parent/"source.properties").get("Pkg.Revision")!="2":
        raise ValueError("Unexpected SDK revision")
    java = os.environ["JAVA_HOME_21_X64"]
    inputs, changed = observe_tool_inputs(java,sdk,security["tool_inputs"])
    expected_jar = profile["observed_sdk_smoke"]["android_jar_sha256_observed"]
    if (not re.fullmatch(r"[0-9a-f]{64}",expected_jar) or
            inputs["sdk_files"][0]["sha256_observed"] != expected_jar):
        raise ValueError("checksum mismatch: android.jar")
    print("FOUNDATION_TOOL_INPUTS "+json.dumps({
        "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
        "historical_run":security["run_id"],"observed_before_build":inputs,
        "changed_from_historical":changed,"publisher_trust_verified":False,
        "jdk_sdk_advisory_clearance":False,
        "scope":"selected installed files; Gradle may use Maven tools; not complete runtime identity",
        "release":"not_run"}),flush=True)
    before = license_fingerprint(sdk)
    with tempfile.TemporaryDirectory(prefix="filerion-foundation-") as tmp:
        work = Path(tmp)
        proj = work/"project"
        proj.mkdir()
        for name in ("settings.gradle.kts","gradle.properties"):
            shutil.copy2(ROOT/name, proj/name)
        shutil.copytree(ROOT/"app", proj/"app", ignore=shutil.ignore_patterns("build",".gradle"))
        env = {**os.environ,"JAVA_HOME":java,"PATH":java+"/bin:"+os.environ["PATH"],
               "GRADLE_USER_HOME":str(work/"gradle-home")}
        dist=work/"gradle.zip"
        fetch(f"https://services.gradle.org/distributions/gradle-{version}-bin.zip",dist,250_000_000,180)
        actual_gradle_sha = verify_sha(dist,checksum)
        print("FOUNDATION_GRADLE_ARCHIVE "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
            "version":version,"sha256_verified":actual_gradle_sha,
            "publisher_trust_verified":False,"scope":"pinned development archive",
            "release":"not_run"}),flush=True)
        subprocess.run(["unzip","-q",str(dist),"-d",str(work)],check=True,timeout=60)
        cmd=[str(work/f"gradle-{version}/bin/gradle"),"--no-daemon","--console=plain","--stacktrace",
             "--project-dir",str(proj),"--write-verification-metadata","sha256"]
        for task in (":app:assembleDebug",":app:testDebugUnitTest",":app:lintDebug"):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=420)
            print("FOUNDATION_TASK "+json.dumps({"task":task,"result":"success"}),flush=True)
            if task == ":app:testDebugUnitTest":
                results=list((proj/"app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
                totals={k:0 for k in ("tests","failures","errors","skipped")}
                for file in results:
                    root=ET.parse(file).getroot()
                    if root.tag != "testsuite":
                        raise ValueError("Unexpected JUnit report root")
                    for k in totals:
                        value = int(root.attrib[k])
                        if value < 0:
                            raise ValueError("Negative JUnit result count")
                        totals[k] += value
                print("FOUNDATION_UNIT_TEST_OBSERVED "+json.dumps({
                    "expected":EXPECTED_UNIT_TESTS, "reports":len(results), **totals}),flush=True)
                if not results or totals["tests"]!=EXPECTED_UNIT_TESTS or any(totals[k] for k in ("failures","errors","skipped")):
                    raise ValueError("Missing or failing Foundation tests")
                method_totals, methods = collect_junit_evidence(results)
                if method_totals != totals:
                    raise ValueError("Method evidence disagrees with aggregate")
                print("FOUNDATION_METHOD_INDEX "+json.dumps({
                    "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
                    "reports":len(results),"count":len(methods)}),flush=True)
                for offset in range(0,len(methods),25):
                    print("FOUNDATION_METHODS "+json.dumps({
                        "offset":offset,"cases":methods[offset:offset+25]},separators=(",",":")),flush=True)
                print("FOUNDATION_UNIT_TESTS "+json.dumps(totals),flush=True)
        apks=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
        if len(apks)!=1: raise ValueError("Expected one debug APK")
        apk=apks[0]
        badging=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        check_packaged_manifest(sdk,apk,badging,"com.decopa.filerion",[])
        standard_signer = verified_debug_signer(sdk,apk,env)
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        standard_notice = observe_apk_notices(apk)
        print("FOUNDATION_RESULT "+json.dumps({"commit":os.environ["GITHUB_SHA"],"apk_sha256":standard_notice["apk_sha256"],"apk_bytes":standard_notice["apk_bytes"],"unit_tests":totals,"permissions":0,"debug_signature_verified":True,"signer_certificate_sha256":standard_signer,"device_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

        # Separate non-release, non-installing candidate; normal APK remains permission-free.
        manifest=proj/"app/src/main/AndroidManifest.xml"
        original=manifest.read_text()
        if "<uses-permission" in original or 'android:usesCleartextTraffic="false"' not in original:
            raise ValueError("Unexpected base manifest")
        candidate_permissions = ["android.permission.INTERNET", "android.permission.ACCESS_LOCAL_NETWORK"]
        permission_xml = "".join(f'    <uses-permission android:name="{name}"/>\n' for name in candidate_permissions)
        manifest.write_text(original.replace("    <application ",permission_xml+"    <application ",1))
        gradle=proj/"app/build.gradle.kts"
        source=gradle.read_text()
        if source.count('applicationId = "com.decopa.filerion"')!=1:
            raise ValueError("Unexpected application ID")
        gradle.write_text(source.replace('applicationId = "com.decopa.filerion"','applicationId = "com.decopa.filerion.connecttest"'))
        for folder in ("values","values-tr"):
            labels=proj/"app/src/main/res"/folder/"strings.xml"
            label_source=labels.read_text()
            old='<string name="app_name">FILERION</string>'
            if label_source.count(old)!=1: raise ValueError("Missing app label")
            labels.write_text(label_source.replace(old,'<string name="app_name">FILERION Connect test</string>'))
        for task in (":app:assembleDebug",":app:lintDebug"):
            subprocess.run(cmd+[task],env=env,stdin=subprocess.DEVNULL,check=True,timeout=420)
        candidate=list((proj/"app/build/outputs/apk/debug").glob("*.apk"))
        if len(candidate)!=1: raise ValueError("Expected one Connect candidate")
        apk=candidate[0]
        badging=subprocess.check_output([str(sdk/"build-tools/36.0.0/aapt"),"dump","badging",str(apk)],text=True,timeout=30)
        check_packaged_manifest(sdk,apk,badging,"com.decopa.filerion.connecttest",candidate_permissions)
        connect_signer = verified_debug_signer(sdk,apk,env)
        if license_fingerprint(sdk)!=before: raise ValueError("SDK license state changed")
        runtime_inputs = check_runtime_inputs(proj,work/"gradle-home",graph)
        print("FOUNDATION_RUNTIME_INPUTS "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
            "historical_run":graph["run_id"],"artifacts":runtime_inputs,
            "scope":"selected cached JARs and generated metadata after both builds",
            "complete_runtime_graph_verified":False,"publisher_trust_verified":False,
            "license_clearance":False,"release":"not_run"}),flush=True)
        connect_notice = observe_apk_notices(apk)
        print("FOUNDATION_PACKAGED_NOTICE_COMPARISON "+json.dumps({
            "commit":os.environ["GITHUB_SHA"],"run_id":os.environ["GITHUB_RUN_ID"],
            "standard":compare_packaged_notices(runtime_inputs,standard_notice),
            "connect":compare_packaged_notices(runtime_inputs,connect_notice),
            "license_clearance":False,"release":"not_run"}),flush=True)
        print("CONNECT_UI_CANDIDATE "+json.dumps({"commit":os.environ["GITHUB_SHA"],"package":"com.decopa.filerion.connecttest","permissions":candidate_permissions,"apk_sha256":connect_notice["apk_sha256"],"apk_bytes":connect_notice["apk_bytes"],"lint":"passed","debug_signature_verified":True,"signer_certificate_sha256":connect_signer,"same_signer_as_standard":connect_signer == standard_signer,"device_runtime":"not_run","release":"not_run","dependency_adoption":False}),flush=True)

if __name__=="__main__":
    main()
