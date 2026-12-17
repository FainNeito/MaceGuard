# Warzone website signer compatibility

## Scope and behavior

- **MG-WZ-WEBSITE-KEY:** The opt-in Warzone website exporter shall preserve the dedicated deployed key-file policy without changing the signed payload, public feed, enabled default, schedule settings, or environment fallback.
- A present `warzone-signing.key` takes precedence. It must be a regular file, must not be a symbolic link, must contain at most 4,096 bytes, and is usable only for `https://enthusia.info/api/community/ingest` with no explicit port, query, credentials or fragment. Its UTF-8 value is trimmed and must contain at least 32 characters.
- The configured environment variable is consulted only when the file is absent. A present but unusable file must not fall back. When settings or key resolution fail, publishing is not scheduled. Logs describe the state without printing the secret. No key is included or created by this change.
- Signed body, nonce, timestamps, headers, timeouts, redirect rules, public duel filtering and HTTP scheduling remain as in the installed exporter.

## Lineage and verification

The fork's `1d5a4f0` is an earlier signer implementation, not the hardened source of the installed JAR. The original hardened source commit was not identified. This patch reconstructs that behavior from the installed class instructions. With JDK 21, both changed class entries match the installed JAR byte for byte, as do the other two website classes. The bundled settings differ only by line endings. The standalone reconstruction has no other normalized differences from the installed JAR.

- A clean Maven verification exercised key precedence, a child JVM with isolated fixture environment, allowed-file and validation bounds, no environment fallback on invalid files, and the independent wire signature. Windows lacks symbolic-link creation privileges for the local test; CI should exercise that case on Linux.
- The website's `c68b624` producer verifier ran against both the installed and reconstructed binaries, with the unchanged H2 team-duel fixture and a second variant using a fake file key. Its actual in-memory SQLite ingest accepted valid signatures, rejected the replay, and published identical sanitized results. No HTTP requests were sent or real keys read.
- Keep this independent of Cart cover, UI and ignition changes. The local contract and byte comparisons do not prove a live publishing run, production key accessibility, or actual release approval. Before staging, repeat them for the exact reviewed merge and validate deployed companion compatibility and runtime separately.
