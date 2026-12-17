# Preserve the installed Warzone website signer

- Baseline: fork main `53e2ca8` has only the environment signer. A separately reviewed version must preserve the installed binary's file-key policy, wire contract and schedule without reading or changing any deployed secret or attempting an ingest.
- Verify lineage from Git and locally saved artifacts. If the hardened source cannot be located, reconstruct the smallest source slice from the exact class instructions; compare compiled bytes against both reference classes.
- Test a dedicated, bounded key file, absent-file environment fallback, invalid-file fail-closed behavior, destination pinning and signed in-memory ingest. Perform no real network requests from the fixture.
- Use an immutable scratch build to combine with #13, #14 and #15 without merging or staging. Record hashes, automatic tests and independent website-ingest coverage; runtime and release approvals remain separate.
