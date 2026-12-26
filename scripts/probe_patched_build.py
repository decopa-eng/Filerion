#!/usr/bin/env python3
"""Research-only classpath constraint trial; never modifies the canonical fixture."""
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
from probe_android_build import apk_inventory, FIXTURE
from probe_toolchain import fetch, verify_sha
from probe_sdk import properties, license_fingerprint
from probe_patch_candidates import pom
from probe_dependency_advisories import collect
from probe_jvm_class_sources import observe, trace_env, self_test
from probe_residual_scope import summarize, self_test as scope_self_test
from probe_utp_graph import summarize as summarize_utp, self_test as utp_self_test
from probe_utp_graph import netty_trial, netty_self_test, NETTY_TARGETS, lazy_netty_block, verify_netty_callbacks
from probe_utp_graph import GUAVA_PATCHES, guava_targets, lazy_guava_block, guava_trial, guava_self_test

from probe_guava_edge_evidence import summarize as summarize_guava_edges, self_test as guava_edge_self_test
from probe_guava_edge_evidence import baseline_summary, baseline_self_test
from probe_guava_exact_delta import normalize as normalize_guava_delta, load as load_guava_evidence, self_test as exact_delta_self_test

from probe_utp_listener import PATCHES as LISTENER_PATCHES, TARGET as LISTENER_TARGET, RESIDUALS as LISTENER_RESIDUALS, load as load_listener, lazy_block as listener_block, validate as listener_validate, self_test as listener_self_test

ROOT = Path(__file__).resolve().parents[1]
PATCHES = {
    "com.google.guava:guava": "33.7.2-jre",
    "org.apache.commons:commons-lang3": "3.18.0",
    "org.bitbucket.b_c:jose4j": "0.9.6",
    "org.bouncycastle:bcpkix-jdk18on": "1.85",
    "org.bouncycastle:bcprov-jdk18on": "1.85",
    "org.bouncycastle:bcutil-jdk18on": "1.85",
    "org.jdom:jdom2": "2.0.6.1",
}

LINT_PATCHES = {
    "com.google.guava:guava": "33.7.2-jre",
    "org.apache.commons:commons-lang3": "3.18.0",
    "org.apache.httpcomponents:httpclient": "4.5.14",
    "org.bouncycastle:bcpkix-jdk18on": "1.85",
    "org.bouncycastle:bcprov-jdk18on": "1.85",
    "org.bouncycastle:bcutil-jdk18on": "1.85",
}


def scan(coords):
    keys = sorted(set(coords))
    queries = [{"package": {"name": k.rsplit(":", 1)[0], "ecosystem": "Maven"},
                "version": k.rsplit(":", 1)[1]} for k in keys]
    matches = collect(queries)
    return {k: matches[i] for i, k in enumerate(keys) if matches[i]}

