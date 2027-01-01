import { apiRequest } from '@/services/httpClient'

const REQUESTS_PATH = '/main-api/admin/onboarding/requests'
export const OWNER_PHONE_HINT = '8–14 digits. Country code is optional.'

function ownerPhoneError(phone: string): string {
  if (!phone) return 'Phone number is required.'
  if (/\s/.test(phone)) return 'Remove spaces from the phone number.'
  if (/[^0-9+]/.test(phone)) return 'Use digits only, with an optional + at the start.'
  if (phone.includes('+', 1)) return 'Use + only once, at the start.'

  const digits = phone.startsWith('+') ? phone.slice(1) : phone
  if (digits.length > 14) return 'Enter no more than 14 digits.'
  if (digits.length < 8) return 'Enter at least 8 digits.'
  return ''
}

function nameError(value: string, label: string): string {
  const name = value.trim()
  if (!name) return `${label} is required.`
  if (name.length > 200) return `${label} cannot exceed 200 characters.`
  if (!/[\p{L}\p{N}]/u.test(name)) return `${label} must include a letter or number.`
  return ''
}

export function ownerEmailError(value: string): string {
  const email = value.trim()
  if (!email) return 'Owner email is required.'
  if (email.length > 254) return 'Owner email cannot exceed 254 characters.'
  if (/\s/.test(email)) return 'Remove spaces from the email address.'
  const [local, domain, extra] = email.split('@')
  if (!local || !domain || extra !== undefined) return 'Enter an email address like name@example.com.'
  if (local.length > 64) return 'Use at most 64 characters before @.'
  if (!/^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+$/i.test(local) || local.startsWith('.') || local.endsWith('.') || local.includes('..')) {
    return 'Check the characters and dots before @.'
  }
  if (!domain.includes('.') || domain.split('.').some(label => !/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/i.test(label))) {
    return 'Enter a valid email domain, such as example.com.'
  }
  return ''
}

export function merchantDetailsErrors(merchantName: string, owner: CreateMerchantPayload['owner']) {
  return {
    merchantName: nameError(merchantName, 'Merchant name'),
    ownerName: nameError(owner.fullName, 'Owner name'),
    ownerEmail: ownerEmailError(owner.email),
    ownerPhone: ownerPhoneError(owner.phone),
  }
}

export type CompanyDraft = {
  code: string
  name: string
}

export type CreateMerchantPayload = {
  merchantName: string
  owner: { fullName: string; email: string; phone: string }
  groups: { name: string; companies: CompanyDraft[] }[]
  independentCompanies: CompanyDraft[]
}

export type OnboardingStatus = 'PENDING' | 'COMPLETED'
export type OnboardingFailureReason = 'OWNER_EMAIL_IN_USE' | null

export type OnboardingRequest = {
  requestId: string
  merchantName: string
  ownerName: string
  ownerEmail: string
  ownerPhone: string
  status: OnboardingStatus
  aiosnovaMerchantId: string | null
  failureReason?: OnboardingFailureReason
}

export type CreatedOnboardingRequest = {
  requestId: string
  payload: CreateMerchantPayload
  status: OnboardingStatus
}

export type OnboardingSubmissionResult = {
  requestId: string
  status: OnboardingStatus
  aiosnovaMerchantId: string | null
  failureReason?: OnboardingFailureReason
}

export type OwnerInvitationStatus = {
  merchantId: string
  invitationStatus: string
  expiresAt: string | null
  invitationExpired: boolean
  ownerActivated: boolean
  canResend: boolean
  /** Missing while AIOSNova runs an older version. */
  merchantStatus?: MerchantStatus
}

export type MerchantStatus = 'pending' | 'active' | 'disabled'

export type OnboardingHistoryEntry = {
  id: number
  action: string
  adminEmail: string
  changes: Record<string, { from: string | null; to: string | null }>
  at: string
}

export type OnboardingRequestDetail = {
  requestId: string
  payload: CreateMerchantPayload
  status: OnboardingStatus
  aiosnovaMerchantId: string | null
  failureReason: OnboardingFailureReason
  version: number
  createdBy: string
  createdAt: string
  history: OnboardingHistoryEntry[]
}

/**
 * An activated Owner manages their own details, so `owner` is then left out. Once AIOSNova has created the
 * merchant, groups and companies it does not have yet are added; leaving them all out changes none.
 */
export type OnboardingRequestUpdate = {
  version: number
  merchantName: string
  owner?: CreateMerchantPayload['owner']
  groups?: CreateMerchantPayload['groups']
  independentCompanies?: CompanyDraft[]
}

export type OwnerInvitationResendResult = {
  merchantId: string
  invitationId: string
  invitationStatus: 'pending' | 'sent'
}

function normalizeCompany({ code, name }: CompanyDraft): CompanyDraft {
  return { code: code.trim(), name: name.trim() }
}

export type Organizations = Pick<CreateMerchantPayload, 'groups' | 'independentCompanies'>

export function organizationFieldError(
  value: string,
  label: 'Group name' | 'Company name' | 'Company code',
  existing: Set<string>,
): string {
  const trimmed = value.trim()
  if (label === 'Company code') {
    if (!trimmed) return 'Company code is required.'
    if (trimmed.length > 64) return 'Company code cannot exceed 64 characters.'
    if (!/^[\p{L}\p{N}._-]+$/u.test(trimmed) || !/[\p{L}\p{N}]/u.test(trimmed)) {
      return 'Include a letter or number. Only dots, hyphens and underscores are allowed as separators.'
    }
  } else {
    const error = nameError(trimmed, label)
    if (error) return error
  }
  return existing.has(trimmed.toLowerCase()) ? `${label} is already in use.` : ''
}

