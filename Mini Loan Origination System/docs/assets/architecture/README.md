# Architecture diagrams

| File | Shows | Used by |
|---|---|---|
| [`../../architecture.svg`](../../architecture.svg) · [PNG](../../architecture.png) | The module layout: browser SPA and console over `loan-web` and `loan-core`, down to MySQL and the isolated verification schema | [03_SYSTEM_ARCHITECTURE.md](../../03_SYSTEM_ARCHITECTURE.md), [05_BACKEND_ARCHITECTURE.md](../../05_BACKEND_ARCHITECTURE.md) |

The deployment topology is drawn inline in
[21_DEPLOYMENT_GUIDE.md](../../21_DEPLOYMENT_GUIDE.md) and the frontend component tree
inline in [04_FRONTEND_ARCHITECTURE.md](../../04_FRONTEND_ARCHITECTURE.md); neither needs a
separate image.

Source: the Mermaid blocks inside those documents. Regenerate with `node tools/render.mjs`.
