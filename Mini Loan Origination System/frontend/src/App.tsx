import { useEffect, type ReactNode } from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { AuthProvider, useAuth } from './lib/auth';
import { ToastProvider } from './components/ui';
import { Layout } from './components/Layout';
import { LoginPage, ChangePasswordPage } from './pages/Login';
import { LandingPage } from './pages/Landing';
import { SignUpPage } from './pages/SignUp';
import { DashboardPage } from './pages/Dashboard';
import { CustomersPage, CustomerDetailPage } from './pages/Customers';
import { NewApplicationPage } from './pages/NewApplication';
import { ApplicationsPage } from './pages/Applications';
import { ApplicationDetailPage } from './pages/ApplicationDetail';
import { CreditQueuePage, DisbursementQueuePage, ReviewQueuePage } from './pages/Queues';
import { CoreBankingPage } from './pages/CoreBanking';
import { ReportsPage } from './pages/Reports';
import { UtilitiesPage } from './pages/Utilities';
import { AdminPage } from './pages/Admin';
import { AuditPage } from './pages/Audit';
import { VerificationPage } from './pages/Verification';
import { ApplicationFormPrint, ReceiptPrint } from './pages/Print';
import { NotFoundPage } from './pages/NotFound';
import type { Role } from './lib/types';

function RequireAuth({ children, roles }: { children: ReactNode; roles?: Role[] }) {
  const { user, loading, hasRole } = useAuth();
  const location = useLocation();
  if (loading) return null;
  // A signed-out visitor at the site root gets the public landing page rather than a
  // redirect, so "/" is the front door and stays the console once signed in.
  if (!user && location.pathname === '/') return <LandingPage />;
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  if (user.mustChangePassword && location.pathname !== '/change-password') return <Navigate to="/change-password" replace />;
  if (roles && !hasRole(...roles)) return <NotFoundPage forbidden />;
  return <>{children}</>;
}

function PasswordChangeListener() {
  const navigate = useNavigate();
  useEffect(() => {
    const h = () => navigate('/change-password');
    window.addEventListener('los:password-change', h);
    return () => window.removeEventListener('los:password-change', h);
  }, [navigate]);
  return null;
}

export function App() {
  return (
    <BrowserRouter>
      <ToastProvider>
        <AuthProvider>
          <PasswordChangeListener />
          <Routes>
            <Route path="/login" element={<LoginPage />} />
            <Route path="/signup" element={<SignUpPage />} />
            <Route
              path="/change-password"
              element={
                <RequireAuth>
                  <ChangePasswordPage />
                </RequireAuth>
              }
            />
            <Route path="/applications/:id/form/print" element={<RequireAuth><ApplicationFormPrint /></RequireAuth>} />
            <Route path="/applications/:id/receipt" element={<RequireAuth><ReceiptPrint /></RequireAuth>} />
            <Route
              element={
                <RequireAuth>
                  <Layout />
                </RequireAuth>
              }
            >
              <Route index element={<DashboardPage />} />
              <Route path="customers" element={<CustomersPage />} />
              <Route path="customers/:id" element={<CustomerDetailPage />} />
              <Route path="applications" element={<ApplicationsPage />} />
              <Route path="applications/new" element={<NewApplicationPage />} />
              <Route path="applications/:id" element={<ApplicationDetailPage />} />
              <Route path="review" element={<RequireAuth roles={['REVIEWER', 'AUDITOR', 'ADMIN']}><ReviewQueuePage /></RequireAuth>} />
              <Route path="credit" element={<RequireAuth roles={['CREDIT_OFFICER', 'AUDITOR', 'ADMIN']}><CreditQueuePage /></RequireAuth>} />
              <Route path="disbursement" element={<RequireAuth roles={['DISBURSEMENT_OFFICER', 'AUDITOR', 'ADMIN']}><DisbursementQueuePage /></RequireAuth>} />
              <Route path="core-banking" element={<CoreBankingPage />} />
              <Route path="reports" element={<ReportsPage />} />
              <Route path="reports/:code" element={<ReportsPage />} />
              <Route path="utilities" element={<UtilitiesPage />} />
              <Route path="admin" element={<RequireAuth roles={['ADMIN', 'AUDITOR']}><AdminPage /></RequireAuth>} />
              <Route path="audit" element={<RequireAuth roles={['ADMIN', 'AUDITOR']}><AuditPage /></RequireAuth>} />
              <Route path="verification" element={<RequireAuth roles={['ADMIN']}><VerificationPage /></RequireAuth>} />
              <Route path="*" element={<NotFoundPage />} />
            </Route>
          </Routes>
        </AuthProvider>
      </ToastProvider>
    </BrowserRouter>
  );
}
