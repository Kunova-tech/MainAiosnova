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

export type OnboardingRequest = {
  requestId: string
  payload: CreateMerchantPayload
  status: 'PENDING'
}

// Local demo only. Keep storage behind the adapter and clear it on page reload.
const mockRequests: OnboardingRequest[] = []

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
    if (groupNames.has(name)) throw new Error(`Group Name “${group.name}” is already in this request.`)
    groupNames.add(name)
  }

  const companies = [...payload.groups.flatMap((group) => group.companies), ...payload.independentCompanies]
  const companyCodes = new Set<string>()
  for (const company of companies) {
    if (!company.code || !company.name) throw new Error('Enter a code and name for every Company.')
    const code = company.code.toLowerCase()
    if (companyCodes.has(code)) throw new Error(`Company Code “${company.code}” is already in this request.`)
    companyCodes.add(code)
  }
}

export const onboardingApi = {
  async list(): Promise<OnboardingRequest[]> {
    return [...mockRequests]
  },

  async create(draft: CreateMerchantPayload): Promise<OnboardingRequest> {
    const payload: CreateMerchantPayload = {
      merchantName: draft.merchantName.trim(),
      owner: {
        fullName: draft.owner.fullName.trim(),
        email: draft.owner.email.trim(),
        phone: draft.owner.phone.trim(),
      },
      groups: draft.groups.map(({ name, companies }) => ({ name: name.trim(), companies: companies.map(normalizeCompany) })),
      independentCompanies: draft.independentCompanies.map(normalizeCompany),
    }
    validate(payload)
    const request: OnboardingRequest = { requestId: crypto.randomUUID(), payload, status: 'PENDING' }
    mockRequests.unshift(request)
    return request
  },
}
