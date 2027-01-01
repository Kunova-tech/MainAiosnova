import { useNavigate } from 'react-router-dom'
import { MerchantForm } from '../components/MerchantForm'
import { onboardingApi } from '../services/onboardingApi'

export function CreateMerchantPage() {
  const navigate = useNavigate()

  return (
    <MerchantForm
      title="Create Merchant"
      backTo="/onboarding/requests"
      backLabel="Onboarding Requests"
      submitLabel="Create Merchant"
      onSubmit={async (payload) => {
        const request = await onboardingApi.create(payload)
        navigate('/onboarding/requests', {
          replace: true,
          state: { pendingRequestId: request.status === 'PENDING' ? request.requestId : undefined },
        })
      }}
    />
  )
}
