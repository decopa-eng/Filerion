# Draft third-party notices — FILERION runtime preparation

Status: **draft, not cleared for distribution**. 2026-12-29. Selected historical runtime JARs only; no original FILERION license assignment, endorsement, recipient delivery or release authorization. This document preserves observed attribution wording conservatively; it is not an upstream NOTICE replacement or a complete legal review.

## Kotlin Standard Library 2.4.20

Coordinate: `org.jetbrains.kotlin:kotlin-stdlib:2.4.20`.

The observed exact-version Maven POM declares Apache-2.0. The selected common/JVM source inventory also identifies third-party origins with additional license texts. [Apache License 2.0](Apache-2.0.txt).

Observed leading copyright lines from the SHA-256-pinned source archive (verbatim wording after comment delimiters):

- Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos
- Copyright 2007 Google Inc.
- Copyright 2010-2015 JetBrains s.r.o.
- Copyright 2010-2016 JetBrains s.r.o.
- Copyright 2010-2017 JetBrains s.r.o.
- Copyright 2010-2018 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
- Copyright 2010-2018 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2019 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2020 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2021 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2022 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2023 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2025 JetBrains s.r.o. and Kotlin Programming Language contributors.
- Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.

Additional origin notices as recorded in the immutable [Kotlin v2.4.20 source license inventory](https://github.com/JetBrains/kotlin/blob/890ac1d94fdb80eb85f0eeb5be5e4352df987b2f/license/README.md):

- GWT — Derived from GWT, (C) 2007-08 Google Inc. [Apache License 2.0](Apache-2.0.txt).
- ThreeTenBP — Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos. [BSD-3-Clause text](BSD-3-Clause-ThreeTenBP.txt).
- Guava — Derived from Guava's UnsignedLongs, (C) 2011 The Guava Authors. [Apache License 2.0](Apache-2.0.txt).
- Boost — Derived from boost special math functions, Copyright Eric Ford & Hubert Holin 2001. [Boost Software License 1.0](Boost-1.0.txt).

These origin notices are conservative source-level attribution leads; exact per-file license terms and packaged binary applicability are not fully established. The Boost origin is supported by the upstream inventory and exact MathJVM.kt source match; its marker was not observed by the prefix probe. The upstream compiler-only NOTICE is not asserted to apply to the stdlib.

## JetBrains Annotations 13.0

Coordinate: `org.jetbrains:annotations:13.0`.

The observed exact-version Maven POM declares Apache 2.0. [Apache License 2.0](Apache-2.0.txt).

Observed leading copyright lines from the SHA-256-pinned source archive:

- Copyright 2000-2009 JetBrains s.r.o.
- Copyright 2000-2012 JetBrains s.r.o.
- Copyright 2000-2013 JetBrains s.r.o.
- Copyright 2006 Sascha Weinreuter

## Evidence and limitations

- [Exact POM and source archive evidence](../RUNTIME-LICENSE-SOURCES-52408343297.json).
- [Completed Annotations record from partial run](../RUNTIME-ATTRIBUTION-PARTIAL-52409640340.json).
- [Successful bounded Kotlin retry](../RUNTIME-ATTRIBUTION-KOTLIN-52410532458.json).
- [Exact upstream license text identities and scope](README.md).

432 Java/Kotlin entries were inspected across the two archives. Kotlin: 416 entries, 10 prefix-only, 3 without selected leading lines; no incomplete headers reported under the implemented heuristic. Attribution line counts can overlap; they are not exclusive per-file counts. This is not a full source-license audit or source-to-binary equivalence proof. All three accompanying license texts retain their exact recorded upstream Git blob identities. Do not distribute this draft as a final notices bundle until remaining applicability, attribution completeness, exact delivery inclusion and owner release gates are resolved. The project license, independent publisher verification, complete current graph and device acceptance remain open.
