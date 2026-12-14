import { useState } from 'react'
import { ApiError } from '@/services/httpClient'
import { useAuthStore } from '@/stores/authStore'
import { useNavigate } from 'react-router-dom'
import { requestLoginTac, verifyLoginTac } from '@/modules/core/auth/services/authService'

export function useLogin() {
  const navigate = useNavigate()
  const [challengeRef, setChallengeRef] = useState<string | null>(null)
  const [isSubmitting, setIsSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [message, setMessage] = useState<string | null>(null)

  function resetChallenge() {
    setChallengeRef(null)
    setError(null)
    setMessage(null)
    useAuthStore.getState().setMfaTicket(null)
  }

  async function handleRequestTac(payload: { email: string }) {
    setError(null)
    setMessage(null)

    try {
      const result = await requestLoginTac(payload)
      setChallengeRef(result.challengeRef)
      useAuthStore.getState().setMfaTicket(null)
      setMessage(result.message)
      return { sent: true, resendCooldown: result.resendCooldown }
    } catch (err) {
      if (err instanceof ApiError && err.status === 429 && err.retryAfter !== null) {
        return { sent: false, resendCooldown: err.retryAfter }
      }

      setError(err instanceof ApiError ? err.message : 'Unable to send OTP.')
      return null
    }
  }

  async function handleVerifyTac(code: string) {
    if (isSubmitting) return false

    if (!challengeRef) {
      setError('Send an email verification code first.')
      return false
    }

    if (!/^[0-9]{6}$/.test(code)) {
      setError('Enter the 6-digit email verification code.')
      return false
    }

    setIsSubmitting(true)
    setError(null)
    setMessage(null)

    try {
      const { nextStep } = await verifyLoginTac({ challengeRef, code })
      setChallengeRef(null)
      navigate(nextStep === 'MFA_SETUP' ? '/mfa/login-setup' : '/mfa/challenge', {
        replace: true,
      })
      return true
    } catch (err) {
      if (err instanceof ApiError && err.status === 400) {
        setError('The email verification code is invalid or expired.')
      } else {
        setError(err instanceof ApiError ? err.message : 'Unable to verify the email code.')
      }
      return false
    } finally {
      setIsSubmitting(false)
    }
  }

  return {
    hasChallenge: challengeRef !== null,
    isSubmitting,
    error,
    message,
    resetChallenge,
    handleRequestTac,
    handleVerifyTac,
  }
}