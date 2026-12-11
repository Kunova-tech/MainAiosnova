import { useEffect, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Alert } from '@/components/ui/Alert'
import { Button } from '@/components/ui/Button'
import { FormField } from '@/components/ui/FormField'
import { TextField } from '@/components/ui/TextField'
import { SocialAuthButtons } from '@/modules/core/auth/components/SocialAuthButtons'
import { useLogin } from '@/modules/core/auth/hooks/useLogin'
import { readRememberedLogin } from '@/modules/core/auth/utils/rememberedLogin'
import './LoginForm.css'

export function LoginForm() {
  const {
    hasChallenge,
    isSubmitting,
    error,
    message,
    resetChallenge,
    handleRequestTac,
    handleVerifyTac,
  } = useLogin()
  const { t } = useTranslation()

  const [email, setEmail] = useState(() => readRememberedLogin()?.email ?? '')
  const [tac, setTac] = useState('')
  const [sendingTac, setSendingTac] = useState(false)
  const [fieldErrors, setFieldErrors] = useState({ email: '', code: '' })
  const [resendCooldown, setResendCooldown] = useState(0)
  const [resendAvailableAt, setResendAvailableAt] = useState(0)

  const emailError = !email.trim()
    ? t('auth.emailRequired')
    : !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())
      ? t('auth.emailInvalid')
      : ''

  const busy = sendingTac || isSubmitting
  const cooldownLabel = `${Math.floor(resendCooldown / 60)}m ${resendCooldown % 60}s`

  useEffect(() => {
    if (!resendAvailableAt) return

    function updateCountdown() {
      setResendCooldown(
        Math.max(0, Math.ceil((resendAvailableAt - Date.now()) / 1000)),
      )
    }

    updateCountdown()
    const timer = window.setInterval(updateCountdown, 1000)
    return () => window.clearInterval(timer)
  }, [resendAvailableAt])

  async function sendTac() {
    if (emailError || busy || resendCooldown > 0) return

    setSendingTac(true)
    try {
      const result = await handleRequestTac({ email })
      if (!result) return

      const seconds = result.resendCooldown ?? 60
      setResendCooldown(seconds)
      setResendAvailableAt(Date.now() + seconds * 1000)

      if (result.sent) {
        setTac('')
        setFieldErrors({ email: '', code: '' })
      }
    } finally {
      setSendingTac(false)
    }
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (busy || !hasChallenge) return

    const nextErrors = {
      email: emailError,
      code: !tac
        ? t('auth.emailCodeRequired')
        : !/^[0-9]{6}$/.test(tac)
          ? 'Enter the 6-digit email verification code.'
          : '',
    }

    setFieldErrors(nextErrors)
    if (nextErrors.email || nextErrors.code) return

    if (await handleVerifyTac(tac)) {
      setTac('')
    }
  }

  return (
    <div className="login-form">
      <form
        className="login-form__form"
        noValidate
        onSubmit={(event) => void handleSubmit(event)}
      >
        {error ? <Alert variant="error">{error}</Alert> : null}
        {message ? <p role="status">{message}</p> : null}

        <FormField
          label={t('auth.email')}
          htmlFor="login-email"
          error={fieldErrors.email}
          className={fieldErrors.email ? 'login-form__field--error' : ''}
        >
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
            disabled={busy}
            onChange={(event) => {
              setEmail(event.target.value)
              setTac('')
              setFieldErrors({ email: '', code: '' })
              resetChallenge()
            }}
          />
        </FormField>

        <FormField
          label={t('auth.emailCode')}
          htmlFor="login-tac"
          error={fieldErrors.code}
          className={fieldErrors.code ? 'login-form__field--error' : ''}
        >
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
              disabled={busy}
              onChange={(event) => {
                setTac(event.target.value.replace(/\D/g, '').slice(0, 6))
                if (fieldErrors.code) {
                  setFieldErrors((current) => ({ ...current, code: '' }))
                }
              }}
            />

            <button
              type="button"
              className="login-form__tac-send"
              onClick={() => void sendTac()}
              disabled={busy || Boolean(emailError) || resendCooldown > 0}
            >
              {sendingTac
                ? t('auth.sendingTac')
                : resendCooldown > 0
                  ? `Resend OTP in ${cooldownLabel}`
                  : hasChallenge
                    ? t('auth.resendTac')
                    : t('auth.sendTac')}
            </button>
          </div>
        </FormField>

        <Button type="submit" fullWidth size="lg" disabled={busy || !hasChallenge}>
          {isSubmitting ? t('auth.signingIn') : t('auth.signInButton')}
        </Button>
      </form>

      <div className="login-form__divider">
        <span>{t('auth.orSignInWith')}</span>
      </div>

      <fieldset disabled style={{ border: 0, margin: 0, padding: 0, minWidth: 0 }}>
        <SocialAuthButtons />
      </fieldset>
    </div>
  )
}