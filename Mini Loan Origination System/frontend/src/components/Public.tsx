import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import p from '../pages/pages.module.css';
import { Monogram } from './Brand';
import { ButtonLink } from './ui';
import { api } from '../lib/api';

export type PublicConfig = {
  brand: string;
  profile: string;
  demoUsers?: Array<{ userCode: string; role: string }>;
  demoPassword?: string;
};

/** Reads the public sign-in configuration (brand name, profile, demo users). */
export function usePublicConfig() {
  return useQuery({ queryKey: ['auth-config'], queryFn: () => api.get<PublicConfig>('/api/v1/auth/config') });
}

/**
 * Chrome shared by the pages a signed-out visitor can reach: the landing page,
 * sign in and sign up. A bar with the mark and the two entry points, and a full
 * footer carrying the product name, links and the safeguards. No motion.
 */
export function PublicShell({
  children,
  brand = 'Sanchay LOS',
  profile,
  actions = 'both',
}: {
  children: ReactNode;
  brand?: string;
  profile?: string;
  actions?: 'both' | 'signin' | 'signup' | 'none';
}) {
  return (
    <div className={p.public}>
      <header className={p.publicBar}>
        <Link to="/" className={p.publicMark}>
          <Monogram size={30} />
          <span className={p.publicMarkName}>{brand}</span>
          <span className={p.publicMarkSub}>Loan Origination System</span>
        </Link>
        <div className={p.publicBarActions}>
          {(actions === 'both' || actions === 'signup') && (
            <ButtonLink to="/signup" className={p.publicSignup}>
              Create an account
            </ButtonLink>
          )}
          {(actions === 'both' || actions === 'signin') && (
            <ButtonLink to="/login" variant="primary">
              Sign in
            </ButtonLink>
          )}
        </div>
      </header>
      {children}
      <PublicFooter profile={profile} />
    </div>
  );
}

/** Full product name, used where the short brand ("Sanchay LOS") would be too terse. */
export const PRODUCT_NAME = 'Sanchay Loan Origination System';

const SAFEGUARDS = [
  'Role-based access for every screen',
  'Maker–checker on every decision',
  'Sessions end after 15 minutes idle',
  'Five failed sign-ins lock the account',
];

function PublicFooter({ profile }: { profile?: string }) {
  const year = new Date().getFullYear();
  return (
    <footer className={p.footer}>
      <div className={p.footerInner}>
        <div className={p.footerBrand}>
          <Link to="/" className={p.footerMark}>
            <Monogram size={34} />
            <span>{PRODUCT_NAME}</span>
          </Link>
          <p className={p.footerAbout}>
            Loan origination for branch, credit and operations teams: Personal and Education loans carried from
            application to core banking on one auditable trail.
          </p>
        </div>
        <nav className={p.footerCol} aria-label="Footer">
          <h2 className={p.footerHead}>Access</h2>
          <ul className={p.footerList}>
            <li>
              <Link to="/login">Sign in</Link>
            </li>
            <li>
              <Link to="/signup">Create an account</Link>
            </li>
            <li>
              <Link to="/">Home</Link>
            </li>
          </ul>
        </nav>
        <div className={p.footerCol}>
          <h2 className={p.footerHead}>Loan products</h2>
          <ul className={p.footerList}>
            <li>Personal loan</li>
            <li>Education loan</li>
          </ul>
        </div>
        <div className={p.footerCol}>
          <h2 className={p.footerHead}>Safeguards</h2>
          <ul className={p.footerList}>
            {SAFEGUARDS.map((s) => (
              <li key={s}>{s}</li>
            ))}
          </ul>
        </div>
      </div>
      <div className={p.footerBar}>
        <div className={p.footerBarInner}>
          <span>
            © {year} {PRODUCT_NAME}. All rights reserved.
          </span>
          <span>Authorised users only. All activity is recorded in the audit log.</span>
          <span>
            Asia/Kolkata (IST){profile ? ` · ${profile.toUpperCase()} profile` : ''}
          </span>
        </div>
      </div>
    </footer>
  );
}
