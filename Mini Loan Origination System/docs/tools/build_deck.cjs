// Builds docs/presentation/Mini_LOS_Demo.pptx (node build_deck.js). Speaker notes carry the demo script.
const path = require('path');
const fs = require('fs');
const pptxgen = require('pptxgenjs');

const SKILL = process.env.PPTX_SKILL_DIR;
const ROOT = path.resolve(__dirname, '../..');
const DOCS = path.join(ROOT, 'docs');
const EV = path.join(DOCS, 'evidence');
const OUT_DIR = path.join(DOCS, 'presentation');
const OUT = path.join(OUT_DIR, 'Mini_LOS_Demo.pptx');
fs.mkdirSync(OUT_DIR, { recursive: true });

const THEME = {
  name: 'Sanchay LOS',
  headFontFace: 'Cambria',
  bodyFontFace: 'Calibri',
  colors: {
    dk1: '0E1A2B', lt1: 'FFFFFF', dk2: '34465F', lt2: 'F6F4EF',
    accent1: 'B7862C', accent2: '0F766E', accent3: '2F6B3A', accent4: '2C5A8C', accent5: 'A23B2A', accent6: '5B6676',
    hlink: '2C5A8C', folHlink: '5B6676',
  },
};
const HEX = { ink: '0E1A2B', paper: 'F6F4EF', line: 'E3DED3', muted: '5B6676', brass: 'B7862C', white: 'FFFFFF', ok: '2F6B3A', bad: 'A23B2A' };

const pres = new pptxgen();
pres.layout = 'LAYOUT_WIDE'; // 13.33 x 7.5
pres.theme = { headFontFace: THEME.headFontFace, bodyFontFace: THEME.bodyFontFace };
pres.title = 'Sanchay LOS - Mini Loan Origination System';
pres.author = 'Sanchay LOS project';
const C = pres.SchemeColor;

const W = 13.333;
const M = 0.6; // margin

pres.defineSlideMaster({
  title: 'DARK_TITLE',
  background: { color: HEX.ink },
  objects: [
    { placeholder: { options: { name: 'title', type: 'title', x: M, y: 2.0, w: 6.6, h: 1.7, fontSize: 44, bold: true, color: C.background1, valign: 'bottom', align: 'left', margin: 0 }, text: '' } },
    { placeholder: { options: { name: 'body', type: 'body', x: M, y: 3.85, w: 6.4, h: 1.2, fontSize: 18, color: C.background2, valign: 'top', margin: 0 }, text: '' } },
  ],
});
pres.defineSlideMaster({
  title: 'CONTENT',
  background: { color: HEX.white },
  margin: [0.5, 0.6, 0.7, 0.6],
  objects: [
    { placeholder: { options: { name: 'title', type: 'title', x: M, y: 0.35, w: W - 2 * M, h: 0.8, fontSize: 32, bold: true, color: C.text1, valign: 'middle', align: 'left', margin: 0 }, text: '' } },
    { text: { text: 'Sanchay LOS  ·  Mini Loan Origination System', options: { x: M, y: 7.0, w: 6, h: 0.3, fontSize: 10, color: C.accent6, margin: 0 } } },
  ],
  slideNumber: { x: W - M - 0.6, y: 7.0, w: 0.6, h: 0.3, fontSize: 10, color: HEX.muted, align: 'right' },
});
pres.defineSlideMaster({
  title: 'DARK_CLOSE',
  background: { color: HEX.ink },
  objects: [
    { placeholder: { options: { name: 'title', type: 'title', x: M, y: 0.5, w: W - 2 * M, h: 0.9, fontSize: 36, bold: true, color: C.background1, valign: 'middle', align: 'left', margin: 0 }, text: '' } },
  ],
  slideNumber: { x: W - M - 0.6, y: 7.0, w: 0.6, h: 0.3, fontSize: 10, color: 'B9C1CC', align: 'right' },
});

const shadow = () => ({ type: 'outer', blur: 8, offset: 2, angle: 90, color: '0E1A2B', opacity: 0.18 });
const txt = (slide, text, o) => slide.addText(text, { isTextBox: true, margin: 0, fontSize: 14, color: C.text1, valign: 'top', ...o });
const bullets = (items, o = {}) => items.map((t, i) => ({ text: t, options: { bullet: { indent: 14 }, breakLine: i < items.length - 1, paraSpaceAfter: 6, ...o } }));
function card(slide, x, y, w, h, name, fill = HEX.paper) {
  slide.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.08, fill: { color: fill }, line: { color: HEX.line, width: 0.75 }, objectName: name });
}
function numberDot(slide, x, y, n, color = C.accent1) {
  slide.addShape(pres.shapes.OVAL, { x, y, w: 0.42, h: 0.42, fill: { color }, line: { color, width: 0 }, objectName: `badge-${n}` });
  slide.addText(String(n), { x, y, w: 0.42, h: 0.42, isTextBox: true, margin: 0, align: 'center', valign: 'middle', fontSize: 14, bold: true, color: C.text1 });
}
const img = (slide, file, x, y, w, h, alt, withShadow = false) =>
  slide.addImage({ path: file, x, y, w, h, altText: alt, objectName: alt.slice(0, 40), ...(withShadow ? { shadow: shadow() } : {}) });

