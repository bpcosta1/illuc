# Web work

- Start at [App.tsx](src/App.tsx) and follow the relevant view into components and helpers. Use the [API client](src/api/client.ts) and follow [API changes](README.md#api-changes) to regenerate types. Keep generated output free of hand edits.
- Reuse shared controls, [tokens](src/styles/tokens.css), and [motion primitives](src/styles/motion.css). Use Tailwind CSS v4 utilities (configured incrementally in [tailwind.css](src/styles/tailwind.css)) for new or refactored components instead of expanding legacy stylesheets. Check narrow and wide layouts, both themes, keyboard navigation and focus after dismissing a dialog. For trip edits, preserve drafts and active selection on failed requests.
- Put behavior tests near the code. Run the [web checks](../CONTRIBUTING.md#build-and-test). For map or navigation work, rebuild before the [browser suites](../CONTRIBUTING.md#integration-checks). Keep map fixtures deterministic and inspect captures for clipping and overlap.
