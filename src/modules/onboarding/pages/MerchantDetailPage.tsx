import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { Alert } from '@/components/ui/Alert'
import { GlassButton } from '@/components/ui/GlassButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { MerchantActionDialog, type MerchantAction } from '../components/MerchantActionDialog'
import { allowedActions, merchantState, MerchantStateBadge } from '../components/merchantState'
import { OrganizationSummary } from '../components/OrganizationSummary'
import { useOnboardingRequest } from '../hooks'
import type { OnboardingHistoryEntry } from '../services/onboardingApi'

const ACTION_LABELS: Record<string, string> = {
  REQUEST_CREATED: 'Created',
  REQUEST_EDITED: 'Edited',
  REQUEST_SUBMITTED: 'Submitted to AIOSNova',
  INVITATION_RESENT: 'Resent the Owner invitation',
  MERCHANT_DISABLED: 'Disabled',
  MERCHANT_ENABLED: 'Enabled',
  MERCHANT_ENTERED: 'Entered as super admin',
}

const FIELD_LABELS: Record<string, string> = {
  merchantName: 'Merchant Name',
  ownerName: 'Owner Name',
  ownerEmail: 'Owner Email',
  ownerPhone: 'Phone',
  organization: 'Groups and Companies',
  group: 'Group',
  company: 'Company',
}

function formatTime(value: string) {
  return new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}

function HistoryItem({ entry }: { entry: OnboardingHistoryEntry }) {
  return (
    <li>
      <strong>{ACTION_LABELS[entry.action] ?? entry.action}</strong>
      <span className="onboarding-action-feedback">{entry.adminEmail} · {formatTime(entry.at)}</span>
      {Object.entries(entry.changes).map(([field, { from, to }]) => (
        <span key={field} className="onboarding-history-change">
          {FIELD_LABELS[field] ?? field}: {entry.action === 'MERCHANT_ENTERED' ? to : `${from || '(empty)'} → ${to || '(empty)'}`}
        </span>
      ))}
    </li>
  )
}

export function MerchantDetailPage() {
  const { requestId = '' } = useParams()
  const navigate = useNavigate()
  const { loaded, error, reload } = useOnboardingRequest(requestId)
  const [action, setAction] = useState<MerchantAction | null>(null)

  const backLink = <Link className="onboarding-back-link" to="/onboarding/requests">‹ Onboarding Requests</Link>

  if (!loaded) {
    return (
      <section className="onboarding-page">
        {backLink}
        {error ? <Alert variant="error">{error}</Alert> : <p role="status">Loading…</p>}
      </section>
    )
  }

  const { request } = loaded
  const { merchantName, owner } = request.payload
  const state = merchantState(request.status, loaded.lookup)
  const allowed = allowedActions(state)

  const details = [
    ['Owner Name', owner.fullName],
    ['Owner Email', owner.email],
    ['Phone', owner.phone],
    ['AIOSNova Merchant ID', request.aiosnovaMerchantId ?? 'Not created yet'],
    ['Created', `${formatTime(request.createdAt)} by ${request.createdBy}`],
  ]

  return (
    <section className="onboarding-page onboarding-page--form" aria-labelledby="merchant-heading">
      <header className="onboarding-page-heading">
        <div>
          {backLink}
          <div className="onboarding-detail-title">
            <h1 id="merchant-heading">{merchantName}</h1>
            <MerchantStateBadge state={state} />
          </div>
        </div>
        <div className="onboarding-form-actions">
          {allowed.delete && <GlassButton onClick={() => setAction('delete')}>Delete</GlassButton>}
          {allowed.disable && <GlassButton onClick={() => setAction('disable')}>Disable</GlassButton>}
          {allowed.enable && <GlassButton onClick={() => setAction('enable')}>Enable</GlassButton>}
          {allowed.edit && <Link className="ui-button ui-button--md ui-glass-button onboarding-primary-action" to="edit">Edit</Link>}
        </div>
      </header>

      {error && <Alert variant="error">{error}</Alert>}
      {state === 'completed' && <Alert variant="error">Could not check this merchant in AIOSNova. Reload the page to manage it.</Alert>}
      {state === 'missing' && <Alert variant="error">This merchant no longer exists in AIOSNova. You can only delete it here.</Alert>}
      {request.failureReason === 'OWNER_EMAIL_IN_USE' && (
        <Alert variant="error">This Owner email already has an AIOSNova account. Edit it to continue.</Alert>
      )}

      <TablePanel className="onboarding-form-panel">
        <div className="onboarding-form-content">
          <div className="onboarding-form-grid">
            <section className="onboarding-form-section onboarding-merchant-details" aria-labelledby="details-heading">
              <h2 id="details-heading">Merchant &amp; Owner</h2>
              <dl className="onboarding-detail-list">
                {details.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
              </dl>
            </section>
            <div className="onboarding-form-section">
              <section aria-labelledby="organization-heading">
                <h2 id="organization-heading">Groups &amp; Companies</h2>
                <OrganizationSummary organizations={request.payload} />
              </section>
              <section className="onboarding-history" aria-labelledby="history-heading">
                <h2 id="history-heading">History</h2>
                {request.history.length
                  ? <ul>{request.history.map(entry => <HistoryItem key={entry.id} entry={entry} />)}</ul>
                  : <p className="onboarding-action-feedback">No changes recorded.</p>}
              </section>
            </div>
          </div>
        </div>
      </TablePanel>

      {action && (
        <MerchantActionDialog action={action} requestId={requestId} merchantName={merchantName}
          completed={request.status === 'COMPLETED'}
          onClose={() => setAction(null)}
          onDone={() => {
            setAction(null)
            if (action === 'delete') navigate('/onboarding/requests', { replace: true })
            else reload()
          }} />
      )}
    </section>
  )
}