def main(trace=False, isolate_guava=False, lint_patch=False, residual_scope=False, lint_full=False, utp_graph=False, netty_patch=False, guava_patch=False, baseline_edges=False, exact_guava_delta=False, listener_patch=False):
    if (os.environ.get("GITHUB_REPOSITORY"), os.environ.get("GITHUB_REF"),
        os.environ.get("RUNNER_ENVIRONMENT")) != ("decopa-eng/Filerion", "refs/heads/main", "github-hosted"):
        raise SystemExit("Designated disposable public runner only")
    if trace:
        self_test()
    if utp_graph:
        utp_self_test()
    netty_patches = {}
    if netty_patch:
        netty_self_test()
        screen = json.loads((ROOT / "docs/research/experiments/UTP-NETTY-FAMILY-RUN-058.json").read_text())
        if screen["run"] != "RUN-058" or screen["osv_matched"] or screen["pom_confirmed"] != 12:
            raise ValueError("Missing screened Netty candidates")
        netty_patches = {r["group"] + ":" + r["artifact"]: r["version"] for r in screen["candidates"]
                         if r["kind"] == "binary_candidate" and r["screened"] and not r["advisories"]}
        if len(netty_patches) != 11 or any(not k.startswith("io.netty:") or v != "4.1.137.Final"
                                          for k, v in netty_patches.items()):
            raise ValueError("Unexpected Netty candidate scope")
    guava_prior = None
    guava_names = set()
    if guava_patch:
        if not netty_patch or not lint_full or not utp_graph:
            raise ValueError("Guava trial requires successful scoped baseline")
        guava_self_test()
        guava_edge_self_test()
        if exact_guava_delta:
            exact_delta_self_test()
        guava_prior = json.loads((ROOT / "docs/research/experiments/UTP-NETTY-RUN-065.json").read_text())
        if guava_prior["run"] != "RUN-065" or not guava_prior["netty_scope"]["exact_target_family"]:
            raise ValueError("Missing verified Netty baseline")
        guava_names = guava_targets(guava_prior["graph_rows"])
    if baseline_edges:
        if guava_patch or not netty_patch or not utp_graph:
            raise ValueError("Baseline edge observation requires Netty-only trial")
        baseline_self_test()
    if listener_patch:
        if not exact_guava_delta or not guava_patch or not netty_patch:
            raise ValueError("Listener trial requires exact Guava baseline")
        listener_self_test()
    watched = set()
    if residual_scope:
        scope_self_test()
        prior = json.loads((ROOT / "docs/research/experiments/PATCHED-BUILD-RUN-031.json").read_text())
        watched = {r["coordinate"] for r in prior["advisory_matches"]}
        if len(watched) != 19:
            raise ValueError("Review changed residual inventory")
    profiles = json.loads((ROOT / "docs/research/TOOLCHAIN-SPIKE-PROFILES.json").read_text())
    p = profiles["candidate_profiles"][0]
    if (p["id"], p["gradle"], p["agp"], p["kotlin"]) != ("TC-A", "9.5.1", "9.3.1", "2.4.20"):
        raise ValueError("Review changed profile")
    sdk = Path(os.environ["ANDROID_HOME"])
    jar = sdk / "platforms/android-37.0/android.jar"
    if properties(jar.parent / "source.properties").get("Pkg.Revision") != "2" or hashlib.sha256(jar.read_bytes()).hexdigest() != profiles["observed_sdk_smoke"]["android_jar_sha256_observed"]:
        raise ValueError("Unexpected SDK")
    license_before = license_fingerprint(sdk)
    baseline = json.loads((ROOT / "docs/research/experiments/ANDROID-BUILD-RUN-018-INVENTORY.json").read_text())
    graph = json.loads((ROOT / "docs/research/experiments/BUILDSCRIPT-GRAPH-RUN-025.json").read_text())
    if not set(PATCHES) <= {x.rsplit(":", 1)[0] for x in graph["components"] if x.count(":") == 2}:
        raise ValueError("Constraint would introduce a previously absent module")
    desired = {k + ":" + v for k, v in PATCHES.items()}
    with tempfile.TemporaryDirectory(prefix="filerion-patch-trial-") as temp:
        work = Path(temp)
        preflight = {**PATCHES, **LINT_PATCHES, **netty_patches, **(GUAVA_PATCHES if guava_patch else {}), **(LISTENER_PATCHES if listener_patch else {})} if lint_full else PATCHES
        for i, (key, version) in enumerate(preflight.items()):
            directory = work / ("pom-" + str(i))
            directory.mkdir()
            group, artifact = key.split(":")
            print("PATCH_PREFLIGHT " + json.dumps(pom("https://repo.maven.apache.org/maven2", group, artifact, version, directory)), flush=True)
        if scan({k + ':' + v for k, v in preflight.items()}):
            raise SystemExit("Candidate advisory match; do not execute trial")
        proj = work / "project"
        shutil.copytree(FIXTURE, proj)
        build = proj / "build.gradle.kts"
        original = build.read_text()
        anchor = '        classpath("com.android.tools.build:gradle:9.3.1")'
        if original.count(anchor) != 1:
            raise ValueError("Fixture changed")
        constraints = "        constraints {\n" + "".join(
            f'            add("classpath", "{key}:{version}") {{ version {{ strictly("{version}") }} }}\n'
            for key, version in PATCHES.items()) + "        }\n"
        text = original.replace(anchor, constraints + anchor)
        if lint_patch:
            # Research-only exact configuration scope. No change to UTP, app, or all configurations.
            lint_anchor = 'apply(plugin = "org.jetbrains.kotlin.plugin.compose")'
            if text.count(lint_anchor) != 1:
                raise ValueError("Fixture changed")
            lint_versions = LINT_PATCHES if lint_full else {"com.google.guava:guava": "33.7.2-jre"}
            text = text.replace(lint_anchor, lint_anchor + '\n' +
                'configurations.named("androidLintTool") {\n' +
                "".join(f'    resolutionStrategy.force("{key}:{version}")\n'
                        for key, version in lint_versions.items()) + '}\n')
        if netty_patch:
            # Only the two exact previously observed configurations, no parent or global force.
            text += lazy_netty_block(netty_patches)
        if guava_patch:
            text += lazy_guava_block(guava_names)
        if listener_patch:
            text += listener_block()
        build.write_text(text)
        java = os.environ["JAVA_HOME_21_X64"]
        env = {**os.environ, "JAVA_HOME": java, "PATH": java + "/bin:" + os.environ["PATH"],
               "GRADLE_USER_HOME": str(work / "gradle-home")}
        if residual_scope:
            env["FILERION_RESIDUAL_COORDINATES"] = ",".join(sorted(watched))
        else:
            env.pop("FILERION_RESIDUAL_COORDINATES", None)
        env.pop("FILERION_LINT_COMPONENTS", None)
        if lint_full:
            env["FILERION_LINT_COMPONENTS"] = "1"
        env.pop("FILERION_UTP_GRAPH", None)
        if utp_graph:
            env["FILERION_UTP_GRAPH"] = "1"
        env.pop("FILERION_GUAVA_EDGES", None)
        if guava_patch or baseline_edges:
            env["FILERION_GUAVA_EDGES"] = "1"
        dist = work / "gradle.zip"
        fetch("https://services.gradle.org/distributions/gradle-9.5.1-bin.zip", dist, 250_000_000, 180)
        verify_sha(dist, p["gradle_bin_sha256_expected"])
        subprocess.run(["unzip", "-q", str(dist), "-d", str(work)], check=True, timeout=60)
        cmd = [str(work / "gradle-9.5.1/bin/gradle"), "--no-daemon", "--console=plain", "--stacktrace", "--project-dir", str(proj)]
        if isolate_guava:
            cmd += ["--no-configuration-cache", "--init-script", str(ROOT /
                "docs/research/experiments/guava-resolution-observer.init.gradle")]
        stages = []
        observed_resolutions = []
        residual_rows = []
        lint_components = []
        utp_graph_rows = []
        netty_callbacks = []
        guava_callbacks = []
        listener_callbacks = []
        guava_edges = []
        def execute(args):
            stage_env = env
            if trace:
                stage = str(len(stages) + 1)
                stages.append(stage)
                stage_env = trace_env(env, work / ('trace-' + stage))
            run = subprocess.run(cmd + args, env=stage_env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                 stderr=subprocess.STDOUT, text=True, timeout=480)
            print(run.stdout, flush=True)
            print(json.dumps({"args": args, "exit": run.returncode}), flush=True)
            if run.returncode:
                raise SystemExit("Research task failed")
            lines = run.stdout.splitlines()
            if isolate_guava:
                for line in lines:
                    if line.startswith("GUAVA_RESOLUTION "):
                        row = json.loads(line.removeprefix("GUAVA_RESOLUTION "))
                        observed_resolutions.append({"stage_started": str(len(stages)), **row})
                    if listener_patch and line.startswith("UTP_LISTENER_CONFIGURED "):
                        listener_callbacks.append((str(len(stages)), line.removeprefix("UTP_LISTENER_CONFIGURED ")))
                        if len(listener_callbacks) > 10:
                            raise ValueError("Listener callback budget exceeded")
                    if guava_patch and line.startswith("UTP_GUAVA_CONFIGURED "):
                        guava_callbacks.append((str(len(stages)), line.removeprefix("UTP_GUAVA_CONFIGURED ")))
                        if len(guava_callbacks) > 200:
                            raise ValueError("Guava callback budget exceeded")
                    if netty_patch and line.startswith("UTP_NETTY_CONFIGURED "):
                        name = line.removeprefix("UTP_NETTY_CONFIGURED ")
                        netty_callbacks.append((str(len(stages)), name))
                        if len(netty_callbacks) > 100:
                            raise ValueError("Netty callback observation budget exceeded")
                    if (guava_patch or baseline_edges) and line.startswith("UTP_GUAVA_EDGES "):
                        row = json.loads(line.removeprefix("UTP_GUAVA_EDGES "))
                        guava_edges.append({"stage_started": str(len(stages)), **row})
                        if len(guava_edges) > 200:
                            raise ValueError("Guava edge observation budget exceeded")
                    if utp_graph and line.startswith("UTP_GRAPH "):
                        row = json.loads(line.removeprefix("UTP_GRAPH "))
                        utp_graph_rows.append({"stage_started": str(len(stages)), **row})
                    if lint_full and line.startswith("LINT_COMPONENTS "):
                        row = json.loads(line.removeprefix("LINT_COMPONENTS "))
                        lint_components.append({"stage_started": str(len(stages)), **row})
                    if residual_scope and line.startswith("RESIDUAL_RESOLUTION "):
                        row = json.loads(line.removeprefix("RESIDUAL_RESOLUTION "))
                        residual_rows.append({"stage_started": str(len(stages)), **row})
                if max(len(observed_resolutions), len(residual_rows), len(utp_graph_rows)) > 2000:
                    raise ValueError("Resolution observation budget exceeded")
            return lines
        # Bootstrap checksums are observations, not independent trust.
        lines = execute(["--write-verification-metadata", "sha256", "reportProbeVersions"])
        selected = {x.removeprefix("SPIKE_BUILD_COMPONENT ") for x in lines if x.startswith("SPIKE_BUILD_COMPONENT ")}
        runtime = {x.removeprefix("SPIKE_RUNTIME ") for x in lines if x.startswith("SPIKE_RUNTIME ")}
        if not desired <= selected or any(x.rsplit(":", 1)[0] in PATCHES and x not in desired for x in selected):
            raise SystemExit("Requested constraints were not actually selected")
        if runtime != set(baseline["runtime_resolution"]):
            raise SystemExit("Unexpected application runtime graph change")
        if isolate_guava:
            for task in ("assembleDebug", "lintDebug", "assembleRelease"):
                execute(["--write-verification-metadata", "sha256", task])
        else:
            execute(["--write-verification-metadata", "sha256", "assembleDebug", "lintDebug", "assembleRelease"])
        releases = list((proj / "build/outputs/apk/release").glob("*.apk"))
        if len(releases) != 1:
            raise ValueError("Expected one release APK")
        first = apk_inventory(releases[0])
        subprocess.run([str(sdk / "build-tools/36.0.0/zipalign"), "-c", "-P", "16", "4", str(releases[0])], check=True, timeout=60)
        if not all(x["load_alignment_16k"] for x in first["libraries"]):
            raise ValueError("Native alignment failure")
        metadata = proj / "gradle/verification-metadata.xml"
        first_meta = hashlib.sha256(metadata.read_bytes()).hexdigest()
        tree = ET.parse(metadata)
        coords = set()
        for c in tree.iter():
            if c.tag.rsplit("}", 1)[-1] != "component":
                continue
            coordinate = ":".join(c.get(k) for k in ("group", "name", "version"))
            coords.add(coordinate)
            print("PATCH_INVENTORY " + json.dumps({"coordinate": coordinate,
                "artifacts": [{"name": a.get("name"), "sha256": [s.get("value") for s in a if s.tag.rsplit("}", 1)[-1] == "sha256"]}
                              for a in c if a.tag.rsplit("}", 1)[-1] == "artifact"]}), flush=True)
        # Scan every observed Maven coordinate, not just requested patches.
        matches = scan(coords)
        for k, advisories in matches.items():
            print("PATCH_OSV_MATCH " + json.dumps({"coordinate": k, "selected_buildscript": k in selected,
                 "runtime_resolution": k in runtime, "advisories": advisories}), flush=True)
        execute(["--offline", "--dependency-verification", "strict", "--no-build-cache", "clean", "assembleRelease"])
        second = apk_inventory(releases[0])
        unchanged = hashlib.sha256(metadata.read_bytes()).hexdigest() == first_meta
        mapping = proj / "build/outputs/mapping/release/mapping.txt"
        result = {"patches_selected": len(desired), "selected_components": len(selected), "runtime_unchanged": True,
                  "observed_coordinates": len(coords), "osv_matched_coordinates": len(matches),
                  "selected_osv_matches": sum(k in selected for k in matches),
                  "runtime_osv_matches": sum(k in runtime for k in matches),
                  "first_release": first["sha256"], "replay_release": second["sha256"],
                  "byte_identical": first["sha256"] == second["sha256"], "metadata_unchanged": unchanged,
                  "native_count": len(first["libraries"]), "r8_mapping": mapping.is_file(),
                  "product_build": "not_run", "runtime": "not_run", "dependency_adoption": False}
        print("PATCH_TRIAL " + json.dumps(result), flush=True)
        if not result["byte_identical"] or not unchanged or not mapping.is_file() or license_fingerprint(sdk) != license_before:
            raise SystemExit("Replay or environment integrity failed")
        if trace:
            origin = json.loads((ROOT / "docs/research/experiments/RESIDUAL-ORIGIN-RUN-034.json").read_text())
            if origin["run"] != "RUN-034" or origin["observations"]["origin_consistency_matches"] != 37:
                raise ValueError("review changed origin evidence")
            scope = observe(work, sdk, Path(java), origin["artifact_results"], stages)
            if isolate_guava:
                if not observed_resolutions or not any(
                        "com.google.guava:guava:33.7.2-jre" in r["selected"] for r in observed_resolutions):
                    raise ValueError("Resolution observer did not see known selected classpath")
                for row in observed_resolutions:
                    print("GUAVA_STAGE_RESOLUTION " + json.dumps(row), flush=True)
                print("GUAVA_SCOPE " + json.dumps({
                    "invocation_groups": dict(zip(stages, ("graph", "debug", "lint", "release", "offline_release"))),
                    "resolution_rows": len(observed_resolutions),
                    "old_guava_rows": sum("com.google.guava:guava:33.4.0-jre" in r["selected"]
                                          for r in observed_resolutions),
                    "exact_residual_coordinates": scope["exact_residual_coordinates"],
                    "coverage": "observed_resolved_graphs_and_inherited_HotSpot_logs",
                    "negative_reachability_proven": False, "dependency_adoption": False
                }), flush=True)
        if lint_patch:
            prior = json.loads((ROOT / "docs/research/experiments/GUAVA-SCOPE-RUN-041.json").read_text())
            old_guava = "com.google.guava:guava:33.4.0-jre"
            new_guava = "com.google.guava:guava:33.7.2-jre"
            lint_rows = [r for r in observed_resolutions if r["configuration"] == ":androidLintTool"]
            utp_rows = [r for r in observed_resolutions if r["configuration"].startswith(":unified-test-platform-")]
            prior_utp = {r["configuration"] for r in prior["resolution_rows"]
                         if r["configuration"].startswith(":unified-test-platform-") and old_guava in r["selected"]}
            observed_utp = {r["configuration"] for r in utp_rows if old_guava in r["selected"]}
            outcome = {
                "lint_rows": len(lint_rows),
                "lint_all_patched": len(lint_rows) == 5 and all(r["selected"] == [new_guava] for r in lint_rows),
                "utp_old_scope_expected": not observed_utp if guava_patch else observed_utp == prior_utp and bool(prior_utp),
                "utp_guava_trial": guava_patch,
                "old_guava_exact_loaded": old_guava in scope["exact_residual_coordinates"],
                "old_guava_name_loaded": old_guava in scope["name_residual_coordinates"],
                "apk_matches_prior": first["sha256"] == prior["patched_build"]["first_release"],
                "vendor_support_verified": False, "utp_runtime": "not_run", "dependency_adoption": False
            }
            print("LINT_PATCH_SCOPE " + json.dumps(outcome), flush=True)
            if (not outcome["lint_all_patched"] or not outcome["utp_old_scope_expected"] or
                    outcome["old_guava_exact_loaded"] or outcome["old_guava_name_loaded"] or
                    not outcome["apk_matches_prior"]):
                raise SystemExit("Scoped lint mitigation acceptance failed; retain blocker")
        listener_projection = None
        if listener_patch:
            listener_projection, listener_result = listener_validate(utp_graph_rows, load_listener(), listener_callbacks)
            if residual_rows or matches:
                raise SystemExit("Listener trial retained watched selections or metadata advisory matches")
            print("UTP_LISTENER_SCOPE " + json.dumps(listener_result), flush=True)
            print("RESIDUAL_ZERO_SCOPE " + json.dumps({"watched_coordinates":len(watched), "resolution_rows":0, "fresh_metadata_matches":0, "graph_positive_control_rows":52, "device_runtime":"not_run", "dependency_adoption":False}), flush=True)
        if residual_scope and not listener_patch:
            summary = summarize(watched, residual_rows, set(matches),
                                positive_control="org.bouncycastle:bcprov-jdk18on:1.79" if guava_patch
                                else "com.google.guava:guava:33.4.0-jre")
            for row in residual_rows:
                print("RESIDUAL_STAGE_RESOLUTION " + json.dumps(row), flush=True)
            print("RESIDUAL_SCOPE " + json.dumps(summary), flush=True)
        if lint_full:
            baseline_scope = json.loads((ROOT / "docs/research/experiments/RESIDUAL-SCOPE-RUN-050.json").read_text())
            desired_lint = sorted(k + ":" + v for k, v in LINT_PATCHES.items())
            def utp_selection(rows):
                return sorted((r["stage_started"], r["configuration"], tuple(sorted(r["selected"])))
                              for r in rows if r["configuration"].startswith(":unified-test-platform-"))
            def projected(rows):
                return [{**r, "selected": [v for v in r["selected"]
                         if not ((netty_patch and r["configuration"] in NETTY_TARGETS and
                                 v.startswith("io.netty:")) or (guava_patch and r["configuration"] in guava_names and
                                 v.startswith("com.google.guava:guava:")))]} for r in rows]
            expected_utp = [r for r in projected(baseline_scope["resolution_rows"]) if r["selected"]]
            if listener_patch:
                expected_utp = [{**r,"selected":[v for v in r["selected"] if not (r["configuration"] == LISTENER_TARGET and v in LISTENER_RESIDUALS)]} for r in expected_utp]
                expected_utp = [r for r in expected_utp if r["selected"]]
            observed_utp = [r for r in projected(residual_rows) if r["selected"]]
            outcome = {
                "lint_exact_versions": len(lint_components) == 5 and
                    {r["stage_started"] for r in lint_components} == {"1", "2", "3", "4", "5"} and
                    all(sorted(r["selected"]) == desired_lint for r in lint_components),
                "lint_no_watched_residuals": not any(r["configuration"] == ":androidLintTool"
                                                      for r in residual_rows),
                "utp_watched_projection_unchanged": utp_selection(observed_utp) == utp_selection(expected_utp),
                "netty_scope_excluded_from_projection": netty_patch,
                "guava_scope_excluded_from_projection": guava_patch,
                "candidate_advisories": scan(desired_lint),
                "vendor_support_verified": False, "device_runtime": "not_run", "dependency_adoption": False}
            for row in lint_components:
                print("LINT_STAGE_COMPONENTS " + json.dumps(row), flush=True)
            print("LINT_FULL_SCOPE " + json.dumps(outcome), flush=True)
            if not all(outcome[k] for k in ("lint_exact_versions", "lint_no_watched_residuals",
                                            "utp_watched_projection_unchanged")) or outcome["candidate_advisories"]:
                raise SystemExit("Expanded Lint trial acceptance failed; retain blocker")
        if utp_graph:
            baseline_utp = json.loads((ROOT / "docs/research/experiments/LINT-FULL-RUN-054.json").read_text())
            expected = baseline_utp["resolution_rows"]
            if netty_patch:
                expected = [{**r, "selected": [v for v in r["selected"]
                             if not (r["configuration"] in NETTY_TARGETS and v.startswith("io.netty:"))]}
                            for r in expected]
                expected = [r for r in expected if r["selected"]]
            if guava_patch:
                expected = [{**r, "selected": [v for v in r["selected"]
                             if not (r["configuration"] in guava_names and v.startswith("com.google.guava:guava:"))]}
                            for r in expected]
                expected = [r for r in expected if r["selected"]]
            if listener_patch:
                expected = [{**r,"selected":[v for v in r["selected"] if not (r["configuration"] == LISTENER_TARGET and v in LISTENER_RESIDUALS)]} for r in expected]
                expected = [r for r in expected if r["selected"]]
            utp = summarize_utp(utp_graph_rows, expected, watched, allow_empty_projection=listener_patch)
            selected_utp = set(utp["selected_coordinates"])
            utp["selected_advisories"] = scan(selected_utp)
            utp["selected_not_in_metadata_inventory"] = sorted(selected_utp - coords)
            for row in utp_graph_rows:
                print("UTP_STAGE_GRAPH " + json.dumps(row), flush=True)
            print("UTP_GRAPH_SCOPE " + json.dumps(utp), flush=True)
            if listener_patch and (utp["selected_advisories"] or utp["selected_not_in_metadata_inventory"]):
                raise SystemExit("Listener selected graph advisory or inventory mismatch")
            comparison_graph_rows = listener_projection if listener_patch else utp_graph_rows
            if baseline_edges:
                old_evidence = json.loads((ROOT / "docs/research/experiments/UTP-NETTY-RUN-065.json").read_text())
                candidate_evidence = json.loads((ROOT / "docs/research/experiments/UTP-GUAVA-EDGES-RUN-075.json").read_text())
                metadata = json.loads((ROOT / "docs/research/experiments/GUAVA-METADATA-RUN-073.json").read_text())
                for row in guava_edges:
                    print("UTP_STAGE_GUAVA_EDGES " + json.dumps(row), flush=True)
                evidence = baseline_summary(utp_graph_rows, guava_edges, old_evidence, candidate_evidence, metadata)
                print("UTP_GUAVA_BASELINE_EVIDENCE " + json.dumps(evidence), flush=True)
            if guava_patch:
                rejected = json.loads((ROOT / "docs/research/experiments/UTP-GUAVA-RUN-068-FAILURE.json").read_text())
                metadata = json.loads((ROOT / "docs/research/experiments/GUAVA-METADATA-RUN-073.json").read_text())
                for row in guava_edges:
                    print("UTP_STAGE_GUAVA_EDGES " + json.dumps(row), flush=True)
                evidence = summarize_guava_edges(comparison_graph_rows, guava_edges, rejected, metadata)
                print("UTP_GUAVA_EDGE_EVIDENCE " + json.dumps(evidence), flush=True)
                if exact_guava_delta:
                    comparison_graph_rows, delta = normalize_guava_delta(
                        comparison_graph_rows, guava_edges, *load_guava_evidence(), utp["selected_advisories"])
                    print("UTP_GUAVA_EXACT_DELTA " + json.dumps(delta), flush=True)
            if netty_patch:
                prior_graph = json.loads((ROOT / "docs/research/experiments/UTP-GRAPH-RUN-060.json").read_text())
                desired_netty = {k + ":" + v for k, v in netty_patches.items()}
                verify_netty_callbacks(netty_callbacks, utp_graph_rows)
                def without_guava_pair(records):
                    return [{**r, "selected": [v for v in r["selected"]
                             if not (r["configuration"] in guava_names and v.rsplit(":", 1)[0] in GUAVA_PATCHES)]}
                            for r in records] if guava_patch else records
                comparison = netty_trial(without_guava_pair(comparison_graph_rows),
                                         without_guava_pair(prior_graph["graph_rows"]), desired_netty)
                comparison["guava_pair_excluded_from_projection"] = guava_patch
                comparison["configuration_callbacks"] = sorted(netty_callbacks)
                comparison["netty_selected_advisories"] = {k: v for k, v in utp["selected_advisories"].items()
                                                           if k.startswith("io.netty:")}
                comparison["remaining_selected_advisories"] = sorted(utp["selected_advisories"])
                print("UTP_NETTY_PATCH " + json.dumps(comparison), flush=True)
                if comparison["netty_selected_advisories"] or utp["selected_not_in_metadata_inventory"]:
                    raise SystemExit("Netty scope acceptance failed; retain blocker")
            if guava_patch:
                comparison = guava_trial(comparison_graph_rows, guava_prior["graph_rows"], guava_callbacks)
                comparison["guava_selected_advisories"] = {k: v for k, v in utp["selected_advisories"].items()
                                                          if k.startswith("com.google.guava:")}
                comparison["remaining_selected_advisories"] = sorted(utp["selected_advisories"])
                print("UTP_GUAVA_PATCH " + json.dumps(comparison), flush=True)
                if comparison["guava_selected_advisories"] or utp["selected_not_in_metadata_inventory"]:
                    raise SystemExit("Guava scope acceptance failed; retain blocker")
        if result["selected_osv_matches"] or result["runtime_osv_matches"]:
            raise SystemExit("Selected graph has advisory matches; retain blocker")

