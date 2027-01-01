import { apiRequest } from '@/services/httpClient'
import type { MerchantStatus } from './onboardingApi'

const MERCHANTS_PATH = '/main-api/admin/merchants'

export type NovaCompany = { id: string; code: string; name: string }
export type NovaGroup = { id: string; name: string; companies: NovaCompany[] }

/** A merchant as it is in AIOSNova now, whoever onboarded it. */
export type NovaMerchant = {
  id: string
  name: string
  status: MerchantStatus
  ownerName: string | null
  ownerEmail: string
  groups: NovaGroup[]
  independentCompanies: NovaCompany[]
}

/** Neither id opens the whole merchant. */
export type EntryTarget = { merchantId: string; groupId?: string; companyId?: string }

export const merchantAccessApi = {
  list(signal?: AbortSignal): Promise<NovaMerchant[]> {
    return apiRequest<NovaMerchant[]>(MERCHANTS_PATH, { auth: true, skipRefresh: true, cache: 'no-store', signal })
  },

  /** The returned link works once, within a minute. */
  async enter({ merchantId, groupId, companyId }: EntryTarget): Promise<string> {
    const { url } = await apiRequest<{ url: string }>(`${MERCHANTS_PATH}/${encodeURIComponent(merchantId)}/enter`, {
      method: 'POST', body: { groupId, companyId }, auth: true, skipRefresh: true,
    })
    return url
  },
}
