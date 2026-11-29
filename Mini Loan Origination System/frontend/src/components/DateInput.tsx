import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type Ref } from 'react';
import { createPortal } from 'react-dom';
import { CalendarDays, ChevronLeft, ChevronRight } from 'lucide-react';
import s from './DateInput.module.css';
import { Select, cx, ui } from './ui';

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const WEEKDAYS = ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'];

type Ymd = { y: number; m: number; d: number }; // m is 0-11

const pad = (n: number) => String(n).padStart(2, '0');
const toIso = (v: Ymd) => `${v.y}-${pad(v.m + 1)}-${pad(v.d)}`;
const toDisplay = (v: Ymd | null) => (v ? `${pad(v.d)}/${pad(v.m + 1)}/${v.y}` : '');
const fromDate = (dt: Date): Ymd => ({ y: dt.getFullYear(), m: dt.getMonth(), d: dt.getDate() });
const today = () => fromDate(new Date());
const same = (a: Ymd | null, b: Ymd | null) => !!a && !!b && a.y === b.y && a.m === b.m && a.d === b.d;
const before = (a: Ymd, b: Ymd) => toIso(a) < toIso(b);
const addDays = (v: Ymd, n: number) => fromDate(new Date(v.y, v.m, v.d + n));
function addMonths(v: Ymd, n: number): Ymd {
  const last = new Date(v.y, v.m + n + 1, 0).getDate();
  return fromDate(new Date(v.y, v.m + n, Math.min(v.d, last)));
}

function parseIso(v: string | null | undefined): Ymd | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(v ?? '');
  if (!m) return null;
  const out = { y: +m[1], m: +m[2] - 1, d: +m[3] };
  return same(fromDate(new Date(out.y, out.m, out.d)), out) ? out : null;
}

/** Accepts dd/mm/yyyy (also with - or .), the way dates are written on Indian forms, and pasted ISO yyyy-mm-dd. */
function parseTyped(t: string): Ymd | null {
  const v = t.trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(v)) return parseIso(v);
  const m = /^(\d{1,2})[/.-](\d{1,2})[/.-](\d{4})$/.exec(v);
  return m ? parseIso(`${m[3]}-${pad(+m[2])}-${pad(+m[1])}`) : null;
}

type DateInputProps = {
  id?: string;
  value: string;
  onChange: (iso: string) => void;
  onBlur?: () => void;
  min?: string;
  max?: string;
  invalid?: boolean;
  inputRef?: Ref<HTMLInputElement>;
  'aria-describedby'?: string;
};

