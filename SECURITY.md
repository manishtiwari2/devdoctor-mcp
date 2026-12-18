# Security Policy

## Reporting a vulnerability

Please use GitHub's **private vulnerability reporting** for this repository (Repository **Settings → Security → Private vulnerability reporting**). The repository maintainer should enable this feature before inviting external users. Until it is enabled, do not publish exploit details; contact the repository owner through a private channel listed on their GitHub profile. Never include live credentials, tokens, private keys, or private project data in an issue.

Supported versions: the latest published release. Security fixes are prioritized for the latest release line; older versions may require upgrading.

## Diagnostic security boundaries

DevDoctor scans untrusted local repository content. It does not execute repository scripts or Maven builds. File access is constrained to the canonical configured workspace; symbolic-link escapes are rejected. Reads and supplied log input are size-bounded. Sensitive value redaction is best-effort and is not a substitute for keeping secrets out of logs. Process metadata excludes arguments. Network probes are loopback-only. Process/port diagnostics are observational and do not stop processes or modify files.

Report any violation of these guarantees privately. Security review is ongoing; the project is an early MVP and is not yet independently audited.
