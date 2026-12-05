import { useState, useEffect, type FormEvent } from 'react'
import { Alert } from '@/components/ui/Alert'
import { Button } from '@/components/ui/Button'
import { FormField } from '@/components/ui/FormField'
import { TextField } from '@/components/ui/TextField'
import { useTranslation } from 'react-i18next'
import { SocialAuthButtons } from '@/modules/core/auth/components/SocialAuthButtons'
import { useLogin } from '@/modules/core/auth/hooks/useLogin'
import { readRememberedLogin } from '@/modules/core/auth/utils/rememberedLogin'
import './LoginForm.css'

/**
 * Email sign-in only.
 *
 * The mobile flow (method tabs + dial-code picker + phone OTP) was removed.
 * The service layer still accepts an optional `phone` payload in
 * `authService.requestLoginTac` - that is the API contract and is kept.
 */
export function LoginForm() {
  const { handleRequestTac, handleVerifyTac, isSubmitting, error, message } = useLogin()
  const { t } = useTranslation()
  const [remembered] = useState(readRememberedLogin)
  const [email, setEmail] = useState(remembered?.email ?? 'demo@aios.dev')
  const [tac, setTac] = useState('')
  const [tacSent, setTacSent] = useState(false)
  const [sendingTac, setSendingTac] = useState(false)
  const [fieldErrors, setFieldErrors] = useState({ email: '', code: '' })

  const emailError = !email.trim()
    ? t('auth.emailRequired')
    : !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())
      ? t('auth.emailInvalid')
      : ''
  const canSendOtp = !emailError

  const [resendCooldown, setResendCooldown] = useState(0)
  const [resendAvailableAt, setResendAvailableAt] = useState(0)

  useEffect(() => {
    if (!resendAvailableAt) {
      return
    }

    function updateCountdown() {
      setResendCooldown(
        Math.max(0, Math.ceil((resendAvailableAt - Date.now()) / 1000)),
      )
    }

    updateCountdown()
    const timer = setInterval(updateCountdown, 1000)
    return () => clearInterval(timer)
  }, [resendAvailableAt])

  const cooldownLabel =
    `${Math.floor(resendCooldown / 60)}m ${resendCooldown % 60}s`

  async function sendTac() {
  if (!canSendOtp || sendingTac || isSubmitting || resendCooldown > 0) {
    return
  }

  setSendingTac(true)
  const result = await handleRequestTac({ email })
  setSendingTac(false)

  if (result) {
    const seconds = result.resendCooldown ?? 60
    setResendCooldown(seconds)
    setResendAvailableAt(Date.now() + seconds * 1000)

    if (result.sent) {
      setTacSent(true)
    }
  }
}

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const nextErrors = {
      email: emailError,
      code: tac.trim() ? '' : t('auth.emailCodeRequired'),
    }
    setFieldErrors(nextErrors)
    if (nextErrors.email || nextErrors.code) return
    await handleVerifyTac({ email, code: tac })
  }

  return (
    <div className="login-form">
      <form
        className="login-form__form"
        noValidate
        onInvalidCapture={(event) => {
          event.preventDefault()
          setFieldErrors({
            email: emailError,
            code: tac.trim() ? '' : t('auth.emailCodeRequired'),
          })
        }}
        onSubmit={(event) => void handleSubmit(event)}
      >
        {error ? <Alert variant="error">{error}</Alert> : null}
        <p className="login-form__demo-hint">Mock login: demo@aios.dev · OTP: 123456. Click Send OTP first.</p>
        {message ? <p role="status">{message}</p> : null}
        <FormField label={t('auth.email')} htmlFor="login-email" error={fieldErrors.email} className={fieldErrors.email ? 'login-form__field--error' : ''}>
          <TextField
            id="login-email"
            name="email"
            type="email"
            autoComplete="email"
            placeholder={t('auth.enterEmail')}
            value={email}
            hasError={Boolean(fieldErrors.email)}
            aria-invalid={Boolean(fieldErrors.email)}
            aria-describedby={fieldErrors.email ? 'login-email-error' : undefined}
            onChange={(event) => {
              setEmail(event.target.value)
              if (fieldErrors.email) setFieldErrors((current) => ({ ...current, email: '' }))
            }}
            disabled={isSubmitting}
          />
        </FormField>
        <FormField label={t('auth.emailCode')} htmlFor="login-tac" error={fieldErrors.code} className={fieldErrors.code ? 'login-form__field--error' : ''}>
          <div className="login-form__tac">
            <TextField
              id="login-tac"
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={6}
              placeholder={t('auth.enterEmailCode')}
              value={tac}
              hasError={Boolean(fieldErrors.code)}
              aria-invalid={Boolean(fieldErrors.code)}
              aria-describedby={fieldErrors.code ? 'login-tac-error' : undefined}
              disabled={isSubmitting}
              onChange={(event) => {
                setTac(event.target.value.replace(/\D/g, '').slice(0, 6))
                if (fieldErrors.code) setFieldErrors((current) => ({ ...current, code: '' }))
              }}
            />
            <button
              type="button"
              className="login-form__tac-send"
              onClick={() => void sendTac()}
              disabled={sendingTac || isSubmitting || !canSendOtp || resendCooldown > 0}
            >
              {sendingTac ? t('auth.sendingTac') : resendCooldown > 0 ? `Resend OTP in ${cooldownLabel}` : tacSent ? t('auth.resendTac') : t('auth.sendTac')}
            </button>
          </div>
        </FormField>
        <Button type="submit" fullWidth size="lg" disabled={isSubmitting}>
          {isSubmitting ? t('auth.signingIn') : t('auth.signInButton')}
        </Button>
      </form>

      <div className="login-form__divider">
        <span>{t('auth.orSignInWith')}</span>
      </div>
      <SocialAuthButtons />
    </div>
  )
}