// 1 title
pres.addSection({ title: 'Introduction' });
let s = pres.addSlide({ masterName: 'DARK_TITLE', sectionTitle: 'Introduction' });
s.addText('Sanchay LOS', { placeholder: 'title' });
s.addText('Mini Loan Origination System: from application to core banking on one auditable trail', { placeholder: 'body' });
txt(s, 'Java 21  ·  plain JDBC  ·  MySQL 8  ·  React  ·  console app', { x: M, y: 5.6, w: 6.4, h: 0.4, fontSize: 14, color: C.accent1 });
img(s, path.join(EV, 'ui-01-dashboard.png'), 7.55, 1.55, 5.2, 3.25, 'Dashboard screenshot: live pipeline, needs-attention list, disbursement trend', true);
txt(s, 'Live dashboard, demo profile, business date 26 Nov 2026', { x: 7.55, y: 4.95, w: 5.2, h: 0.35, fontSize: 11, color: 'B9C1CC' });
s.addNotes(`Opening (1 min). Sanchay LOS takes a Personal or Education loan from capture to the core banking system. Three things to remember: every rule is enforced in the service layer and again by database constraints; every state change is one JDBC transaction with history; and everything you see can be re-proved by automated tests and the Verification Center.
Demo setup before presenting: start MySQL, then run backend\scripts\windows\run-backend.ps1 (demo profile). Open http://localhost:8080. Keep a second terminal on the console: backend\scripts\windows\run-console.ps1.`);

// 2 problem & scope
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Introduction' });
s.addText('Seven stages, one rule set, two front ends', { placeholder: 'title' });
const stages = [
  ['Draft', '5B6676', 'Loan officer'], ['Under review', 'B26B00', 'Automatic checks'], ['Credit approval', '0F766E', 'Reviewer, then credit officer'],
  ['Disbursed', '2F6B3A', 'Disbursement officer'], ['Core banking push', '2C5A8C', 'System utility'], ['Exit', '3A3A3A', 'System utility'],
];
const sw = 1.78, gap = 0.27;
stages.forEach(([name, col, who], i) => {
  const x = M + i * (sw + gap);
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y: 1.45, w: sw, h: 0.8, rectRadius: 0.08, fill: { color: col }, line: { color: col, width: 0 }, objectName: `stage-${i}` });
  s.addText(name, { x, y: 1.45, w: sw, h: 0.8, isTextBox: true, margin: 4, align: 'center', valign: 'middle', fontSize: 15, bold: true, color: C.background1 });
  txt(s, who, { x, y: 2.32, w: sw, h: 0.5, fontSize: 12, color: C.accent6, align: 'center' });
  if (i < stages.length - 1) s.addShape(pres.shapes.RIGHT_ARROW, { x: x + sw + 0.03, y: 1.73, w: gap - 0.06, h: 0.24, fill: { color: HEX.line }, line: { color: HEX.line, width: 0 }, objectName: `arrow-${i}` });
});
const cols = [
  ['Rejection paths', ['At submission: every failed rule recorded with actual vs required', 'At review: reason of 10+ characters', 'At credit approval: reason required']],
  ['Lending rules', ['Amount, tenure, minimum income per product', 'Age 21 to 60 on the business date', 'FOIR at most 50%, compared at full precision', 'One active application per customer and product']],
  ['Delivered', ['Web console for six roles, plus a console app', 'Two scheduled utilities, six SQL reports', 'Design, ER, 85 test cases, evidence, this deck']],
];
cols.forEach(([h, items], i) => {
  const x = M + i * 4.13, y = 3.1, w = 3.85, hh = 3.55;
  card(s, x, y, w, hh, `card-${h}`);
  txt(s, h, { x: x + 0.3, y: y + 0.25, w: w - 0.6, h: 0.4, fontSize: 18, bold: true, fontFace: 'Cambria' });
  txt(s, bullets(items), { x: x + 0.3, y: y + 0.8, w: w - 0.6, h: hh - 1.0, fontSize: 14 });
});
s.addNotes(`Scope (1.5 min). Walk the stages left to right. CREDIT APPROVAL is stored as status APPROVED; credit approval itself is a separate audited action that generates the Application Form, and disbursement refuses to run without it. CORE BANKING PUSH and EXIT can only be driven by the system actor.
Rejection can happen at three points; at submission we keep all failed rules, not just the first.`);

