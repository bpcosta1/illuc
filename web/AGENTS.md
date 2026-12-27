# Web work

- Start at [App.tsx](src/App.tsx) and follow the relevant view into components and helpers. Use the [API client](src/api/client.ts) and follow [API changes](README.md#api-changes) to regenerate types. Keep generated output free of hand edits.
- Reuse shared controls and [tokens](src/styles/tokens.css). Check narrow and wide layouts, both themes, keyboard navigation and focus after dismissing a dialog. For trip edits, preserve drafts and active selection on failed requests.
- Put behavior tests near the code. Run the [web checks](../CONTRIBUTING.md#build-and-test). For map or navigation work, rebuild before the [browser suites](../CONTRIBUTING.md#integration-checks). Keep map fixtures deterministic and inspect captures for clipping and overlap.
