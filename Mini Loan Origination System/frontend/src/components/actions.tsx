import { useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useNavigate } from 'react-router-dom';
import { Button, Callout, Field, KeyValue, Modal, Money, TextArea, TextInput, useToast } from './ui';
import { api, ApiError, newIdempotencyKey } from '../lib/api';
import { formatDate, rupees } from '../lib/format';
import { useMeta } from '../lib/hooks';
import type { ApplicationDetail, ApplicationListItem, Receipt } from '../lib/types';

type AppLike = Pick<ApplicationListItem, 'id' | 'applicationNumber' | 'customerName' | 'requestedAmount' | 'approvedAmount' | 'branchCode' | 'product'>;

export type DecisionKind = 'APPROVE' | 'REJECT' | 'CREDIT_APPROVE' | 'CREDIT_REJECT';

const TITLES: Record<DecisionKind, string> = {
  APPROVE: 'Approve application',
  REJECT: 'Reject application',
  CREDIT_APPROVE: 'Submit credit approval',
  CREDIT_REJECT: 'Reject at credit approval',
};

/** Approve / reject (review and credit stages). Rejection requires a reason of at least 10 characters. */
export function DecisionModal({ app, kind, onClose, onDone }: { app: AppLike; kind: DecisionKind; onClose: () => void; onDone?: (a: ApplicationDetail) => void }) {
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const qc = useQueryClient();
  const toast = useToast();
  const reject = kind === 'REJECT' || kind === 'CREDIT_REJECT';
  const trimmed = reason.trim().replace(/\s+/g, ' ');
  const tooShort = reject && trimmed.length < 10;
  const m = useMutation({
    mutationFn: () => {
      const url = kind.startsWith('CREDIT') ? `/api/v1/applications/${app.id}/credit-approval` : `/api/v1/applications/${app.id}/review`;
      return api.post<ApplicationDetail>(url, { decision: reject ? 'REJECT' : 'APPROVE', reason: trimmed || null });
    },
    onSuccess: (a) => {
      void qc.invalidateQueries();
      toast(
        kind === 'APPROVE'
          ? `${a.applicationNumber} approved; moved to Credit Approval`
          : kind === 'CREDIT_APPROVE'
            ? `Credit approved; Application Form generated for ${a.applicationNumber}`
            : `${a.applicationNumber} rejected`,
      );
      onDone?.(a);
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? (e.fieldMap().reason ?? e.message) : 'Failed'),
  });
  return (
    <Modal
      title={TITLES[kind]}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant={reject ? 'danger' : 'primary'} disabled={tooShort} busy={m.isPending} onClick={() => m.mutate()}>
            {reject ? 'Reject' : kind === 'CREDIT_APPROVE' ? 'Submit credit approval' : 'Approve'}
          </Button>
        </>
      }
    >
      <KeyValue
        items={[
          ['Application', <span className="mono" key="n">{app.applicationNumber}</span>],
          ['Customer', app.customerName],
          ['Amount', <Money key="a" value={app.approvedAmount ?? app.requestedAmount} />],
          ['Product', app.product],
        ]}
      />
      {kind === 'APPROVE' && <p style={{ fontSize: 13 }}>Approval keeps the requested amount and tenure exactly. The application moves to Credit Approval.</p>}
      {kind === 'CREDIT_APPROVE' && <p style={{ fontSize: 13 }}>This records your credit approval and generates the Application Form PDF in the same transaction. If the form cannot be generated, nothing is saved.</p>}
      {error && <Callout tone="bad">{error}</Callout>}
      <Field
        label={reject ? 'Reason for rejection' : 'Remarks (optional)'}
        htmlFor="decision-reason"
        hint={reject ? `${trimmed.length} / 500 characters (minimum 10)` : undefined}
        error={reject && reason && tooShort ? 'At least 10 characters' : undefined}
      >
        <TextArea id="decision-reason" maxLength={500} value={reason} invalid={reject && !!reason && tooShort} onChange={(e) => setReason(e.target.value)} />
      </Field>
    </Modal>
  );
}

/**
 * Disburse with a locked amount and a typed confirmation (last 4 digits of the application number).
 * One Idempotency-Key per modal: a double click or a retry after a network error returns the same receipt.
 */
export function DisburseModal({ app, onClose }: { app: AppLike; onClose: () => void }) {
  const meta = useMeta();
  const navigate = useNavigate();
  const qc = useQueryClient();
  const toast = useToast();
  const key = useRef(newIdempotencyKey('disburse'));
  const [confirm, setConfirm] = useState('');
  const [reference, setReference] = useState('');
  const [error, setError] = useState<ApiError | null>(null);
  const last4 = app.applicationNumber.slice(-4);
  const demo = meta.data?.profile === 'demo';
  const m = useMutation({
    mutationFn: () =>
      api.post<{ replayed: boolean; receipt: Receipt }>(`/api/v1/applications/${app.id}/disburse`, { amount: app.approvedAmount, confirmLast4: confirm, reference: reference.trim() || null }, { headers: { 'Idempotency-Key': key.current } }),
    onSuccess: (r) => {
      void qc.invalidateQueries();
      toast(`Disbursed ${rupees(r.receipt.amount)} to ${r.receipt.customerName}, reference ${r.receipt.reference}${r.replayed ? ' (already done; same receipt)' : ''}`);
      onClose();
      navigate(`/applications/${app.id}/receipt`);
    },
    onError: (e) => setError(e instanceof ApiError ? e : null),
  });
  return (
    <Modal
      title="Disburse loan"
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" disabled={confirm !== last4} busy={m.isPending} onClick={() => m.mutate()}>
            Disburse <Money value={app.approvedAmount} />
          </Button>
        </>
      }
    >
      <KeyValue
        items={[
          ['Application', <span className="mono" key="n">{app.applicationNumber}</span>],
          ['Beneficiary', app.customerName],
          ['Amount (locked to approved)', <Money key="a" value={app.approvedAmount} strong />],
          ['Branch', app.branchCode],
          ['Reference', <span className="mono" key="r">Generated on confirmation (DSB-yyyyMMdd-{app.branchCode}-XXXXXX)</span>],
          ['Business date', meta.data ? formatDate(meta.data.businessDate.businessDate) : ''],
        ]}
      />
      {error && (
        <Callout tone="bad" title={error.code.replaceAll('_', ' ').toLowerCase()}>
          {error.message}
        </Callout>
      )}
      {demo && (
        <Field label="Manual reference (demo only)" htmlFor="d-ref" hint="Leave blank to generate. Used to demonstrate duplicate-reference rejection.">
          <TextInput id="d-ref" className="mono" value={reference} onChange={(e) => setReference(e.target.value.toUpperCase())} placeholder="DSB-..." />
        </Field>
      )}
      <Field label={`Type ${last4} (last 4 digits of the application number) to confirm`} htmlFor="d-confirm">
        <TextInput id="d-confirm" className="mono" inputMode="numeric" maxLength={4} value={confirm} onChange={(e) => setConfirm(e.target.value.replace(/\D/g, ''))} autoComplete="off" />
      </Field>
    </Modal>
  );
}