// 3 architecture
pres.addSection({ title: 'Design' });
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Design' });
s.addText('One framework-free core, two front ends', { placeholder: 'title' });
img(s, path.join(DOCS, 'architecture.png'), M, 1.5, 8.3, 3.57, 'Architecture: browser and console over loan-core services, DAOs and utilities on MySQL');
txt(s, bullets([
  'loan-core is plain Java: model, dao, service, utility; wired by hand in CoreContext',
  'Spring Boot only for HTTP, DI, security, validation, actuator',
  'Persistence: java.sql PreparedStatement, HikariCP, own TransactionManager. No JPA',
  'ArchUnit enforces the layers and that only BusinessClock reads the time',
]), { x: 9.25, y: 1.5, w: 3.5, h: 4.6, fontSize: 14 });
card(s, M, 5.4, 8.3, 1.3, 'modules-card');
txt(s, [
  { text: 'Modules  ', options: { bold: true } },
  { text: 'loan-core · loan-console · loan-web · loan-frontend (SPA packaged into the web jar: one artefact serves / and /api)' },
], { x: M + 0.3, y: 5.6, w: 7.7, h: 0.9, fontSize: 14, valign: 'middle' });
s.addNotes(`Architecture (1.5 min). The console and the web app call the same service instances, so there is exactly one implementation of every rule. Show in the IDE: CoreContext constructs the DataSource, runs Flyway, builds DAOs and services. In the web module, CoreBeans simply exposes those services as Spring beans.
Point out the ArchitectureTest: DAO never imports service, model is a leaf, no persistence frameworks, and LocalDate.now() is forbidden outside BusinessClock.`);

// 4 data model
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Design' });
s.addText('Constraints carry the rules into the database', { placeholder: 'title' });
img(s, path.join(DOCS, 'er-overview.png'), M, 1.45, 7.6, 4.67, 'ER overview: loan_application at the centre with customer, branch, disbursement, history, alerts, documents and core banking');
txt(s, 'Full ER with every column: docs/er-diagram.svg', { x: M, y: 6.3, w: 7.6, h: 0.3, fontSize: 11, color: C.accent6 });
txt(s, bullets([
  'active_key: STORED generated column + UNIQUE, so one active application per customer and product',
  'UNIQUE disbursement application_id, reference, idempotency_key',
  'UNIQUE (application_id, alert_type) and core application_id: reruns cannot duplicate',
  'CHECK: amounts > 0, statuses, PAN and mobile formats, rules min <= max',
  'Money DECIMAL(15,2); FOIR DECIMAL(9,4); JSON rule snapshot',
]), { x: 8.55, y: 1.5, w: 4.2, h: 5.0, fontSize: 14 });
s.addNotes(`Data model (1.5 min). 16 tables: the six required logical tables, NG_CORE_BANKING, and supporting tables for branches, rules, parameters, sequences, documents, users, audit and idempotency.
Demo: in a MySQL client or the console, try the direct INSERT of a second active application and show "Duplicate entry for key uk_application_active". Application numbers come from sequence_counter under SELECT FOR UPDATE, never MAX()+1.
sql/schema.sql equals Flyway V1 byte for byte; a test checks it.`);

// 5 state machine
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Design' });
s.addText('The state machine is the single source of truth', { placeholder: 'title' });
img(s, path.join(DOCS, 'state-machine.png'), M, 1.35, 5.4, 5.36, 'State machine diagram from DRAFT to EXIT with rejection paths');
s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x: 6.4, y: 1.45, w: 6.33, h: 1.75, rectRadius: 0.08, fill: { color: HEX.ink }, line: { color: HEX.ink, width: 0 }, objectName: 'sql-box' });
txt(s, 'UPDATE loan_application\n   SET status = ?, version = version + 1\n WHERE application_id = ?\n   AND status = ? AND version = ?', { x: 6.65, y: 1.6, w: 5.9, h: 1.45, fontFace: 'Courier New', fontSize: 14, color: C.background1, valign: 'middle' });
txt(s, bullets([
  'EnumMap<Status, EnumSet<Status>>; anything else throws InvalidStateTransitionException (HTTP 409)',
  'Rows locked with SELECT ... FOR UPDATE; 0 rows updated means a concurrent change: roll back, 409',
  'Only SYSTEM:CORE_DATA_PUSH may move DISBURSED to CORE_BANKING_PUSH to EXIT',
  'All 49 status pairs are tested',
]), { x: 6.4, y: 3.45, w: 6.33, h: 3.2, fontSize: 14 });
s.addNotes(`State machine (1.5 min). Show ApplicationStatus.java: the transition table and assertTransition. Every service calls it before a guarded UPDATE.
Demo (scenario 6): in the UI, open an UNDER_REVIEW application as DO.KAVYA: there is no Disburse button. Force it with curl or Swagger: 409 INVALID_STATE_TRANSITION with currentStatus UNDER_REVIEW. Editing a submitted application also returns 409.`);

