// Relationship-only ER overview for the presentation (node er-overview.mjs)
import { chromium } from 'playwright';
import { readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url));
const docs = path.resolve(here, '../../docs');
const src = `erDiagram
  branch ||--o{ loan_application : "branch_code"
  customer ||--o{ loan_application : "customer_id"
  loan_application ||--o| disbursement : "UK application_id"
  loan_application ||--o{ application_history : "audit trail"
  loan_application ||--o{ system_alerts : "UK app + type"
  loan_application ||--o| ng_core_banking : "UK application_id"
  loan_application ||--o{ application_document : "Application Form"
  customer ||--o{ ng_core_banking : "customer_id"
  branch ||--o{ disbursement : "branch_code"
  app_user ||--o{ app_user_role : "roles"`;
const js = readFileSync(path.join(here, 'node_modules/mermaid/dist/mermaid.min.js'), 'utf8');
const b = await chromium.launch();
const p = await b.newPage({ deviceScaleFactor: 2, viewport: { width: 1600, height: 1200 } });
await p.setContent('<div id="d"></div>');
await p.addScriptTag({ content: js });
await p.evaluate(async (src) => {
  mermaid.initialize({ startOnLoad: false, theme: 'base', themeVariables: { primaryColor: '#F6F4EF', primaryBorderColor: '#0E1A2B', lineColor: '#34465F', fontFamily: 'Segoe UI, Arial', fontSize: '15px' } });
  const { svg } = await mermaid.render('g', src);
  document.getElementById('d').innerHTML = svg;
}, src);
await (await p.$('#d svg')).screenshot({ path: path.join(docs, 'er-overview.png') });
await b.close();
console.log('er-overview.png');
