import { useEffect, useMemo, useState } from 'react'
import { IconChevronDown } from '@/components/icons/Icons'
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

function contents({ groups, independentCompanies }: NovaMerchant): string {
  const companies = groups.reduce((total, group) => total + group.companies.length, independentCompanies.length)
  const parts = [
    groups.length && `${groups.length} ${groups.length === 1 ? 'group' : 'groups'}`,
    companies && `${companies} ${companies === 1 ? 'company' : 'companies'}`,
  ]
  return parts.filter(Boolean).join(' · ')
}

export function MerchantsPage() {
  const [merchants, setMerchants] = useState<NovaMerchant[] | null>(null)
  const [query, setQuery] = useState('')
  const [error, setError] = useState('')
  const [entering, setEntering] = useState('')
  const [opened, setOpened] = useState<ReadonlySet<string>>(new Set())

  useEffect(() => {
    const controller = new AbortController()
    merchantAccessApi.list(controller.signal).then(setMerchants).catch((cause: unknown) => {
      if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : 'Could not load merchants.')
    })
    return () => controller.abort()
  }, [])

  const shown = useMemo(() => search(merchants ?? [], query), [merchants, query])

  function toggle(id: string) {
    setOpened(current => {
      const next = new Set(current)
      if (!next.delete(id)) next.add(id)
      return next
    })
  }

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
      <DataTable className="onboarding-table" tableClassName="onboarding-tree-table" ariaLabel="Merchants" ariaBusy={merchants === null && !error}>
        <thead>
          <tr>
            <th scope="col">Name</th>
            <th scope="col">Groups and companies</th>
            <th scope="col">Status</th>
            <th scope="col" className="onboarding-actions-column">Actions</th>
          </tr>
        </thead>
        {shown.map(merchant => {
          const inside = contents(merchant)
          // The search cut this merchant down to what matches inside it, so show that.
          const narrowed = !merchants?.includes(merchant)
          const open = narrowed || opened.has(merchant.id)
          const title = (
            <span>
              <strong>{merchant.name}</strong>
              <span className="onboarding-action-feedback onboarding-tree-owner">{merchant.ownerEmail}</span>
            </span>
          )
          return (
            <tbody key={merchant.id} className="onboarding-tree">
              <tr className={open ? 'onboarding-tree-merchant' : undefined}>
                <td>
                  {inside && !narrowed ? (
                    <button type="button" className="onboarding-tree-toggle" aria-expanded={open}
                      onClick={() => toggle(merchant.id)}>
                      <IconChevronDown width={18} height={18} />
                      {title}
                    </button>
                  ) : <div className="onboarding-tree-title">{title}</div>}
                </td>
                <td>{!narrowed && inside}</td>
                <td><MerchantStateBadge state={merchantState('COMPLETED', merchant.status)} /></td>
                {enterCell(merchant.name, { merchantId: merchant.id }, merchant.status === 'disabled')}
              </tr>
              {open && merchant.groups.flatMap(group => [
                <tr key={group.id}>
                  <td><div className="onboarding-tree-level-1">{group.name}</div></td>
                  <td>Group</td>
                  <td />
                  {enterCell(group.name, { merchantId: merchant.id, groupId: group.id }, merchant.status === 'disabled')}
                </tr>,
                ...companyRows(merchant, group.companies, 2),
              ])}
              {open && companyRows(merchant, merchant.independentCompanies, 1)}
            </tbody>
          )
        })}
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