// 6 rules & worked example
pres.addSection({ title: 'Integrity' });
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Integrity' });
s.addText('Exact arithmetic decides eligibility', { placeholder: 'title' });
const hdr = (t) => ({ text: t, options: { bold: true, color: HEX.white, fill: { color: HEX.ink } } });
s.addTable([
  [hdr('Rule'), hdr('Personal'), hdr('Education')],
  ['Amount', '₹50,000 to ₹5,00,000', '₹1,00,000 to ₹10,00,000'],
  ['Tenure', '12 to 60 months', '12 to 84 months'],
  ['Min income / month', '₹20,000', '₹15,000'],
  ['Rate p.a.', '12%', '10%'],
  ['Co-borrower', 'Allowed', 'Not allowed'],
  ['Max FOIR / age', '50% / 21 to 60', '50% / 21 to 60'],
], { x: M, y: 1.5, w: 6.3, colW: [2.0, 2.15, 2.15], fontSize: 14, color: HEX.ink, border: { type: 'solid', pt: 0.75, color: HEX.line }, rowH: 0.42, valign: 'middle', objectName: 'rules-table' });
txt(s, 'Rules are versioned in product_config, edited by admins with a reason, and snapshotted onto each application at submission.', { x: M, y: 4.65, w: 6.3, h: 0.8, fontSize: 13, color: C.accent6 });
txt(s, '₹8,884.88', { x: 7.3, y: 1.4, w: 5.4, h: 1.0, fontSize: 54, bold: true, fontFace: 'Cambria', color: C.text1 });
txt(s, 'EMI on ₹1,00,000 at 12% for 12 months (DECIMAL128, HALF_UP to paise)', { x: 7.3, y: 2.4, w: 5.4, h: 0.5, fontSize: 13, color: C.accent6 });
const foir = [['Obligations', 'FOIR', 'Result'], ['₹5,000.00', '46.28%', 'Pass'], ['₹6,115.12', '50.00%', 'Pass'], ['₹6,115.13', '50.0000333%', 'Fail'], ['₹6,118.12', '50.01%', 'Fail'], ['₹7,000.00', '52.95%', 'Fail']];
s.addTable(foir.map((r, i) => r.map((c, j) => (i === 0 ? hdr(c) : { text: c, options: j === 2 ? { bold: true, color: c === 'Pass' ? HEX.ok : HEX.bad } : {} }))),
  { x: 7.3, y: 3.1, w: 5.43, colW: [1.9, 2.03, 1.5], fontSize: 14, color: HEX.ink, border: { type: 'solid', pt: 0.75, color: HEX.line }, rowH: 0.4, valign: 'middle', objectName: 'foir-table' });
txt(s, 'Income ₹30,000. FOIR is compared at full precision, so 50.0000333% fails.', { x: 7.3, y: 5.65, w: 5.43, h: 0.6, fontSize: 13, color: C.accent6 });
s.addNotes(`Calculations (2 min). Scenarios 4 and 5. In the wizard (as LO.ANITA, customer Rahul Verma, Personal), type 1,00,000, 12 months, income 30,000, obligations 5,000: EMI 8,884.88, FOIR 46.28%, every rule ticks green. Change obligations to 6,115.13: FOIR fails and the message shows 50.0000333%.
The seeded drafts for Sneha Joshi (6,115.12) and Karan Malhotra (6,115.13) show the same at submission. The reference project rounded FOIR to 2 dp before comparing and wrongly passed 50.0000333%.`);

