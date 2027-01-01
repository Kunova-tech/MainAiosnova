import { ApiError, apiRequest } from '@/services/httpClient'
import { useAuthStore } from '@/stores/authStore'
import type {
  ForgotPasswordRequest,
  InvitationDetails,
  InvitationMfaSetup,
  ActivatedAccount,
  LoginRequest,
  LoginResponse,
  LoginSuccessResponse,
  MfaDisableResponse,
  MfaSetupConfirmResponse,
  MfaSetupStartResponse,
  MfaVerifyRequest,
  MessageResponse,
  ResetPasswordRequest

} from '@/modules/core/auth/types/auth'
import { isMfaRequired, isMfaSetupRequired } from '@/modules/core/auth/types/auth'

export async function fetchInvitation(token: string) {
  return apiRequest<InvitationDetails>(`/api/auth/invitations/${encodeURIComponent(token)}`)
}

export async function startInvitationMfa(token: string) {
  return apiRequest<InvitationMfaSetup>(`/api/auth/invitations/${encodeURIComponent(token)}/mfa/start`, {
    method: 'POST',
  })
}

export async function activateInvitation(token: string, code: string) {
  return apiRequest<ActivatedAccount>(`/api/auth/invitations/${encodeURIComponent(token)}/activate`, {
    method: 'POST', body: { code },
  })
}

export async function login(payload: LoginRequest): Promise<LoginResponse> {
  const data = await apiRequest<LoginResponse>('/api/auth/login', {
    method: 'POST',
    body: payload,
  })

  if (isMfaSetupRequired(data)) {
    useAuthStore.getState().setMfaSetupTicket(data.setupTicket)
    return data
  }
  if (isMfaRequired(data)) {
    useAuthStore.getState().setMfaTicket(data.mfaTicket)
    return data
  }

  useAuthStore.getState().setSession(data.accessToken, data.user)
  return data
}

type MainTacSendResponse = {
  challengeRef: string
  message: string
  resendCooldown?: number
}

type MainTacVerifyResponse = {
  ticket: string
  expiresAt: string
  nextStep: 'MFA_SETUP' | 'MFA_VERIFY'
}


export function requestLoginTac(payload: { email: string }) {
  return apiRequest<MainTacSendResponse>('/main-api/auth/login/tac/send', {
    method: 'POST',
    body: { email: payload.email.trim() },
  })
}

export async function verifyLoginTac(payload: { challengeRef: string; code: string }) {
  const response = await apiRequest<MainTacVerifyResponse>('/main-api/auth/login/tac/verify', {
    method: 'POST',
    body: payload,
    cache: 'no-store',
  })

  const store = useAuthStore.getState()
  if (response.nextStep === 'MFA_SETUP') {
    store.setMfaSetupTicket(response.ticket)
  } else if (response.nextStep === 'MFA_VERIFY') {
    store.setMfaTicket(response.ticket)
  } else {
    throw new Error('Email OTP response did not include a valid MFA next step.')
  }

  return response
}

type MainMfaVerifyResponse = {
  sessionToken: string
  expiresAt: string
}

type MainSessionResponse = {
  adminUserId: number
  email: string
  expiresAt: string
  superAdmin: boolean
  sessionToken?: string
}

function toMainSessionUser(admin: MainSessionResponse) {
  return {
    id: String(admin.adminUserId),
    email: admin.email,
    name: admin.email,
    mfaEnabled: true,
    profileComplete: true,
    superAdmin: admin.superAdmin,
  }
}

export async function fetchMainSessionUser(sessionToken: string) {
  const admin = await apiRequest<MainSessionResponse>('/main-api/auth/session', {
    bearerToken: sessionToken,
    cache: 'no-store',
  })
  return toMainSessionUser(admin)
}

export async function verifyMfa({ mfaTicket, code }: MfaVerifyRequest): Promise<void> {
  const { sessionToken } = await apiRequest<MainMfaVerifyResponse>(
    '/main-api/auth/mfa/verify',
    {
      method: 'POST',
      bearerToken: mfaTicket,
      body: { code },
      cache: 'no-store',
    },
  )

  const user = await fetchMainSessionUser(sessionToken)
  useAuthStore.getState().setSession(sessionToken, user)
}

