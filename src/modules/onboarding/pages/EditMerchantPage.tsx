import { Link, useNavigate, useParams } from 'react-router-dom'
import { Alert } from '@/components/ui/Alert'
import { MerchantForm } from '../components/MerchantForm'
import { allowedActions, merchantState } from '../components/merchantState'
import { useOnboardingRequest } from '../hooks'
import { onboardingApi } from '../services/onboardingApi'

export function EditMerchantPage() {
  const { requestId = '' } = useParams()
  const navigate = useNavigate()
  const { loaded, error } = useOnboardingRequest(requestId)
  const detailPath = `/onboarding/requests/${encodeURIComponent(requestId)}`

  if (!loaded) {
    return (
      <section className="onboarding-page">
        {error ? <Alert variant="error">{error}</Alert> : <p role="status">Loading…</p>}
      </section>
    )
  }

  const { request } = loaded
  const state = merchantState(request.status, loaded.lookup)

  if (!allowedActions(state).edit) {
    return (
      <section className="onboarding-page">
        <Link className="onboarding-back-link" to={detailPath}>‹ {request.payload.merchantName}</Link>
        <Alert variant="error">
          {state === 'missing'
            ? 'This merchant no longer exists in AIOSNova, so it cannot be edited.'
            : 'Could not check this merchant in AIOSNova. Reload the page to try again.'}
        </Alert>
      </section>
    )
  }

  const activated = state === 'active' || state === 'disabled'
  const created = state !== 'pending'
  const organizationsLocked = created && !loaded.organizationsCurrent

  return (
    <MerchantForm
      title="Edit Merchant"
      backTo={detailPath}
      backLabel={request.payload.merchantName}
      submitLabel={created ? 'Save' : 'Save and submit'}
      initial={request.payload}
      ownerLocked={activated ? 'The Owner has activated and manages their own details in AIOSNova.' : undefined}
      organizationLocked={organizationsLocked
        ? 'Could not load the groups and companies from AIOSNova. Reload the page to add new ones.' : undefined}
      organizationAddOnly={created}
      onSubmit={async (payload) => {
        await onboardingApi.update(requestId, request.version, payload, { owner: activated, organizations: organizationsLocked })
        navigate(detailPath, { replace: true })
      }}
    />
  )
}