// 7 transactions
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Integrity' });
s.addText('Every state change commits fully or not at all', { placeholder: 'title' });
const tx = [
  ['Explicit JDBC transactions', 'setAutoCommit(false), work, commit(); rollback() on any exception. After-commit hooks move the Application Form PDF into place; after-rollback hooks delete the temp file.'],
  ['Locks and guarded updates', 'SELECT ... FOR UPDATE, version checks, READ COMMITTED. Two threads disbursing one loan: exactly one succeeds.'],
  ['Idempotency keys', 'Each Disburse click carries an Idempotency-Key. A retry or double click returns the same receipt; reusing a key for another request is refused.'],
  ['Proven rollback', 'Demo switch fails the next disbursement after its first insert. Status stays APPROVED, no disbursement row, no history row; the retry succeeds.'],
];
tx.forEach(([h, b], i) => {
  const x = M + (i % 2) * 6.21, y = 1.45 + Math.floor(i / 2) * 2.7, w = 5.92, hh = 2.45;
  card(s, x, y, w, hh, `tx-${i}`);
  numberDot(s, x + 0.3, y + 0.3, i + 1);
  txt(s, h, { x: x + 0.9, y: y + 0.3, w: w - 1.2, h: 0.45, fontSize: 18, bold: true, fontFace: 'Cambria', valign: 'middle' });
  txt(s, b, { x: x + 0.3, y: y + 0.95, w: w - 0.6, h: hh - 1.15, fontSize: 16 });
});
s.addNotes(`Transactions (2 min). Scenario 9 live: as ADMIN open Admin > Fault injection and click "Fail next disbursement". As DO.KAVYA disburse Priya Kulkarni's loan after credit approval: the toast shows FAULT_INJECTED. Open the application: still Credit Approval, Documents has no receipt, History has no DISBURSE row. Disburse again: success.
Scenario 8: in the demo profile, type a manual reference already used: 409 DUPLICATE_REFERENCE. Disburse twice: 409 ALREADY_DISBURSED.`);

// 8 utilities
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Integrity' });
s.addText('Background utilities are safe to run again', { placeholder: 'title' });
const util = [
  ['Overdue Review', 'Daily at 09:00 IST on a ScheduledExecutorService; Run Now calls the same method', [
    'UNDER_REVIEW waiting more than 2 calendar days (business date) is overdue',
    'One REVIEW_OVERDUE alert per application via UNIQUE key; status never changes',
    'pending_reviews_yyyyMMdd.csv: BOM, RFC 4180, masked mobile, atomic move',
    'ReentrantLock + MySQL GET_LOCK: a parallel run is SKIPPED',
  ]],
  ['CoreDataPush', 'scheduleWithFixedDelay every 15 s, plus Run Now', [
    'Tx 1 claims DISBURSED rows FOR UPDATE SKIP LOCKED into CORE_BANKING_PUSH',
    'Tx 2 inserts into NG_CORE_BANKING idempotently, verifies, moves to EXIT',
    'Failure: roll back, count attempt, back off, retry next cycle',
    'Crash after the core insert: next run only moves to EXIT, no duplicate',
  ]],
];
util.forEach(([h, sub, items], i) => {
  const x = M + i * 6.21, y = 1.45, w = 5.92, hh = 3.95;
  card(s, x, y, w, hh, `util-${i}`);
  txt(s, h, { x: x + 0.3, y: y + 0.25, w: w - 0.6, h: 0.45, fontSize: 20, bold: true, fontFace: 'Cambria' });
  txt(s, sub, { x: x + 0.3, y: y + 0.72, w: w - 0.6, h: 0.5, fontSize: 13, color: C.accent6 });
  txt(s, bullets(items), { x: x + 0.3, y: y + 1.3, w: w - 0.6, h: hh - 1.45, fontSize: 14 });
});
[['2 → 0 → 0', 'new alerts on three runs'], ['0', 'missing core records'], ['0', 'duplicate core records'], ['1', 'alert from 4 parallel runs']].forEach(([n, l], i) => {
  const x = M + i * 3.1;
  txt(s, n, { x, y: 5.6, w: 2.9, h: 0.65, fontSize: 30, bold: true, fontFace: 'Cambria', color: C.accent1 });
  txt(s, l, { x, y: 6.25, w: 2.9, h: 0.4, fontSize: 12, color: C.accent6 });
});
s.addNotes(`Utilities (2 min). Scenario 10: the seed has Ananya Reddy submitted 2 days before the business date and Vikram Singh 3 days before. Utilities > Run utility now: 1 new alert (Vikram), CSV shows 2 No and 3 Yes. Scenario 11: run again: 0 new alerts.
CoreDataPush: the heartbeat dot in the top bar is green while it runs. Core Banking page: reconciliation Missing 0, Duplicates 0. Crash recovery is covered by UtilitiesIntegrationTest#crashAfterCoreInsert.`);

// 9 reports
pres.addSection({ title: 'Features' });
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Features' });
s.addText('Six reports, one SQL file, every value bound', { placeholder: 'title' });
const reps = [['R1', 'Application register', 'filters, pagination, totals'], ['R2', 'Pipeline', 'product x status, branch x product'], ['R3', 'Disbursements', 'daily, monthly, FY quarter; by branch'],
  ['R4', 'Overdue reviews', 'more than 2 days vs business date'], ['R5', 'No disbursement', 'NOT EXISTS, each customer once'], ['R6', 'Repeat applicants', 'GROUP BY ... HAVING COUNT(*) > 1']];
