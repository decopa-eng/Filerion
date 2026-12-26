# Candidate origin and license leads — research only

RUN-084 zero observed OSV matches. Re-download 21 exact preflight candidate JARs and 22 metadata files (including Guava POM from preflight and its module metadata), compare every SHA-256 with saved same-origin observations. Collect POM license declarations, embedded JAR license/notice file names and digests and signature markers without extraction or execution. Explicit bounded requests and archive reads, six fixture checks. Missing license declarations or text remain leads for further review, signature markers are not verified signatures. Scope excludes other 434 coordinates and does not establish independent publisher trust, licenses, redistribution rights, runtime compatibility or adoption. Actual execution pending.

RUN-086 [partial failure](CANDIDATE-ORIGIN-RUN-086-FAILURE.json): 14 complete hash-consistent observations, next POM overlong field. Retain full POM hash, omit long parsed field contents with exact UTF-8 digest and lengths, mark review-required. Seven fixtures; no admission or clearance.

RUN-088 [successful exact file evidence](CANDIDATE-ORIGIN-RUN-088.json): 43/43 matched, seven fixtures. Twelve JARs lack name leads, sixteen POMs lack direct declarations; one binary filename lead. Next [parent POM screening](CANDIDATE-LICENSE-PARENT-SCREEN.md), no clearance or adoption.