export type MainMfaSetupResponse = {
  qrCodeSvg: string
}

export function startLoginMfaSetup(setupTicket: string, signal?: AbortSignal) {
  return apiRequest<MainMfaSetupResponse>('/main-api/auth/mfa/setup', {
    method: 'POST',
    bearerToken: setupTicket,
    cache: 'no-store',
    signal,
  })
}

export function confirmLoginMfaSetup(setupTicket: string, code: string) {
  return apiRequest<MainMfaVerifyResponse>('/main-api/auth/mfa/setup/confirm', {
    method: 'POST',
    bearerToken: setupTicket,
    body: { code },
    cache: 'no-store',
  })
}

export async function logout(): Promise<void> {
  const { accessToken, clearSession } = useAuthStore.getState()

  if (!accessToken) {
    clearSession()
    return
  }

  try {
    await apiRequest<void>('/main-api/auth/logout', {
      method: 'POST',
      bearerToken: accessToken,
    })
  } catch (err) {
    if (!(err instanceof ApiError && err.status === 401)) {
      throw err
    }
  }

  if (useAuthStore.getState().accessToken === accessToken) {
    clearSession()
  }
}

export type OAuthProvider = 'google' | 'apple'

export async function startOAuth(provider: OAuthProvider): Promise<string> {
  const data = await apiRequest<{ redirectUrl: string }>(`/api/auth/oauth/${provider}/start`)
  return data.redirectUrl
}

export async function completeOAuth(provider: OAuthProvider): Promise<LoginSuccessResponse> {
  const localTest =
    import.meta.env.VITE_AI_BACKEND_MODE?.trim() !== 'main' &&
    provider === 'google' &&
    import.meta.env.DEV &&
    import.meta.env.VITE_LOCAL_TEST_LOGIN === 'true' &&
    ['localhost', '127.0.0.1', '[::1]'].includes(
      window.location.hostname,
    )
  const data = await apiRequest<LoginSuccessResponse>(localTest ? '/api/auth/local-test-login' : `/api/auth/oauth/${provider}/callback`, localTest ? { method: 'POST' } : {})
  useAuthStore.getState().setSession(data.accessToken, data.user)
  return data
}

export async function forgotPassword(payload: ForgotPasswordRequest) {
  return apiRequest<MessageResponse & { demoResetToken?: string }>('/api/auth/password/forgot', {
    method: 'POST',
    body: payload,
  })
}

export async function resetPassword(payload: ResetPasswordRequest) {
  return apiRequest<MessageResponse>('/api/auth/password/reset', {
    method: 'POST',
    body: payload,
  })
}

export async function setOwnPassword(password: string) {
  return apiRequest<MessageResponse>('/api/auth/password/set', {
    method: 'POST',
    auth: true,
    body: { password },
  })
}

export async function startMfaSetup() {
  return apiRequest<MfaSetupStartResponse>('/api/auth/mfa/setup/start', {
    method: 'POST',
    auth: true,
  })
}

export async function confirmMfaSetup(code: string) {
  const data = await apiRequest<MfaSetupConfirmResponse>('/api/auth/mfa/setup/confirm', {
    method: 'POST',
    auth: true,
    body: { code },
  })
  useAuthStore.getState().setUser(data.user)
  return data
}

export async function disableMfa(code: string) {
  const data = await apiRequest<MfaDisableResponse>('/api/auth/mfa/disable', {
    method: 'POST',
    auth: true,
    body: { code },
  })
  useAuthStore.getState().setUser(data.user)
  return data
}

export async function hydrateMainSession(): Promise<void> {
  const store = useAuthStore.getState()
  try {
    const session = await apiRequest<MainSessionResponse>('/main-api/auth/session', {
      headers: { 'X-Main-Session-Restore': '1' },
      cache: 'no-store',
    })
    if (session.sessionToken) {
      store.setSession(session.sessionToken, toMainSessionUser(session))
    }
  } catch {
    store.clearSession()
  } finally {
    store.setHydrated(true)
  }
}
