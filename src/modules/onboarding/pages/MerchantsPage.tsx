import { useEffect, useMemo, useState } from 'react'
import { Alert } from '@/components/ui/Alert'
import { DataTable } from '@/components/ui/DataTable'
import { GlassButton } from '@/components/ui/GlassButton'
import { SearchField } from '@/components/ui/SearchField'
import { TablePanel } from '@/components/ui/TablePanel'
import { merchantState, MerchantStateBadge } from '../components/merchantState'
import { merchantAccessApi, type EntryTarget, type NovaCompany, type NovaMerchant } from '../services/merchantAccessApi'

/** A matching merchant or group keeps everything in it; otherwise only its matching parts stay. */
function search(merchants: NovaMerchant[], query: string): NovaMerchant[] {
  const text = query.trim().toLowerCase()
  if (!text) return merchants
  const has = (...values: (string | null)[]) => values.some(value => value?.toLowerCase().includes(text))
  const companies = (items: NovaCompany[]) => items.filter(company => has(company.name, company.code))

  return merchants.flatMap(merchant => {
    if (has(merchant.name, merchant.ownerName, merchant.ownerEmail)) return [merchant]
    const groups = merchant.groups.flatMap(group => {
      if (has(group.name)) return [group]
      const matching = companies(group.companies)
      return matching.length ? [{ ...group, companies: matching }] : []
    })
    const independentCompanies = companies(merchant.independentCompanies)
    return groups.length || independentCompanies.length ? [{ ...merchant, groups, independentCompanies }] : []
  })
}

export function MerchantsPage() {
  const [merchants, setMerchants] = useState<NovaMerchant[] | null>(null)
  const [query, setQuery] = useState('')
  const [error, setError] = useState('')
  const [entering, setEntering] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    merchantAccessApi.list(controller.signal).then(setMerchants).catch((cause: unknown) => {
      if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : 'Could not load merchants.')
    })
    return () => controller.abort()
  }, [])

  const shown = useMemo(() => search(merchants ?? [], query), [merchants, query])

  async function enter(target: EntryTarget) {
    // Browsers only allow a new tab during the click itself, before the link is known.
    const tab = window.open('', '_blank')
    if (tab) tab.opener = null
    setEntering(target.companyId ?? target.groupId ?? target.merchantId)
    setError('')
    try {
      const url = await merchantAccessApi.enter(target)
      if (tab) tab.location.replace(url)
      else window.location.assign(url)
    } catch (cause) {
      tab?.close()
      setError(cause instanceof Error ? cause.message : 'Could not enter this merchant.')
    } finally {
      setEntering('')
    }
  }

  function enterCell(name: string, target: EntryTarget, disabled: boolean) {
    const id = target.companyId ?? target.groupId ?? target.merchantId
    return (
      <td className="onboarding-actions-column">
        <GlassButton disabled={disabled || entering !== ''} aria-busy={entering === id}
          aria-label={`Enter ${name}`} onClick={() => void enter(target)}>
          {entering === id ? 'Opening…' : 'Enter'}
        </GlassButton>
      </td>
    )
  }

  function companyRows(merchant: NovaMerchant, companies: NovaCompany[], level: 1 | 2) {
    return companies.map(company => (
      <tr key={company.id}>
        <td><div className={`onboarding-tree-level-${level}`}>
          {company.name} <span className="onboarding-organization-detail">{company.code}</span>
        </div></td>
        <td>Company</td>
        <td />
        {enterCell(company.name, { merchantId: merchant.id, companyId: company.id }, merchant.status === 'disabled')}
      </tr>
    ))
  }

  return (
    <TablePanel
      className="onboarding-page onboarding-requests-panel"
      aria-labelledby="merchants-heading"
      header={(
        <header className="onboarding-page-heading ui-table-panel__header">
          <h1 id="merchants-heading">Merchants</h1>
          <SearchField aria-label="Search merchants" placeholder="Search merchant, group or company"
            value={query} onChange={event => setQuery(event.target.value)} />
        </header>
      )}
    >
      {error && <Alert variant="error">{error}</Alert>}
      <DataTable className="onboarding-table" ariaLabel="Merchants" ariaBusy={merchants === null && !error}>
        <thead>
          <tr>
            <th scope="col">Name</th>
            <th scope="col">Type</th>
            <th scope="col">Status</th>
            <th scope="col" className="onboarding-actions-column">Actions</th>
          </tr>
        </thead>
        {shown.map(merchant => (
          <tbody key={merchant.id}>
            <tr className="onboarding-tree-merchant">
              <td>
                <strong>{merchant.name}</strong>
                <p className="onboarding-action-feedback">{merchant.ownerEmail}</p>
              </td>
              <td>Merchant</td>
              <td><MerchantStateBadge state={merchantState('COMPLETED', merchant.status)} /></td>
              {enterCell(merchant.name, { merchantId: merchant.id }, merchant.status === 'disabled')}
            </tr>
            {merchant.groups.flatMap(group => [
              <tr key={group.id}>
                <td><div className="onboarding-tree-level-1">{group.name}</div></td>
                <td>Group</td>
                <td />
                {enterCell(group.name, { merchantId: merchant.id, groupId: group.id }, merchant.status === 'disabled')}
              </tr>,
              ...companyRows(merchant, group.companies, 2),
            ])}
            {companyRows(merchant, merchant.independentCompanies, 1)}
          </tbody>
        ))}
        {!shown.length && (
          <tbody>
            <tr>
              <td colSpan={4} className="onboarding-table-message">
                {merchants ? (query ? 'Nothing matches your search.' : 'No merchants yet.') : error ? 'Merchants are not available.' : 'Loading merchants…'}
              </td>
            </tr>
          </tbody>
        )}
      </DataTable>
    </TablePanel>
  )
}