export function organizationError({ groups, independentCompanies }: Organizations): string {
  if (!groups.length && !independentCompanies.length) return 'Add at least one Group or Company.'
  const groupNames = new Set<string>()
  const companyNames = new Set<string>()
  const companyCodes = new Set<string>()
  for (const group of groups) {
    const error = organizationFieldError(group.name, 'Group name', groupNames)
    if (error) return error
    groupNames.add(group.name.trim().toLowerCase())
  }
  for (const company of [...groups.flatMap(group => group.companies), ...independentCompanies]) {
    const error = organizationFieldError(company.code, 'Company code', companyCodes)
      || organizationFieldError(company.name, 'Company name', companyNames)
    if (error) return error
    companyCodes.add(company.code.trim().toLowerCase())
    companyNames.add(company.name.trim().toLowerCase())
  }
  return ''
}

function validate(payload: CreateMerchantPayload) {
  const detailError = Object.values(merchantDetailsErrors(payload.merchantName, payload.owner)).find(Boolean)
  if (detailError) throw new Error(detailError)

  const orgError = organizationError(payload)
  if (orgError) throw new Error(orgError)
}

function normalize(draft: CreateMerchantPayload): CreateMerchantPayload {
  return {
    merchantName: draft.merchantName.trim(),
    owner: {
      fullName: draft.owner.fullName.trim(),
      email: draft.owner.email.trim(),
      phone: draft.owner.phone,
    },
    groups: draft.groups.map(({ name, companies }) => ({
      name: name.trim(),
      companies: companies.map(normalizeCompany),
    })),
    independentCompanies: draft.independentCompanies.map(normalizeCompany),
  }
}

function requestPath(requestId: string): string {
  return `${REQUESTS_PATH}/${encodeURIComponent(requestId)}`
}

export const onboardingApi = {
  list(): Promise<OnboardingRequest[]> {
    return apiRequest<OnboardingRequest[]>(REQUESTS_PATH, {
      auth: true,
      skipRefresh: true,
      cache: 'no-store',
    })
  },

  get(requestId: string, signal?: AbortSignal): Promise<OnboardingRequestDetail> {
    return apiRequest<OnboardingRequestDetail>(requestPath(requestId), {
      auth: true, skipRefresh: true, cache: 'no-store', signal,
    })
  },

  /** The groups and companies the merchant has in AIOSNova now. */
  getOrganizations(requestId: string, signal?: AbortSignal): Promise<Organizations> {
    return apiRequest<Organizations>(`${requestPath(requestId)}/organization`, {
      auth: true, skipRefresh: true, cache: 'no-store', signal,
    })
  },

  update(
    requestId: string,
    version: number,
    draft: CreateMerchantPayload,
    locked: { owner: boolean; organizations: boolean },
  ): Promise<OnboardingSubmissionResult> {
    const payload = normalize(draft)
    validate(payload)
    const { merchantName, owner, groups, independentCompanies } = payload
    const body: OnboardingRequestUpdate = {
      version,
      merchantName,
      ...(locked.owner ? {} : { owner }),
      ...(locked.organizations ? {} : { groups, independentCompanies }),
    }
    return apiRequest<OnboardingSubmissionResult>(requestPath(requestId), {
      method: 'PUT', body, auth: true, skipRefresh: true,
    })
  },

  remove(requestId: string): Promise<void> {
    return apiRequest<void>(requestPath(requestId), { method: 'DELETE', auth: true, skipRefresh: true })
  },

  setEnabled(requestId: string, enabled: boolean): Promise<void> {
    return apiRequest<void>(`${requestPath(requestId)}/${enabled ? 'enable' : 'disable'}`, {
      method: 'POST', auth: true, skipRefresh: true,
    })
  },

  async create(draft: CreateMerchantPayload): Promise<CreatedOnboardingRequest> {
    const payload = normalize(draft)
    validate(payload)

    return apiRequest<CreatedOnboardingRequest>(REQUESTS_PATH, {
      method: 'POST',
      body: payload,
      auth: true,
      skipRefresh: true,
    })
  },

  submit(requestId: string): Promise<OnboardingSubmissionResult> {
    return apiRequest<OnboardingSubmissionResult>(
      `${REQUESTS_PATH}/${encodeURIComponent(requestId)}/submit`,
      {
        method: 'POST',
        auth: true,
        skipRefresh: true,
      },
    )
  },

  changeOwnerEmail(requestId: string, ownerEmail: string): Promise<OnboardingSubmissionResult> {
    return apiRequest<OnboardingSubmissionResult>(
      `${REQUESTS_PATH}/${encodeURIComponent(requestId)}/owner-email`,
      { method: 'POST', body: { ownerEmail: ownerEmail.trim() }, auth: true, skipRefresh: true },
    )
  },

  getOwnerInvitationStatus(
    requestId: string,
    signal?: AbortSignal,
  ): Promise<OwnerInvitationStatus> {
    return apiRequest<OwnerInvitationStatus>(
      `${REQUESTS_PATH}/${encodeURIComponent(requestId)}/owner-invitation`,
      { auth: true, skipRefresh: true, cache: 'no-store', signal },
    )
  },

  resendOwnerInvitation(requestId: string): Promise<OwnerInvitationResendResult> {
    return apiRequest<OwnerInvitationResendResult>(
      `${REQUESTS_PATH}/${encodeURIComponent(requestId)}/owner-invitation/resend`,
      { method: 'POST', auth: true, skipRefresh: true },
    )
  },
}
