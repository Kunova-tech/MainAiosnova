import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ApiError } from '@/services/httpClient'
import { useAuthStore } from '@/stores/authStore'
import { verifyMfa } from '@/modules/core/auth/services/authService'

export function useMfaChallenge() {
  const navigate = useNavigate()
  const mfaTicket = useAuthStore((state) => state.mfaTicket)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleVerify(code: string) {
    if (isSubmitting) return

    if (!mfaTicket) {
      navigate('/login', { replace: true })
      return
    }

    if (!/^[0-9]{6}$/.test(code)) {
      setError('Enter the 6-digit code from your Authenticator App.')
      return
    }

    setIsSubmitting(true)
    setError(null)

    try {
      await verifyMfa({ mfaTicket, code })
      navigate('/onboarding/requests', { replace: true })
    } catch (err) {
      if (err instanceof ApiError && err.status === 401) {
        useAuthStore.getState().setMfaTicket(null)
        navigate('/login', { replace: true })
      } else if (err instanceof ApiError && err.status === 400) {
        setError('The Authenticator code is invalid or has already been used. Try the latest code.')
      } else if (err instanceof ApiError && err.status === 409) {
        setError('Set up your Authenticator App before signing in.')
      } else {
        setError(err instanceof ApiError ? err.message : 'Unable to finish signing in.')
      }
    } finally {
      setIsSubmitting(false)
    }
  }

  return {
    mfaTicket,
    isSubmitting,
    error,
    handleVerify,
  }
}