/** Typed dd/mm/yyyy field with a themed calendar popup. Value in and out is ISO yyyy-mm-dd ('' when empty). */
export function DateInput({ id, value, onChange, onBlur, min, max, invalid, inputRef, 'aria-describedby': describedBy }: DateInputProps) {
  const selected = parseIso(value);
  const minD = parseIso(min);
  const maxD = parseIso(max);
  const outside = (v: Ymd) => (!!minD && before(v, minD)) || (!!maxD && before(maxD, v));
  const clamp = (v: Ymd) => (minD && before(v, minD) ? minD : maxD && before(maxD, v) ? maxD : v);

  const [text, setText] = useState(toDisplay(selected));
  const [editing, setEditing] = useState(false);
  const [open, setOpen] = useState(false);
  const [cursor, setCursor] = useState<Ymd>(() => selected ?? clamp(today()));
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);
  const fieldRef = useRef<HTMLDivElement>(null);
  const popRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const focusCursor = useRef(false);

  useEffect(() => {
    if (!editing) setText(toDisplay(parseIso(value)));
  }, [value, editing]);

  const close = (returnFocus: boolean) => {
    setOpen(false);
    setPos(null);
    if (returnFocus) buttonRef.current?.focus();
  };
  const openPicker = () => {
    setCursor(selected ?? clamp(today()));
    focusCursor.current = true;
    setOpen(true);
  };
  const pick = (v: Ymd | null) => {
    onChange(v ? toIso(v) : '');
    onBlur?.();
    close(true);
  };

  // fixed positioning so drawers and cards with overflow never clip the calendar
  useLayoutEffect(() => {
    if (!open) return;
    const place = () => {
      const r = fieldRef.current?.getBoundingClientRect();
      const h = popRef.current?.offsetHeight ?? 360;
      const w = popRef.current?.offsetWidth ?? 304;
      if (!r) return;
      const below = r.bottom + 6 + h <= window.innerHeight - 8;
      setPos({ top: below ? r.bottom + 6 : Math.max(8, r.top - 6 - h), left: Math.max(8, Math.min(r.left, window.innerWidth - w - 8)) });
    };
    place();
    window.addEventListener('resize', place);
    window.addEventListener('scroll', place, true);
    return () => {
      window.removeEventListener('resize', place);
      window.removeEventListener('scroll', place, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const h = (e: MouseEvent) => {
      const t = e.target as Node;
      if (!fieldRef.current?.contains(t) && !popRef.current?.contains(t)) {
        setOpen(false);
        setPos(null);
      }
    };
    document.addEventListener('mousedown', h);
    return () => document.removeEventListener('mousedown', h);
  }, [open]);

  // the popup is hidden until it has been positioned; focusing before that silently fails
  useEffect(() => {
    if (open && pos && focusCursor.current) {
      focusCursor.current = false;
      popRef.current?.querySelector<HTMLButtonElement>('[data-cursor="true"]')?.focus();
    }
  });

  const move = (next: Ymd) => {
    focusCursor.current = true;
    setCursor(clamp(next));
  };
  const onGridKey = (e: KeyboardEvent<HTMLDivElement>) => {
    const dow = new Date(cursor.y, cursor.m, cursor.d).getDay();
    const map: Record<string, () => Ymd> = {
      ArrowLeft: () => addDays(cursor, -1),
      ArrowRight: () => addDays(cursor, 1),
      ArrowUp: () => addDays(cursor, -7),
      ArrowDown: () => addDays(cursor, 7),
      PageUp: () => addMonths(cursor, e.shiftKey ? -12 : -1),
      PageDown: () => addMonths(cursor, e.shiftKey ? 12 : 1),
      Home: () => addDays(cursor, -dow),
      End: () => addDays(cursor, 6 - dow),
    };
    if (map[e.key]) {
      e.preventDefault();
      move(map[e.key]());
    }
  };

  const first = { y: cursor.y, m: cursor.m, d: 1 };
  const start = addDays(first, -new Date(cursor.y, cursor.m, 1).getDay());
  const cells = Array.from({ length: 42 }, (_, i) => addDays(start, i));
  const now = today();
  const yearFrom = minD?.y ?? 1940;
  const yearTo = maxD?.y ?? now.y + 10;
  const years = Array.from({ length: Math.max(1, yearTo - yearFrom + 1) }, (_, i) => yearFrom + i);
  const typedInvalid = editing && text.trim() !== '' && !parseTyped(text);
  const label = (v: Ymd) => new Date(v.y, v.m, v.d).toLocaleDateString('en-IN', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });

  return (
    <div className={s.field} ref={fieldRef}>
      <input
        ref={inputRef}
        id={id}
        className={cx(ui.input, s.input, (invalid || typedInvalid) && ui.invalid)}
        inputMode="numeric"
        autoComplete="off"
        placeholder="dd/mm/yyyy"
        value={text}
        aria-invalid={invalid || typedInvalid || undefined}
        aria-describedby={describedBy}
        onFocus={() => setEditing(true)}
        onChange={(e) => {
          setText(e.target.value);
          const v = parseTyped(e.target.value);
          if (e.target.value.trim() === '') onChange('');
          else if (v && !outside(v)) onChange(toIso(v));
        }}
        onBlur={() => {
          setEditing(false);
          const v = parseTyped(text);
          if (text.trim() !== '' && (!v || outside(v))) setText(toDisplay(selected));
          onBlur?.();
        }}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown' && e.altKey) {
            e.preventDefault();
            openPicker();
          }
        }}
      />
      <button
        ref={buttonRef}
        type="button"
        className={cx(s.trigger, open && s.triggerOn)}
        aria-label="Choose date from calendar"
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => (open ? close(false) : openPicker())}
      >
        <CalendarDays />
      </button>
      {open &&
        createPortal(
          <div
            ref={popRef}
            className={s.pop}
            role="dialog"
            aria-modal="false"
            aria-label="Choose date"
            style={pos ? { top: pos.top, left: pos.left } : { visibility: 'hidden', top: 0, left: 0 }}
            onKeyDown={(e) => {
              // Esc inside the month/year dropdown only closes that dropdown
              if (e.key === 'Escape' && !(e.target as HTMLElement).closest('select')) {
                e.stopPropagation();
                close(true);
              }
            }}
          >
            <div className={s.head}>
              <button type="button" className={s.nav} aria-label="Previous month" onClick={() => setCursor(clamp(addMonths(cursor, -1)))}>
                <ChevronLeft />
              </button>
              <Select aria-label="Month" className={s.headSelect} value={cursor.m} onChange={(e) => setCursor(clamp({ ...cursor, m: +e.target.value, d: Math.min(cursor.d, new Date(cursor.y, +e.target.value + 1, 0).getDate()) }))}>
                {MONTHS.map((name, i) => (
                  <option key={name} value={i}>
                    {name}
                  </option>
                ))}
              </Select>
              <Select aria-label="Year" className={s.headSelect} value={cursor.y} onChange={(e) => setCursor(clamp({ ...cursor, y: +e.target.value, d: Math.min(cursor.d, new Date(+e.target.value, cursor.m + 1, 0).getDate()) }))}>
                {years.map((y) => (
                  <option key={y} value={y}>
                    {y}
                  </option>
                ))}
              </Select>
              <button type="button" className={s.nav} aria-label="Next month" onClick={() => setCursor(clamp(addMonths(cursor, 1)))}>
                <ChevronRight />
              </button>
            </div>
            <div className={s.weekdays} aria-hidden="true">
              {WEEKDAYS.map((w) => (
                <span key={w}>{w}</span>
              ))}
            </div>
            <div className={s.grid} onKeyDown={onGridKey}>
              {cells.map((c) => {
                const isCursor = same(c, cursor);
                const disabled = outside(c);
                return (
                  <button
                    key={toIso(c)}
                    type="button"
                    data-cursor={isCursor}
                    tabIndex={isCursor ? 0 : -1}
                    disabled={disabled}
                    aria-label={label(c)}
                    aria-pressed={same(c, selected)}
                    aria-current={same(c, now) ? 'date' : undefined}
                    className={cx(s.day, c.m !== cursor.m && s.otherMonth, same(c, now) && s.today, same(c, selected) && s.selected)}
                    onClick={() => pick(c)}
                  >
                    {c.d}
                  </button>
                );
              })}
            </div>
            <div className={s.foot}>
              <button type="button" className={s.link} onClick={() => pick(null)}>
                Clear
              </button>
              <button type="button" className={s.todayBtn} disabled={outside(now)} onClick={() => pick(now)}>
                Today
              </button>
            </div>
          </div>,
          document.body,
        )}
    </div>
  );
}

/** HH:mm picker made of two themed dropdowns, so it matches the rest of the form controls. */
export function TimeInput({ id, value, onChange }: { id?: string; value: string; onChange: (hhmm: string) => void }) {
  const [h = '00', m = '00'] = value.split(':');
  return (
    <div className={s.time}>
      <Select id={id} value={h} onChange={(e) => onChange(`${e.target.value}:${m}`)} className={s.timeSelect}>
        {Array.from({ length: 24 }, (_, i) => (
          <option key={i} value={pad(i)}>
            {pad(i)}
          </option>
        ))}
      </Select>
      <span className={s.colon} aria-hidden="true">
        :
      </span>
      <Select aria-label="Minutes" value={m} onChange={(e) => onChange(`${h}:${e.target.value}`)} className={s.timeSelect}>
        {Array.from({ length: 60 }, (_, i) => (
          <option key={i} value={pad(i)}>
            {pad(i)}
          </option>
        ))}
      </Select>
    </div>
  );
}
