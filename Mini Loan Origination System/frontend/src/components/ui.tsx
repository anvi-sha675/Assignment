import {
  createContext,
  forwardRef,
  useCallback,
  useContext,
  useEffect,
  useId,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router-dom';
import {
  AlertTriangle,
  Archive,
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  Check,
  ChevronLeft,
  ChevronRight,
  CircleCheck,
  CircleX,
  Clock,
  Copy,
  PencilLine,
  Send,
  SquareCheck,
  X,
} from 'lucide-react';
import s from './ui.module.css';
import { formatAmountInput, formatIndian } from '../lib/format';
import { ApiError } from '../lib/api';
import type { Status } from '../lib/types';
import { STATUS_LABEL } from '../lib/types';

export const cx = (...c: Array<string | false | null | undefined>) => c.filter(Boolean).join(' ');

/* buttons */
type BtnProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: 'primary' | 'dark' | 'danger' | 'ghost' | 'default';
  size?: 'sm' | 'md';
  icon?: ReactNode;
  busy?: boolean;
};

export const Button = forwardRef<HTMLButtonElement, BtnProps>(function Button(
  { variant = 'default', size = 'md', icon, busy, children, className, disabled, type = 'button', ...rest },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      className={cx(s.btn, variant !== 'default' && s[variant], size === 'sm' && s.sm, !children && s.iconOnly, className)}
      disabled={disabled || busy}
      aria-busy={busy || undefined}
      {...rest}
    >
      {icon}
      {busy ? 'Working…' : children}
    </button>
  );
});

type LinkBtnProps = { variant?: 'primary' | 'dark' | 'danger' | 'ghost' | 'default'; size?: 'sm' | 'md'; icon?: ReactNode; children?: ReactNode; className?: string };

/** Router link styled as a button (no button nested inside a link). */
export function ButtonLink({ to, variant = 'default', size = 'md', icon, children, className }: LinkBtnProps & { to: string }) {
  return (
    <Link to={to} className={cx(s.btn, variant !== 'default' && s[variant], size === 'sm' && s.sm, className)}>
      {icon}
      {children}
    </Link>
  );
}

/** Plain anchor styled as a button, for file downloads and new-tab documents served by the API. */
export function AnchorButton({ href, variant = 'default', size = 'md', icon, children, className, newTab, download }: LinkBtnProps & { href: string; newTab?: boolean; download?: boolean }) {
  return (
    <a
      href={href}
      className={cx(s.btn, variant !== 'default' && s[variant], size === 'sm' && s.sm, className)}
      target={newTab ? '_blank' : undefined}
      rel={newTab ? 'noreferrer' : undefined}
      download={download || undefined}
    >
      {icon}
      {children}
    </a>
  );
}

/* layout */
export function PageHeader({ eyebrow, title, description, actions }: { eyebrow?: string; title: string; description?: ReactNode; actions?: ReactNode }) {
  return (
    <header className={s.pageHead}>
      <div>
        {eyebrow && <div className={s.eyebrow}>{eyebrow}</div>}
        <h1 className={s.pageTitle}>{title}</h1>
        {description && <p className={s.pageDesc}>{description}</p>}
      </div>
      {actions && <div className={s.actions}>{actions}</div>}
    </header>
  );
}

export function Panel({ title, sub, actions, children, flush, className, id }: { title?: ReactNode; sub?: ReactNode; actions?: ReactNode; children: ReactNode; flush?: boolean; className?: string; id?: string }) {
  return (
    <section className={cx(s.panel, className)} aria-labelledby={title && id ? id + '-title' : undefined}>
      {(title || actions) && (
        <div className={s.panelHead}>
          <div>
            {title && <h2 className={s.panelTitle} id={id ? id + '-title' : undefined}>{title}</h2>}
            {sub && <div className={s.panelSub}>{sub}</div>}
          </div>
          {actions && <div className={s.actions}>{actions}</div>}
        </div>
      )}
      <div className={cx(s.panelBody, flush && s.flush)}>{children}</div>
    </section>
  );
}

