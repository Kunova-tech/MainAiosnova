import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { IconShield } from '@/components/icons/Icons'
import { Button } from '@/components/ui/Button'
import { FormField } from '@/components/ui/FormField'
import { ApiError } from '@/services/httpClient'
import { useAuthStore } from '@/stores/authStore'
import { AuthLoginComponent } from '../components/AuthLoginComponent'
import { AuthenticatorQr } from '../components/AuthenticatorQr'
import { MfaCodeInput } from '../components/MfaCodeInput'
import {
  confirmLoginMfaSetup,
  fetchMainSessionUser,
  startLoginMfaSetup,
  type MainMfaSetupResponse,
} from '../services/authService'
import './AuthForm.css'
import './MfaChallengePage.css'
import './LoginMfaSetupPage.css'

export function LoginMfaSetupPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const ticket = useAuthStore((state) => state.mfaSetupTicket)
  const signedIn = useAuthStore((state) => Boolean(state.accessToken && state.user))
  const [setup, setSetup] = useState<MainMfaSetupResponse | null>(null)
  const [code, setCode] = useState('')
  const [issuedSessionToken, setIssuedSessionToken] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [terminal, setTerminal] = useState(false)
  const [errorKey, setErrorKey] = useState('')
  const [revision, setRevision] = useState(0)
  const inFlight = useRef(false)

  const handleFailure = useCallback((error: unknown, confirming: boolean) => {
    const store = useAuthStore.getState()
    if (store.mfaSetupTicket !== ticket) return

    const status = error instanceof ApiError ? error.status : undefined
    if (status === 401 || status === 403 || status === 409 || status === 410) {
      setTerminal(true)
      setSetup(null)
      setIssuedSessionToken(null)
      setErrorKey('auth.loginMfaSetupRestart')
      store.setMfaSetupTicket(null)
      return
    }

    setErrorKey(
      confirming && status === 400
        ? 'auth.invitationCodeInvalid'
        : 'auth.loginMfaSetupFailed',
    )
  }, [ticket])

  useEffect(() => {
    if (!ticket && !terminal) {
      navigate(signedIn ? '/onboarding/requests' : '/login', { replace: true })
    }
  }, [ticket, terminal, signedIn, navigate])

  useEffect(() => {
    if (!ticket) return

    const controller = new AbortController()
    setLoading(true)
    setErrorKey('')
    setSetup(null)
    setCode('')
    setIssuedSessionToken(null)

    startLoginMfaSetup(ticket, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setSetup(result)
      })
      .catch((error) => {
        if (!controller.signal.aborted) handleFailure(error, false)
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })

    return () => controller.abort()
  }, [ticket, revision, handleFailure])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!ticket || !setup || terminal || inFlight.current) return
    if (!issuedSessionToken && !/^[0-9]{6}$/.test(code)) return

    inFlight.current = true
    setBusy(true)
    setErrorKey('')

    let sessionToken = issuedSessionToken

    try {
      if (!sessionToken) {
        const result = await confirmLoginMfaSetup(ticket, code)
        if (useAuthStore.getState().mfaSetupTicket !== ticket) return

        sessionToken = result.sessionToken
        setIssuedSessionToken(sessionToken)
      }

      const user = await fetchMainSessionUser(sessionToken)
      const store = useAuthStore.getState()
      if (store.mfaSetupTicket !== ticket) return

      store.setSession(sessionToken, user)
      navigate('/onboarding/requests', { replace: true })
    } catch (error) {
      handleFailure(error, sessionToken === null)
    } finally {
      inFlight.current = false
      setBusy(false)
    }
  }

  if (!ticket && !terminal) return null

  return (
    <AuthLoginComponent
      className="login-mfa-setup"
      title={t('auth.loginMfaSetupTitle')}
      subtitle={t('auth.loginMfaSetupSubtitle')}
      ariaLabel={t('auth.workspaceLabel')}
      titleId="login-mfa-setup-title"
      icon={<IconShield />}
    >
      <form className="auth-form mfa-challenge" onSubmit={(event) => void submit(event)}>
        {loading && !terminal && <p role="status">{t('auth.preparingSetup')}</p>}

        {setup && !issuedSessionToken && (
          <section className="login-mfa-setup__scan" aria-labelledby="login-mfa-scan-title">
            <div className="login-mfa-setup__step">
              <span className="login-mfa-setup__number" aria-hidden="true">1</span>
              <div>
                <h3 id="login-mfa-scan-title">{t('auth.loginMfaScanTitle')}</h3>
                <p>{t('auth.loginMfaScanHint')}</p>
              </div>
            </div>
            <AuthenticatorQr setup={setup} disabled={busy} />
          </section>
        )}

        {errorKey && (
          <p role="alert" className="ui-form-field__error">
            {issuedSessionToken
              ? t('auth.loginMfaSessionLoadFailed', {
                  defaultValue: 'Authenticator set up. Could not finish signing in. Try again.',
                })
              : t(errorKey)}
          </p>
        )}

        {!loading && !setup && !terminal && (
          <Button type="button" variant="secondary" onClick={() => setRevision((value) => value + 1)}>
            {t('auth.loginMfaSetupRetry')}
          </Button>
        )}

        {setup && !issuedSessionToken && (
          <FormField
            className="login-mfa-setup__verify"
            label={
              <span className="login-mfa-setup__step">
                <span className="login-mfa-setup__number" aria-hidden="true">2</span>
                {t('auth.verificationCode')}
              </span>
            }
            htmlFor="login-mfa-setup-code"
            hint={t('auth.mfaLatestCodeHint')}
          >
            <MfaCodeInput
              id="login-mfa-setup-code"
              value={code}
              onChange={setCode}
              disabled={busy}
              hasError={Boolean(errorKey)}
              segmented
            />
          </FormField>
        )}

        {setup && (
          <Button
            type="submit"
            fullWidth
            size="lg"
            disabled={busy || (!issuedSessionToken && code.length !== 6)}
          >
            {busy
              ? t('auth.verifying')
              : issuedSessionToken
                ? t('auth.loginMfaSessionRetry', { defaultValue: 'Retry sign-in' })
                : t('auth.mfaVerifyContinue')}
          </Button>
        )}

        <Link
          className="mfa-challenge__back"
          to="/login"
          onClick={(event) => {
            if (inFlight.current) {
              event.preventDefault()
              return
            }
            useAuthStore.getState().setMfaSetupTicket(null)
          }}
        >
          {t('auth.backToSignIn')}
        </Link>
      </form>
    </AuthLoginComponent>
  )
}