import { apiRequest } from '@/services/httpClient'

const REQUESTS_PATH = '/main-api/admin/onboarding/requests'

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

export type OnboardingRequest = {
  requestId: string
  payload: CreateMerchantPayload
  status: OnboardingStatus
}

export type OnboardingSubmissionResult = {
  requestId: string
  status: OnboardingStatus
  aiosnovaMerchantId: string | null
}

export type OwnerInvitationStatus = {
  merchantId: string
  invitationStatus: string
  expiresAt: string | null
  invitationExpired: boolean
  ownerActivated: boolean
  canResend: boolean
}

export type OwnerInvitationResendResult = {
  merchantId: string
  invitationId: string
  invitationStatus: 'pending' | 'sent'
}

function normalizeCompany({ code, name }: CompanyDraft): CompanyDraft {
  return { code: code.trim(), name: name.trim() }
}

function validate(payload: CreateMerchantPayload) {
  if (!payload.merchantName || !payload.owner.fullName || !payload.owner.email || !payload.owner.phone) {
    throw new Error('Fill in all Merchant & Owner fields.')
  }

  if (!payload.groups.length && !payload.independentCompanies.length) {
    throw new Error('Add at least one Group or Company.')
  }

  const groupNames = new Set<string>()
  for (const group of payload.groups) {
    if (!group.name) throw new Error('Enter a name for every Group.')

    const name = group.name.toLowerCase()
    if (groupNames.has(name)) {
      throw new Error(`Group Name “${group.name}” is already in this request.`)
    }
    groupNames.add(name)
  }

  const companies = [
    ...payload.groups.flatMap((group) => group.companies),
    ...payload.independentCompanies,
  ]
  const companyCodes = new Set<string>()

  for (const company of companies) {
    if (!company.code || !company.name) {
      throw new Error('Enter a code and name for every Company.')
    }
    const code = company.code.toLowerCase()
    if (companyCodes.has(code)) {
      throw new Error(`Company Code “${company.code}” is already in this request.`)
    }
    companyCodes.add(code)
  }
}

export const onboardingApi = {
  list(): Promise<OnboardingRequest[]> {
    return apiRequest<OnboardingRequest[]>(REQUESTS_PATH, {
      auth: true,
      skipRefresh: true,
      cache: 'no-store',
    })
  },

  async create(draft: CreateMerchantPayload): Promise<OnboardingRequest> {
    const payload: CreateMerchantPayload = {
      merchantName: draft.merchantName.trim(),
      owner: {
        fullName: draft.owner.fullName.trim(),
        email: draft.owner.email.trim(),
        phone: draft.owner.phone.trim(),
      },
      groups: draft.groups.map(({ name, companies }) => ({
        name: name.trim(),
        companies: companies.map(normalizeCompany),
      })),
      independentCompanies: draft.independentCompanies.map(normalizeCompany),
    }

    validate(payload)

    return apiRequest<OnboardingRequest>(REQUESTS_PATH, {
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