export function KeyValue({ items }: { items: Array<[ReactNode, ReactNode]> }) {
  return (
    <dl className={s.kv} style={{ margin: 0 }}>
      {items.map(([k, v], i) => (
        <div className={s.kvItem} key={i}>
          <dt className={s.kvLabel}>{k}</dt>
          <dd className={s.kvValue} style={{ margin: 0 }}>{v ?? '—'}</dd>
        </div>
      ))}
    </dl>
  );
}

/* forms */
export function Field({ label, error, hint, children, htmlFor, className }: { label: ReactNode; error?: string; hint?: ReactNode; children: ReactNode; htmlFor?: string; className?: string }) {
  return (
    <div className={cx(s.field, className)}>
      <label className={s.label} htmlFor={htmlFor}>
        {label}
      </label>
      {children}
      {error ? (
        <span className={s.error} role="alert">
          {error}
        </span>
      ) : (
        hint && <span className={s.hint}>{hint}</span>
      )}
    </div>
  );
}

export const TextInput = forwardRef<HTMLInputElement, InputHTMLAttributes<HTMLInputElement> & { invalid?: boolean }>(function TextInput(
  { invalid, className, ...rest },
  ref,
) {
  return <input ref={ref} className={cx(s.input, invalid && s.invalid, className)} aria-invalid={invalid || undefined} {...rest} />;
});

export const Select = forwardRef<HTMLSelectElement, SelectHTMLAttributes<HTMLSelectElement> & { invalid?: boolean }>(function Select(
  { invalid, className, children, ...rest },
  ref,
) {
  return (
    <select ref={ref} className={cx(s.select, invalid && s.invalid, className)} aria-invalid={invalid || undefined} {...rest}>
      {children}
    </select>
  );
});

export const TextArea = forwardRef<HTMLTextAreaElement, TextareaHTMLAttributes<HTMLTextAreaElement> & { invalid?: boolean }>(function TextArea(
  { invalid, className, ...rest },
  ref,
) {
  return <textarea ref={ref} className={cx(s.textarea, invalid && s.invalid, className)} aria-invalid={invalid || undefined} {...rest} />;
});

/** Rupee amount box with Indian grouping applied as the user types. Value is the raw decimal string. */
export function AmountInput({ id, value, onChange, invalid, disabled, readOnly, ariaDescribedBy }: { id?: string; value: string; onChange?: (raw: string) => void; invalid?: boolean; disabled?: boolean; readOnly?: boolean; ariaDescribedBy?: string }) {
  const [display, setDisplay] = useState(() => (value ? formatAmountInput(value).display : ''));
  const last = useRef(value);
  useEffect(() => {
    if (value !== last.current) {
      last.current = value;
      setDisplay(value ? formatAmountInput(value).display : '');
    }
  }, [value]);
  return (
    <div className={s.affix}>
      <span className={s.prefix} aria-hidden="true">
        {'₹'}
      </span>
      <input
        id={id}
        className={cx(s.input, s.amountInput, invalid && s.invalid)}
        inputMode="decimal"
        autoComplete="off"
        value={display}
        disabled={disabled}
        readOnly={readOnly}
        aria-invalid={invalid || undefined}
        aria-describedby={ariaDescribedBy}
        onChange={(e) => {
          const f = formatAmountInput(e.target.value);
          setDisplay(f.display);
          last.current = f.raw;
          onChange?.(f.raw);
        }}
      />
    </div>
  );
}

export function Checkbox({ label, checked, onChange, id }: { label: ReactNode; checked: boolean; onChange: (v: boolean) => void; id?: string }) {
  return (
    <label className={s.check} htmlFor={id}>
      <input id={id} type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
      {label}
    </label>
  );
}

