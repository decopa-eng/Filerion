# Connect HTTP transport selection — DEP-015 evaluation, 2026-12-27

Decision: evaluate OkHttp 5.5.1 first; no adoption. Preserve minSdk 29, exact current toolchain, zero-permission production baseline, and existing TLS/PROPFIND contract.

| Candidate | Reason / residual |
|---|---|
| Platform HttpURLConnection | Already verified GET; documented Android 35 method allowlist lacks PROPFIND. No reflection or method override. |
| Android HttpEngine | Public arbitrary HTTP method API at API 34 or applicable extensions; minimum API 29 not covered without another transport. Revisit if justified. |
| OkHttp 5.5.1 | Upstream API 21+ lead, published Android AAR and JVM JAR, explicit method/body, timeout and redirect policy API lead. Apache-2.0 POM lead. Requires actual compatibility, provenance, dependency and security review. |
| Cronet embedded / alternative libraries | Additional native/runtime or ecosystem burden; no demonstrated benefit for bounded WebDAV listing yet. |

Sources SRC-427..431; upstream now points to lysine-dev/okhttp; verify transfer continuity and exact publisher signing keys before adoption. Certificate-blocklist fix in 5.5.1 is a documentary lead from issue 9813, not proof of full vulnerability clearance. Direct POM declarations are not a resolved graph. AndroidX Startup may merge a provider and perform initialization; inspect before adding to app. No logging interceptor, trust-all, automatic redirects or plaintext fallback. Use one restricted client, exact request URL comparison, disable cookies/authenticator/retry and caching, no implicit credential propagation; cap body/headers/time and fail closed. Future test-only loopback must cover method/body, 207, wrong cert/host, redirect, truncated/oversized response, cancellation, no ambient credentials. Device behavior last.

Passive probe (scripts/probe_connect_candidate.py) retrieves six exact coordinates from Maven Central and Google Maven with bounded HTTPS, no redirects, executes only Python/curl and reads metadata/ZIP entries without executing downloaded code. Observes hashes and filename/license leads, not signature verification. OSV query covers the six known coordinates only; any match requires analysis; no matches do not establish safety. Must resolve actual Android variant graph, verify artifact signatures and notices, assess startup manifest and all transitive dependencies before import. No binary is retained or adopted. Actual probe CI pending.