reps.forEach(([code, name, desc], i) => {
  const x = M + (i % 2) * 3.05, y = 1.45 + Math.floor(i / 2) * 1.55, w = 2.85, hh = 1.38;
  card(s, x, y, w, hh, `report-${code}`);
  txt(s, code, { x: x + 0.2, y: y + 0.15, w: 0.7, h: 0.4, fontSize: 16, bold: true, color: C.accent1, fontFace: 'Cambria' });
  txt(s, name, { x: x + 0.75, y: y + 0.15, w: w - 0.9, h: 0.4, fontSize: 15, bold: true });
  txt(s, desc, { x: x + 0.2, y: y + 0.65, w: w - 0.4, h: 0.65, fontSize: 13, color: C.accent6 });
});
img(s, path.join(EV, 'ui-14-view-sql.png'), 6.85, 1.45, 5.88, 3.68, 'Reports page with the View SQL drawer showing the parameterised query', true);
txt(s, bullets(['sql/reports.sql is loaded at start using @REPORT / @PARAMS / @SORT markers', 'CSV with BOM and Indian amounts, Excel, print; exports are audited']), { x: 6.85, y: 5.35, w: 5.88, h: 1.3, fontSize: 14 });
s.addNotes(`Reports (1.5 min). Open Reports > R2a: stacked bar chart and totals row. Click View SQL: the exact query from sql/reports.sql and the bound parameter values in order. Show R5 (NOT EXISTS) and R6 (HAVING) SQL in the file. Export CSV and open it in Excel: amounts in 1,00,000.00 format, TOTAL row.
Console: menu 6 runs the same reports with prompts and can save a CSV.`);

// 10 security
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Features' });
s.addText('Six roles, maker-checker, nothing trusted from the browser', { placeholder: 'title' });
const Y = '✓', N = '';
const roleRows = [['Capability', 'LO', 'RV', 'CO', 'DO', 'AU', 'AD'],
  ['Create customers, drafts; submit', Y, N, N, N, N, N], ['Approve / reject review', N, Y, N, N, N, N], ['Credit approval / rejection', N, N, Y, N, N, N],
  ['Disburse', N, N, N, Y, N, N], ['Reveal full KYC (audited)', N, N, Y, N, Y, N], ['Rules, business date, users', N, N, N, N, N, Y], ['Read everything', Y, Y, Y, Y, Y, Y]];
s.addTable(roleRows.map((r, i) => r.map((c, j) => (i === 0 ? hdr(c) : { text: c, options: j > 0 ? { align: 'center', bold: true, color: HEX.ok } : {} }))),
  { x: M, y: 1.5, w: 7.2, colW: [3.3, 0.65, 0.65, 0.65, 0.65, 0.65, 0.65], fontSize: 14, color: HEX.ink, border: { type: 'solid', pt: 0.75, color: HEX.line }, rowH: 0.44, valign: 'middle', objectName: 'rbac-table' });
txt(s, 'Maker-checker: the maker cannot review; the reviewer cannot credit-approve; the disburser took no earlier part.', { x: M, y: 5.3, w: 7.2, h: 0.8, fontSize: 14, bold: true });
txt(s, bullets([
  'Session cookie HttpOnly, SameSite=Strict; BCrypt 12; lockout after 5 failures for 15 minutes; rate-limited login',
  'CSRF cookie-to-header; CSP without inline scripts; HSTS; frame-ancestors none',
  'Validation in three layers: Zod, Bean Validation, services',
  'Aadhaar AES-256-GCM at rest; PAN, mobile, Aadhaar masked everywhere',
]), { x: 8.2, y: 1.5, w: 4.53, h: 5.0, fontSize: 14 });
s.addNotes(`Security (1.5 min). Sign in as LO.ANITA: Review, Credit and Disbursement are not in the rail. Submit an application as LO.ANITA; as a user who is both maker and reviewer the API returns 403 MAKER_CHECKER_VIOLATION (WebSecurityTest). Wrong password five times on a test user: account locked, visible in Audit Log. Duplicate mobile (scenario 3): create a customer with 9876500010: the card names Aarav Sharma and his active application and links to both.`);

// 11 UI walkthrough
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Features' });
s.addText('Built for people who process many files a day', { placeholder: 'title' });
const shots = [['ui-02-wizard-live-assessment.png', 'Wizard with live EMI, FOIR and rule checklist'], ['ui-04-review-queue.png', 'Review queue with ageing badges'], ['ui-07-disburse-confirm.png', 'Disburse: locked amount, typed confirmation'],
  ['ui-11-rejected-at-submission.png', 'Rejected: every failed rule'], ['ui-10-history-timeline.png', 'Stage tracker and audit timeline'], ['ui-09-core-banking-reconciliation.png', 'Core banking reconciliation']];