/* display */
const STATUS_VARS: Record<Status, { v: string; Icon: typeof Clock }> = {
  DRAFT: { v: 'draft', Icon: PencilLine },
  UNDER_REVIEW: { v: 'review', Icon: Clock },
  APPROVED: { v: 'credit', Icon: CircleCheck },
  REJECTED: { v: 'rejected', Icon: CircleX },
  DISBURSED: { v: 'disbursed', Icon: SquareCheck },
  CORE_BANKING_PUSH: { v: 'push', Icon: Send },
  EXIT: { v: 'exit', Icon: Archive },
};

export function StatusPill({ status }: { status: Status }) {
  const { v, Icon } = STATUS_VARS[status];
  return (
    <span className={s.pill} style={{ background: `var(--st-${v}-bg)`, color: `var(--st-${v}-text)` }}>
      <Icon className={s.pillIcon} style={{ color: `var(--st-${v})` }} aria-hidden="true" />
      {STATUS_LABEL[status]}
    </span>
  );
}

export function Badge({ tone, children }: { tone?: 'warn' | 'bad' | 'ok'; children: ReactNode }) {
  return <span className={cx(s.badge, tone === 'warn' && s.badgeWarn, tone === 'bad' && s.badgeBad, tone === 'ok' && s.badgeOk)}>{children}</span>;
}

/** Amount in mono with Indian grouping and a light rupee sign. */
export function Money({ value, strong }: { value: string | null | undefined; strong?: boolean }) {
  if (value === null || value === undefined || value === '') return <span className={s.muted}>{'—'}</span>;
  return (
    <span className={s.money} style={strong ? { fontWeight: 600 } : undefined}>
      <span className={s.rupee}>{'₹'}</span>
      {formatIndian(value)}
    </span>
  );
}

export function Mono({ children }: { children: ReactNode }) {
  return <span className="mono">{children}</span>;
}

export function CopyButton({ text, label }: { text: string; label: string }) {
  const [done, setDone] = useState(false);
  return (
    <button
      type="button"
      className={s.copy}
      aria-label={`Copy ${label}`}
      title={`Copy ${label}`}
      onClick={() => {
        void navigator.clipboard?.writeText(text);
        setDone(true);
        window.setTimeout(() => setDone(false), 1200);
      }}
    >
      {done ? <Check /> : <Copy />}
    </button>
  );
}

export function Skeleton({ width = '100%', height = 12 }: { width?: number | string; height?: number }) {
  return <span className={s.skeleton} style={{ width, height }} aria-hidden="true" />;
}

export function EmptyState({ title, children, action }: { title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className={s.empty}>
      <div className={s.emptyTitle}>{title}</div>
      {children && <div>{children}</div>}
      {action}
    </div>
  );
}

export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const msg = error instanceof Error ? error.message : 'Something went wrong';
  const trace = error instanceof ApiError ? error.traceId : undefined;
  return (
    <div className={s.errorBox} role="alert">
      <AlertTriangle size={18} strokeWidth={1.5} color="var(--bad)" />
      <div style={{ flex: 1 }}>
        <div className={s.strong}>Could not load this</div>
        <div className={s.small}>
          {msg}
          {trace && <span className={s.muted}> (trace {trace})</span>}
        </div>
      </div>
      {onRetry && (
        <Button size="sm" onClick={onRetry}>
          Retry
        </Button>
      )}
    </div>
  );
}

export function Callout({ tone, children, title }: { tone?: 'bad' | 'ok' | 'info'; title?: ReactNode; children: ReactNode }) {
  return (
    <div className={cx(s.callout, tone === 'bad' && s.calloutBad, tone === 'ok' && s.calloutOk, tone === 'info' && s.calloutInfo)}>
      {title && <div className={s.strong} style={{ marginBottom: 4 }}>{title}</div>}
      {children}
    </div>
  );
}

/* table */
export interface Column<T> {
  key: string;
  header: ReactNode;
  render: (row: T) => ReactNode;
  align?: 'right';
  sortKey?: string;
  width?: number | string;
  footer?: ReactNode;
}

