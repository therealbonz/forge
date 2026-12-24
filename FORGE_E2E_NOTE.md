# Forge E2E Process

1. Forge clones repos in an isolated non-root sandbox.
2. Edits are made via Ollama.
3. Diffs are scanned for secrets, and biometric approval is required before opening a PR.