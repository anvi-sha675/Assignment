/**
 * Indian number formatting done on decimal STRINGS. Amounts arrive from the API as strings
 * ("100000.00") and are never converted to JS floats, so no binary rounding can creep in.
 */

type Dec = { neg: boolean; int: string; frac: string };

function parse(value: string | number | null | undefined): Dec | null {
  if (value === null || value === undefined || value === '') return null;
  const s = String(value).trim().replace(/,/g, '');
  const m = /^(-)?(\d*)(?:\.(\d*))?$/.exec(s);
  if (!m) return null;
  return { neg: m[1] === '-', int: (m[2] || '0').replace(/^0+(?=\d)/, ''), frac: m[3] ?? '' };
}

/** Adds one to a string of digits ("0999" -> "1000"). */
function incrementDigits(d: string): string {
  const arr = d.split('');
  for (let i = arr.length - 1; i >= 0; i--) {
    if (arr[i] === '9') {
      arr[i] = '0';
    } else {
      arr[i] = String(Number(arr[i]) + 1);
      return arr.join('');
    }
  }
  return '1' + arr.join('');
}

/** Rounds to `scale` decimals, HALF_UP, on the digit string. */
export function roundDecimal(value: string | number, scale = 2): { neg: boolean; int: string; frac: string } | null {
  const d = parse(value);
  if (!d) return null;
  let frac = d.frac.padEnd(scale + 1, '0');
  const roundUp = Number(frac[scale]) >= 5;
  frac = frac.slice(0, scale);
  let int = d.int;
  if (roundUp) {
    const combined = incrementDigits(int + frac);
    int = combined.slice(0, combined.length - scale) || '0';
    frac = combined.slice(combined.length - scale);
  }
  const isZero = /^0*$/.test(int + frac);
  return { neg: d.neg && !isZero, int, frac };
}

/** "1234567" -> "12,34,567" (last three digits, then groups of two). */
export function groupIndian(int: string): string {
  if (int.length <= 3) return int;
  const last3 = int.slice(-3);
  let rest = int.slice(0, -3);
  const groups: string[] = [];
  while (rest.length > 2) {
    groups.unshift(rest.slice(-2));
    rest = rest.slice(0, -2);
  }
  if (rest) groups.unshift(rest);
  return `${groups.join(',')},${last3}`;
}

/** 100000 -> "1,00,000.00" */
export function formatIndian(value: string | number | null | undefined, scale = 2): string {
  if (value === null || value === undefined || value === '') return '';
  const r = roundDecimal(value, scale);
  if (!r) return String(value);
  return `${r.neg ? '-' : ''}${groupIndian(r.int)}${scale > 0 ? '.' + r.frac : ''}`;
}

/** "₹ 1,00,000.00" */
export function rupees(value: string | number | null | undefined): string {
  const f = formatIndian(value);
  return f ? `₹ ${f}` : '—';
}

/** Compact for chart axes: ₹ 12.5 L, ₹ 1.2 Cr (display only). */
export function rupeesCompact(value: string | number): string {
  const r = roundDecimal(value, 0);
  if (!r) return '';
  const digits = r.int;
  if (digits.length > 7) return `₹ ${digits.slice(0, -7)}.${digits.slice(-7, -6)} Cr`;
  if (digits.length > 5) return `₹ ${digits.slice(0, -5)}.${digits.slice(-5, -4)} L`;
  return `₹ ${groupIndian(digits)}`;
}

/** FOIR "46.2829" -> "46.28%" */
export function percent(value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—';
  return `${formatIndian(value, 2)}%`;
}

/** Compare two decimal strings exactly (-1, 0, 1). */
export function compareDecimal(a: string, b: string): number {
  const x = parse(a);
  const y = parse(b);
  if (!x || !y) return 0;
  if (x.neg !== y.neg) return x.neg ? -1 : 1;
  const sign = x.neg ? -1 : 1;
  const len = Math.max(x.frac.length, y.frac.length);
  const xi = x.int.padStart(40, '0') + x.frac.padEnd(len, '0');
  const yi = y.int.padStart(40, '0') + y.frac.padEnd(len, '0');
  return xi === yi ? 0 : xi > yi ? sign : -sign;
}

/** Sums decimal strings exactly (used for table totals). */
export function sumDecimals(values: Array<string | null | undefined>): string {
  let scale = 0;
  const clean = values.filter((v): v is string => !!v).map((v) => {
    const d = parse(v);
    if (d) scale = Math.max(scale, d.frac.length);
    return d;
  });
  let total = BigInt(0);
  for (const d of clean) {
    if (!d) continue;
    const n = BigInt(d.int + d.frac.padEnd(scale, '0'));
    total += d.neg ? -n : n;
  }
  const neg = total < BigInt(0);
  let s = (neg ? -total : total).toString().padStart(scale + 1, '0');
  s = scale > 0 ? `${s.slice(0, -scale)}.${s.slice(-scale)}` : s;
  return (neg ? '-' : '') + s;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** "2026-11-26" or "2026-11-26T14:05:00" -> "26 Nov 2026" */
export function formatDate(iso: string | null | undefined): string {
  if (!iso) return '—';
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso);
  if (!m) return iso;
  return `${Number(m[3])} ${MONTHS[Number(m[2]) - 1]} ${m[1]}`;
}

/** "2026-11-26T14:05:00" -> "26 Nov 2026, 14:05 IST" (timestamps are IST business time) */
export function formatDateTime(iso: string | null | undefined, withZone = true): string {
  if (!iso) return '—';
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(iso);
  if (!m) return formatDate(iso);
  return `${Number(m[3])} ${MONTHS[Number(m[2]) - 1]} ${m[1]}, ${m[4]}:${m[5]}${withZone ? ' IST' : ''}`;
}

/** Calendar days between two ISO dates (b - a). */
export function daysBetween(aIso: string, bIso: string): number {
  const a = Date.UTC(Number(aIso.slice(0, 4)), Number(aIso.slice(5, 7)) - 1, Number(aIso.slice(8, 10)));
  const b = Date.UTC(Number(bIso.slice(0, 4)), Number(bIso.slice(5, 7)) - 1, Number(bIso.slice(8, 10)));
  return Math.round((b - a) / 86_400_000);
}

/**
 * Live formatting while typing into an amount box: keeps digits and one dot, max 2 decimals,
 * and regroups the integer part Indian-style. Returns the display text and the raw value to send.
 */
export function formatAmountInput(text: string): { display: string; raw: string } {
  let cleaned = text.replace(/[^\d.]/g, '');
  const dot = cleaned.indexOf('.');
  if (dot >= 0) {
    cleaned = cleaned.slice(0, dot + 1) + cleaned.slice(dot + 1).replace(/\./g, '').slice(0, 2);
  }
  const [intPart, fracPart] = cleaned.split('.');
  const int = (intPart || '').replace(/^0+(?=\d)/, '').slice(0, 13);
  const display = (int ? groupIndian(int) : dot === 0 ? '0' : '') + (fracPart !== undefined ? '.' + fracPart : '');
  const raw = int || fracPart !== undefined ? `${int || '0'}${fracPart !== undefined && fracPart !== '' ? '.' + fracPart : ''}` : '';
  return { display, raw };
}

export function maskTail(value: string, visible = 4): string {
  return value.length <= visible ? value : '•'.repeat(value.length - visible) + value.slice(-visible);
}
