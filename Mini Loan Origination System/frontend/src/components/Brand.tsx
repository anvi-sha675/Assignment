/** Monogram: an "S" over a ledger rule. Drawn in SVG, no clip-art. */
export function Monogram({ size = 28 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 32 32" aria-hidden="true" focusable="false">
      <rect width="32" height="32" rx="7" fill="#0e2a47" />
      <path
        d="M21.5 10.2c-1.3-1.1-3-1.7-5-1.7-3.4 0-5.6 1.7-5.6 4.2 0 2.3 1.7 3.3 4.9 3.9l1.3.3c2 .4 2.7.9 2.7 1.9 0 1.2-1.3 2-3.3 2-1.8 0-3.3-.6-4.4-1.7"
        fill="none"
        stroke="#FFFFFF"
        strokeWidth="2.2"
        strokeLinecap="round"
      />
      <path d="M9 25.5h14" stroke="#FFFFFF" strokeOpacity="0.5" strokeWidth="1.2" strokeLinecap="round" />
    </svg>
  );
}

/**
 * Guilloché pattern in the spirit of banknote security printing: families of phase-shifted
 * hypotrochoid curves, drawn once as static SVG paths.
 */
function buildGuilloche(): { paths: string[]; rings: string[] } {
  const paths: string[] = [];
  const cx = 300;
  const cy = 300;
  for (let k = 0; k < 14; k++) {
    const R = 210 - k * 3;
    const r = 61 + (k % 3);
    const d = 118 - k * 2.2;
    const phase = (k * Math.PI) / 21;
    let p = '';
    for (let i = 0; i <= 720; i++) {
      const t = (i / 720) * Math.PI * 2 * 3;
      const x = cx + (R - r) * Math.cos(t + phase) + d * Math.cos(((R - r) / r) * t + phase);
      const y = cy + (R - r) * Math.sin(t + phase) - d * Math.sin(((R - r) / r) * t + phase);
      p += `${i === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`;
    }
    paths.push(p);
  }
  const rings: string[] = [];
  for (let k = 0; k < 3; k++) {
    let p = '';
    const base = 250 + k * 14;
    for (let i = 0; i <= 900; i++) {
      const t = (i / 900) * Math.PI * 2;
      const rr = base + 6 * Math.sin(t * 48 + k);
      p += `${i === 0 ? 'M' : 'L'}${(cx + rr * Math.cos(t)).toFixed(1)},${(cy + rr * Math.sin(t)).toFixed(1)}`;
    }
    rings.push(p);
  }
  return { paths, rings };
}

const PATTERN = buildGuilloche();

export function Guilloche({ className }: { className?: string }) {
  const { paths, rings } = PATTERN;
  return (
    <svg className={className} viewBox="0 0 600 600" aria-hidden="true" focusable="false">
      <g fill="none" strokeWidth="0.6">
        {paths.map((p, i) => (
          <path key={i} d={p} stroke={i % 4 === 0 ? '#FFFFFF' : '#C9A227'} strokeOpacity={i % 4 === 0 ? 0.4 : 0.35} />
        ))}
        {rings.map((p, i) => (
          <path key={`r${i}`} d={p} stroke="#FFFFFF" strokeOpacity={0.25} />
        ))}
      </g>
    </svg>
  );
}
