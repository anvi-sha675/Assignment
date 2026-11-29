// Renders docs: Mermaid ER diagram and state machine to SVG + PNG, and the Design Document to PDF.
// Usage (from docs/tools):  npm install && python md2html.py ../../docs/DESIGN.md design.html "Design" && node render.mjs
import { chromium } from 'playwright';
import { readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const docs = path.resolve(here, '../../docs');
const mermaidJs = readFileSync(path.join(here, 'node_modules/mermaid/dist/mermaid.min.js'), 'utf8');
const theme = {
  theme: 'base',
  themeVariables: {
    primaryColor: '#F6F4EF', primaryBorderColor: '#0E1A2B', primaryTextColor: '#0E1A2B', lineColor: '#34465F',
    fontFamily: 'Segoe UI, Arial, sans-serif', fontSize: '14px', tertiaryColor: '#FFFFFF',
  },
};

function block(md, marker) {
  const all = [...md.replace(/\r\n/g, '\n').matchAll(/```mermaid\n([\s\S]*?)```/g)].map((m) => m[1]);
  return all.find((b) => b.includes(marker));
}

const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1800, height: 1400 }, deviceScaleFactor: 2 });

async function renderDiagram(source, name) {
  await page.setContent('<html><body style="margin:0;background:#fff"><div id="d"></div></body></html>');
  await page.addScriptTag({ content: mermaidJs });
  const svg = await page.evaluate(async ({ source, theme }) => {
    // eslint-disable-next-line no-undef
    mermaid.initialize({ startOnLoad: false, ...theme, er: { useMaxWidth: false }, flowchart: { useMaxWidth: false } });
    // eslint-disable-next-line no-undef
    const { svg } = await mermaid.render('g', source);
    document.getElementById('d').innerHTML = svg;
    return svg;
  }, { source, theme });
  writeFileSync(path.join(docs, `${name}.svg`), svg);
  const el = await page.$('#d svg');
  await el.screenshot({ path: path.join(docs, `${name}.png`) });
  console.log('rendered', name);
}

const er = readFileSync(path.join(docs, 'ER_DIAGRAM.md'), 'utf8');
await renderDiagram(block(er, 'erDiagram'), 'er-diagram');
const design = readFileSync(path.join(docs, 'DESIGN.md'), 'utf8');
await renderDiagram(block(design, 'stateDiagram-v2'), 'state-machine');
await renderDiagram(block(design, 'subgraph Clients'), 'architecture');
await renderDiagram(block(design, 'participant U as CoreDataPushUtility'), 'core-push-sequence');

// Design document PDF (Mermaid rendered in place)
const html = readFileSync(path.join(here, 'design.html'), 'utf8');
await page.setContent(html, { waitUntil: 'load' });
await page.addScriptTag({ content: mermaidJs });
await page.evaluate(async (theme) => {
  // eslint-disable-next-line no-undef
  mermaid.initialize({ startOnLoad: false, ...theme });
  // eslint-disable-next-line no-undef
  await mermaid.run({ querySelector: 'pre.mermaid' });
}, theme);
await page.pdf({ path: path.join(docs, 'DESIGN.pdf'), format: 'A4', printBackground: true, margin: { top: '14mm', bottom: '14mm', left: '12mm', right: '12mm' } });
console.log('rendered DESIGN.pdf');
await browser.close();