shots.forEach(([f, cap], i) => {
  const x = M + (i % 3) * 4.11, y = 1.35 + Math.floor(i / 3) * 2.85, w = 3.88, h = 2.43;
  img(s, path.join(EV, f), x, y, w, h, cap, true);
  txt(s, cap, { x, y: y + h + 0.06, w, h: 0.3, fontSize: 12, color: C.accent6 });
});
s.addNotes(`UI tour (2 min). Ink rail filtered by role, business-date badge (amber when overridden), environment badge, CoreDataPush heartbeat, Ctrl+K command palette for customers, mobiles and application numbers. Amounts in IBM Plex Mono with Indian grouping. Every list has skeletons, empty and error states, URL-synced filters. Print views exist for the Application Form, receipts and reports.
Happy path live: LO.ANITA wizard > submit; RV.MEERA approve; CO.FARHAN submit credit approval (form appears in Documents); DO.KAVYA disburse with the last 4 digits; ADMIN Run CoreDataPush: History shows CORE_PUSH_CLAIM and CORE_PUSH_COMPLETE, status Exit.`);

// 12 verification
pres.addSection({ title: 'Quality' });
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Quality' });
s.addText('All 14 demonstration scenarios pass, automatically', { placeholder: 'title' });
const scen = [['S01', 'Product min / max boundaries'], ['S02', 'Ages 20, 21, 60, 61; future DOB'], ['S03', 'Duplicate mobile, one active application'], ['S04', 'Worked EMI ₹8,884.88'], ['S05', 'FOIR 50.00% pass, 50.0000333% fail'],
  ['S06', 'Invalid state transitions'], ['S07', 'Application Form on credit approval'], ['S08', 'Duplicate reference, repeat, wrong status'], ['S09', 'Controlled failure, full rollback'], ['S10', 'Reviews waiting 2 and 3 days'],
  ['S11', 'Utilities rerun safely'], ['S12', 'Persistence after restart'], ['S13', 'Missing rejection reason'], ['S14', 'Education with co-borrower']];
const half = (arr) => arr.map(([id, t]) => [{ text: id, options: { bold: true, fontFace: 'Courier New' } }, t, { text: 'PASS', options: { bold: true, color: HEX.ok } }]);
[scen.slice(0, 7), scen.slice(7)].forEach((part, k) => s.addTable([[hdr('ID'), hdr('Scenario'), hdr('Result')], ...half(part)],
  { x: M + k * 4.15, y: 1.45, w: 3.95, colW: [0.65, 2.45, 0.85], fontSize: 13, color: HEX.ink, border: { type: 'solid', pt: 0.75, color: HEX.line }, rowH: 0.52, valign: 'middle', objectName: `scenario-table-${k}` }));
[['170', 'core unit + MySQL integration tests'], ['25', 'web security tests (MockMvc)'], ['4', 'Playwright end-to-end flows'], ['91%', 'line coverage, service and dao']].forEach(([n, l], i) => {
  const y = 1.45 + i * 1.28;
  txt(s, n, { x: 9.15, y, w: 3.6, h: 0.65, fontSize: 32, bold: true, fontFace: 'Cambria', color: C.accent1 });
  txt(s, l, { x: 9.15, y: y + 0.65, w: 3.6, h: 0.4, fontSize: 13, color: C.accent6 });
});
txt(s, 'Verification Center runs them on an isolated los_verify schema and writes HTML evidence.', { x: M, y: 5.85, w: 8.2, h: 0.6, fontSize: 13, color: C.accent6 });
s.addNotes(`Verification (2 min). As ADMIN open Verification and click Run all scenarios. It drops and recreates los_verify, runs every scenario with a fixed clock on 26 Nov 2026, and shows expected vs actual plus the application_history rows. Live data is untouched. The evidence HTML lands in docs/evidence with a timestamp.
Same scenarios exist as JUnit integration tests (ScenarioIntegrationTest, UtilitiesIntegrationTest) and in the console under 9 > 2. The Test Case Document lists 85 cases with the test that proves each.`);