export function DataTable<T>({
  columns,
  rows,
  loading,
  error,
  onRetry,
  empty,
  rowKey,
  onRowClick,
  sort,
  onSort,
  selectedKey,
  skeletonRows = 8,
  caption,
}: {
  columns: Column<T>[];
  rows: T[] | undefined;
  loading?: boolean;
  error?: unknown;
  onRetry?: () => void;
  empty?: ReactNode;
  rowKey: (row: T) => string | number;
  onRowClick?: (row: T) => void;
  sort?: { key: string; dir: 'asc' | 'desc' };
  onSort?: (key: string) => void;
  selectedKey?: string | number;
  skeletonRows?: number;
  caption?: string;
}) {
  if (error) {
    return (
      <div style={{ padding: 12 }}>
        <ErrorState error={error} onRetry={onRetry} />
      </div>
    );
  }
  const hasFooter = columns.some((c) => c.footer !== undefined);
  return (
    <div className={s.tableWrap}>
      <table className={s.table}>
        {caption && <caption className="visually-hidden">{caption}</caption>}
        <thead>
          <tr>
            {columns.map((c) => (
              <th key={c.key} className={c.align === 'right' ? s.right : undefined} style={{ width: c.width }} aria-sort={sort && c.sortKey === sort.key ? (sort.dir === 'asc' ? 'ascending' : 'descending') : undefined}>
                {c.sortKey && onSort ? (
                  <button type="button" className={cx(s.sortBtn, sort?.key === c.sortKey && s.sortActive)} onClick={() => onSort(c.sortKey!)}>
                    {c.header}
                    {sort?.key === c.sortKey ? sort.dir === 'asc' ? <ArrowUp /> : <ArrowDown /> : <ArrowUpDown />}
                  </button>
                ) : (
                  c.header
                )}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {loading &&
            Array.from({ length: skeletonRows }).map((_, i) => (
              <tr key={`sk${i}`}>
                {columns.map((c) => (
                  <td key={c.key} className={c.align === 'right' ? s.right : undefined}>
                    <Skeleton width={c.align === 'right' ? '60%' : `${55 + ((i * 7 + c.key.length * 5) % 40)}%`} />
                  </td>
                ))}
              </tr>
            ))}
          {!loading && rows && rows.length === 0 && (
            <tr>
              <td colSpan={columns.length} style={{ padding: 0 }}>
                {empty ?? <EmptyState title="Nothing here yet" />}
              </td>
            </tr>
          )}
          {!loading &&
            rows?.map((row) => {
              const k = rowKey(row);
              return (
                <tr
                  key={k}
                  className={cx(onRowClick && s.clickable, selectedKey === k && s.selected)}
                  onClick={onRowClick ? () => onRowClick(row) : undefined}
                  onKeyDown={onRowClick ? (e) => e.key === 'Enter' && onRowClick(row) : undefined}
                  tabIndex={onRowClick ? 0 : undefined}
                >
                  {columns.map((c) => (
                    <td key={c.key} className={c.align === 'right' ? s.right : undefined}>
                      {c.render(row)}
                    </td>
                  ))}
                </tr>
              );
            })}
        </tbody>
        {hasFooter && !loading && rows && rows.length > 0 && (
          <tfoot>
            <tr>
              {columns.map((c) => (
                <td key={c.key} className={c.align === 'right' ? s.right : undefined}>
                  {c.footer}
                </td>
              ))}
            </tr>
          </tfoot>
        )}
      </table>
    </div>
  );
}

export function Pagination({ page, totalPages, total, onPage, size }: { page: number; totalPages: number; total: number; size: number; onPage: (p: number) => void }) {
  if (total === 0) return null;
  const from = page * size + 1;
  const to = Math.min(total, (page + 1) * size);
  return (
    <div className={s.pager}>
      <span>
        {from}{'–'}{to} of {total}
      </span>
      <div className={s.row}>
        <Button size="sm" variant="ghost" icon={<ChevronLeft />} disabled={page <= 0} onClick={() => onPage(page - 1)} aria-label="Previous page" />
        <span>
          Page {page + 1} of {Math.max(1, totalPages)}
        </span>
        <Button size="sm" variant="ghost" icon={<ChevronRight />} disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)} aria-label="Next page" />
      </div>
    </div>
  );
}

/* tabs */
export function Tabs<K extends string>({ tabs, active, onChange }: { tabs: Array<{ key: K; label: string; count?: number }>; active: K; onChange: (k: K) => void }) {
  return (
    <div className={s.tabs} role="tablist">
      {tabs.map((t) => (
        <button key={t.key} type="button" role="tab" aria-selected={active === t.key} className={cx(s.tab, active === t.key && s.tabActive)} onClick={() => onChange(t.key)}>
          {t.label}
          {t.count !== undefined && <span className={s.tabCount}>{t.count}</span>}
        </button>
      ))}
    </div>
  );
}

/* overlays */
function useEscape(onClose: () => void) {
  useEffect(() => {
    const h = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', h);
    return () => window.removeEventListener('keydown', h);
  }, [onClose]);
}

export function Modal({ title, children, footer, onClose, wide }: { title: string; children: ReactNode; footer?: ReactNode; onClose: () => void; wide?: boolean }) {
  const id = useId();
  const ref = useRef<HTMLDivElement>(null);
  useEscape(onClose);
  useEffect(() => {
    const el = ref.current?.querySelector<HTMLElement>('input, textarea, select, button[data-autofocus]');
    el?.focus();
  }, []);
  return createPortal(
    <div className={s.backdrop} onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div ref={ref} className={cx(s.modal, wide && s.wide)} role="dialog" aria-modal="true" aria-labelledby={id}>
        <div className={s.modalHead}>
          <div className={cx(s.row, s.between)}>
            <h2 className={s.modalTitle} id={id}>
              {title}
            </h2>
            <Button variant="ghost" size="sm" icon={<X />} aria-label="Close" onClick={onClose} />
          </div>
        </div>
        <div className={s.modalBody}>{children}</div>
        {footer && <div className={s.modalFoot}>{footer}</div>}
      </div>
    </div>,
    document.body,
  );
}

export function Drawer({ title, children, footer, onClose }: { title: string; children: ReactNode; footer?: ReactNode; onClose: () => void }) {
  const id = useId();
  useEscape(onClose);
  return createPortal(
    <div className={cx(s.backdrop, s.drawerBackdrop)} onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <aside className={s.drawer} role="dialog" aria-modal="true" aria-labelledby={id}>
        <div className={s.panelHead}>
          <h2 className={s.modalTitle} id={id}>
            {title}
          </h2>
          <Button variant="ghost" size="sm" icon={<X />} aria-label="Close" onClick={onClose} />
        </div>
        <div className={s.drawerBody}>{children}</div>
        {footer && <div className={s.modalFoot}>{footer}</div>}
      </aside>
    </div>,
    document.body,
  );
}

/* toasts */
type Toast = { id: number; text: string; tone: 'ok' | 'bad' };
const ToastContext = createContext<(text: string, tone?: 'ok' | 'bad') => void>(() => undefined);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const push = useCallback((text: string, tone: 'ok' | 'bad' = 'ok') => {
    const id = Date.now() + Math.random();
    setToasts((t) => [...t, { id, text, tone }]);
    window.setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), tone === 'bad' ? 7000 : 4500);
  }, []);
  return (
    <ToastContext.Provider value={push}>
      {children}
      <div className={s.toasts} aria-live="polite" aria-atomic="false">
        {toasts.map((t) => (
          <div key={t.id} className={cx(s.toast, t.tone === 'bad' && s.toastBad)} role="status">
            {t.tone === 'ok' ? <Check /> : <AlertTriangle />}
            <span>{t.text}</span>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast() {
  return useContext(ToastContext);
}

export { s as ui };
