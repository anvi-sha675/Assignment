# Workflow diagrams

| File | Shows | Used by |
|---|---|---|
| [`../../state-machine.svg`](../../state-machine.svg) · [PNG](../../state-machine.png) | The seven application statuses and every legal transition, including the two system-only ones | [12_LOAN_WORKFLOW.md](../../12_LOAN_WORKFLOW.md) |
| [`../../core-push-sequence.svg`](../../core-push-sequence.svg) · [PNG](../../core-push-sequence.png) | The two-phase CoreDataPush: durable claim, then per-record idempotent insert, verification and `EXIT` | [12_LOAN_WORKFLOW.md](../../12_LOAN_WORKFLOW.md), [13_BUSINESS_LOGIC.md](../../13_BUSINESS_LOGIC.md) |

The submit, review, credit-approval and disbursement sequences are drawn inline in
[12_LOAN_WORKFLOW.md](../../12_LOAN_WORKFLOW.md); they are short enough not to need a
separate image.

Source: the Mermaid blocks in those documents. Regenerate with `node tools/render.mjs`.