// 13 deployment
s = pres.addSlide({ masterName: 'CONTENT', sectionTitle: 'Quality' });
s.addText('One command to run, one pipeline to trust', { placeholder: 'title' });
const box = (x, y, w, h, title, sub, fill, color, name) => {
  s.addShape(pres.shapes.ROUNDED_RECTANGLE, { x, y, w, h, rectRadius: 0.08, fill: { color: fill }, line: { color: HEX.ink, width: 1 }, objectName: name });
  txt(s, title, { x: x + 0.15, y: y + 0.12, w: w - 0.3, h: 0.4, fontSize: 15, bold: true, color, align: 'center' });
  txt(s, sub, { x: x + 0.15, y: y + 0.55, w: w - 0.3, h: h - 0.65, fontSize: 12, color, align: 'center' });
};
box(M, 2.1, 2.4, 1.3, 'reverse proxy', 'TLS (optional)', HEX.paper, HEX.ink, 'box-nginx');
box(3.6, 2.1, 2.9, 1.3, 'web jar', 'Java 21, UI + API, actuator health', HEX.ink, HEX.white, 'box-app');
box(7.2, 1.45, 2.6, 1.2, 'MySQL 8', 'utf8mb4, Asia/Kolkata', HEX.paper, HEX.ink, 'box-mysql');
box(7.2, 2.85, 2.6, 1.2, 'data/', 'Application Form PDFs, CSV exports', HEX.paper, HEX.ink, 'box-volumes');
s.addShape(pres.shapes.RIGHT_ARROW, { x: 3.07, y: 2.62, w: 0.45, h: 0.26, fill: { color: HEX.line }, line: { color: HEX.line, width: 0 }, objectName: 'arr-1' });
s.addShape(pres.shapes.RIGHT_ARROW, { x: 6.6, y: 2.62, w: 0.5, h: 0.26, fill: { color: HEX.line }, line: { color: HEX.line, width: 0 }, objectName: 'arr-2' });
card(s, M, 4.4, 9.2, 2.25, 'run-card');
txt(s, 'java -jar sanchay-los.jar', { x: M + 0.3, y: 4.6, w: 8.6, h: 0.45, fontFace: 'Courier New', fontSize: 18, bold: true });
txt(s, bullets(['Profiles: dev, demo (seed data, demo users, fault injection, Verification Center, Swagger), prod', 'Secrets only from the environment (.env.example committed, .env ignored)', 'Actuator health includes the database and the CoreDataPush heartbeat']), { x: M + 0.3, y: 5.15, w: 8.6, h: 1.4, fontSize: 14 });
txt(s, 'CI (GitHub Actions)', { x: 10.2, y: 1.45, w: 2.55, h: 0.45, fontSize: 18, bold: true, fontFace: 'Cambria' });
txt(s, bullets(['Build, unit and MySQL integration tests', 'JaCoCo gate 85%', 'Frontend lint, typecheck, tests', 'Playwright on the web jar', 'Restart persistence check', 'OWASP dependency check']), { x: 10.2, y: 2.0, w: 2.55, h: 4.6, fontSize: 14 });
s.addNotes(`Deployment (1 min). Scenario 12: stop and restart the app, sign in again: customers, applications, alerts and utility runs are all still there (MySQL and the data folder). CI repeats this check automatically after the Playwright run. For prod: SPRING_PROFILES_ACTIVE=prod, KYC_ENC_KEY required, Secure cookies, JSON logs, no Swagger, no demo data.`);

// 14 learnings
pres.addSection({ title: 'Close' });
s = pres.addSlide({ masterName: 'DARK_CLOSE', sectionTitle: 'Close' });
s.addText('What we learned, what comes next', { placeholder: 'title' });
const close = [
  ['Learnings', ['Put each rule in one place, then add a database constraint behind it', 'Compare money and ratios at full precision; round only for display', 'Make every background job safe to rerun before scheduling it', 'Prove rollback with a switch and a test, not a claim']],
  ['Next steps', ['Bureau and bank-statement integration for income and obligations', 'Document upload and checklist per product', 'Real payment rail with maker-checker on the transfer', 'Partition history and audit tables; read replica for reports']],
];
close.forEach(([h, items], i) => {
  const x = M + i * 6.21;
  txt(s, h, { x, y: 1.75, w: 5.9, h: 0.5, fontSize: 22, bold: true, fontFace: 'Cambria', color: C.accent1 });
  txt(s, bullets(items, { color: 'F6F4EF' }), { x, y: 2.4, w: 5.9, h: 3.8, fontSize: 16, color: C.background1 });
});
txt(s, 'Questions', { x: M, y: 6.3, w: 6, h: 0.5, fontSize: 18, color: 'B9C1CC' });
s.addNotes(`Close (1 min). Summarise: one rule set enforced in services and constraints; explicit transactions with proven rollback; utilities safe to rerun; every scenario reproducible in tests, the console and the Verification Center. Invite questions; keep the app open on the Verification Center for follow-ups.`);

(async () => {
  await pres.writeFile({ fileName: OUT });
  const { applyTheme } = require(path.join(SKILL, 'scripts', 'apply_theme.js'));
  await applyTheme(OUT, THEME);
  console.log('wrote', OUT);
})();
