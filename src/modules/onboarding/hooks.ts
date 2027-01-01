import { useCallback, useEffect, useState } from 'react'
import { ApiError } from '@/services/httpClient'
import type { MerchantLookup } from './components/merchantState'
import { onboardingApi, type OnboardingRequestDetail } from './services/onboardingApi'

type LoadedRequest = { request: OnboardingRequestDetail; lookup: MerchantLookup }

/** A request together with what AIOSNova currently says about its merchant. */
export function useOnboardingRequest(requestId: string) {
  const [loaded, setLoaded] = useState<LoadedRequest | null>(null)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    const controller = new AbortController()

    async function load() {
      const request = await onboardingApi.get(requestId, controller.signal)
      let lookup: MerchantLookup
      if (request.status === 'COMPLETED') {
        try {
          lookup = (await onboardingApi.getOwnerInvitationStatus(requestId, controller.signal)).merchantStatus
        } catch (cause) {
          if (cause instanceof ApiError && cause.status === 404) lookup = 'missing'
        }
      }
      if (controller.signal.aborted) return
      setLoaded({ request, lookup })
      setError('')
    }

    load().catch((cause: unknown) => {
      if (controller.signal.aborted) return
      setError(cause instanceof ApiError && cause.status === 404
        ? 'This request does not exist or was deleted.'
        : 'Could not load this request. Reload the page to try again.')
    })

    return () => controller.abort()
  }, [requestId, revision])

  const reload = useCallback(() => setRevision((current) => current + 1), [])
  return { loaded, error, reload }
}
