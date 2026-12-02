# Database diagrams

| File | Shows | Used by |
|---|---|---|
| [`../../er-diagram.svg`](../../er-diagram.svg) · [PNG](../../er-diagram.png) | The full physical schema: all sixteen tables with every column, key and generated column | [07_ER_DIAGRAM.md](../../07_ER_DIAGRAM.md), [08_DATA_DICTIONARY.md](../../08_DATA_DICTIONARY.md) |
| [`../../er-overview.png`](../../er-overview.png) | A condensed entity map — tables and relationships only, no columns. Readable on a slide | [06_DATABASE_DESIGN.md](../../06_DATABASE_DESIGN.md), the presentation deck |

The authoritative schema is [`../../../backend/sql/schema.sql`](../../../backend/sql/schema.sql),
which is kept byte-identical with the Flyway migration `V1__schema.sql`;
`ReportDefinitionsTest#schemaFilesInSync` fails the build if the two drift apart. The
diagrams are generated from the Mermaid source in
[07_ER_DIAGRAM.md](../../07_ER_DIAGRAM.md), so after a schema change regenerate them with
`node tools/render.mjs` and `node tools/er-overview.mjs`.
