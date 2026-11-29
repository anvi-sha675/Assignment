import { ButtonLink, EmptyState } from '../components/ui';
import { useDocumentTitle } from '../lib/hooks';

export function NotFoundPage({ forbidden }: { forbidden?: boolean }) {
  useDocumentTitle(forbidden ? 'Not permitted' : 'Not found');
  return (
    <div style={{ maxWidth: 560, margin: '48px auto' }}>
      <EmptyState
        title={forbidden ? 'Your role does not include this area' : 'This page does not exist'}
        action={<ButtonLink to="/">Go to the dashboard</ButtonLink>}
      >
        {forbidden ? 'Ask an administrator if you need access. The server enforces the same rule for every request.' : 'Check the address, or use Ctrl K to search for a customer or application.'}
      </EmptyState>
    </div>
  );
}