if __name__ == "__main__":
    import sys
    if sys.argv[1:] not in ([], ["--trace"], ["--isolate-guava"], ["--lint-patch"], ["--residual-scope"], ["--lint-full"], ["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]):
        raise SystemExit("Unsupported arguments")
    main(trace=bool(sys.argv[1:]), isolate_guava=sys.argv[1:] in (["--isolate-guava"], ["--lint-patch"], ["--residual-scope"], ["--lint-full"], ["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         lint_patch=sys.argv[1:] in (["--lint-patch"], ["--residual-scope"], ["--lint-full"], ["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         residual_scope=sys.argv[1:] in (["--residual-scope"], ["--lint-full"], ["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         lint_full=sys.argv[1:] in (["--lint-full"], ["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         utp_graph=sys.argv[1:] in (["--utp-graph"], ["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         netty_patch=sys.argv[1:] in (["--utp-netty"], ["--utp-guava"], ["--utp-guava-baseline"], ["--utp-guava-exact"], ["--utp-listener"]),
         guava_patch=sys.argv[1:] in (["--utp-guava"], ["--utp-guava-exact"], ["--utp-listener"]),
         baseline_edges=sys.argv[1:] == ["--utp-guava-baseline"],
         exact_guava_delta=sys.argv[1:] in (["--utp-guava-exact"], ["--utp-listener"]),
         listener_patch=sys.argv[1:] == ["--utp-listener"])
