# Optional local intelligence contract — research proposal

No AI required for normal file management. OCR explicit user request or separately opted-in bounded indexing, default disabled. Deterministic filename/content search and exact hashing independently available. Similarity and semantic suggestions uncertain, never deletion/overwrite authority.

| Candidate | Benefit / constraint | Disposition |
|---|---|---|
| SQLite/metadata and exact hash | Small deterministic baseline, no OCR | Mandatory fallback |
| Tesseract fast/best | Turkish + English models pinned by tree, Apache-2.0 root and README; native engine, Leptonica/wrapper and ABI review pending | Optional open-source candidate |
| ML Kit OCR | Turkish/English documented; bundled vs GMS download; vendor states local content processing but collects metrics | Conditional privacy/terms/availability review |
| LiteRT | Task-specific embeddings, delegate/CPU fallback, separate model licenses | Deferred until benefit measured |
| Gemini Nano/AICore | Device/model-specific generative capability | Deferred; no required LLM/cloud fallback |

Raw tree bytes, not compressed APK or RAM:
| Family | Turkish | English | Total | Total MiB |
|---|---:|---:|---:|---:|
| fast | 4550554 | 4113088 | 8663642 | 8.26 |
| best | 7456265 | 15400601 | 22856866 | 21.80 |

Fast/best are upstream design labels, not measured accuracy. Model bytes not downloaded; exact engine/data compatibility, notices, SHA-256, distribution and runtime dependencies pending. Verify trusted manifest and size/hash before load, bound parser; no arbitrary model files by default. Explicit optional install/removal, derivative index invalidation. Scope by profile/grant/provider/object/version/model. No vault plaintext OCR persistence by default. Treat document text as untrusted data, not executable instructions. Network disabled for inference, no silent cloud fallback; exclude unacceptable telemetry or opaque downloads. Actual SDK privacy validation required.

WP-02/06/11: synthetic Turkish/English printed scans, diacritics, rotation, noise, mixed languages, low contrast; character/word error rate, latency, peak PSS, energy, installed/optional model bytes, offline cold availability, no GMS, accelerator fallback, cancellation, revoke, stale source, wrong hash, prompt-like document text, false similarity/no mutation. Opt-in, current grant/version, verified model, budget and local-only policy required. Defer if resources/privacy fail. No actual inference or selected model.
