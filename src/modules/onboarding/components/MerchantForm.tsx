import { useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { Alert } from '@/components/ui/Alert'
import { FormField } from '@/components/ui/FormField'
import { GlassButton } from '@/components/ui/GlassButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { TextField } from '@/components/ui/TextField'
import { OrganizationEditor, type OrganizationDraft } from './OrganizationEditor'
import { OrganizationSummary } from './OrganizationSummary'
import {
  merchantDetailsErrors, organizationError, OWNER_PHONE_HINT, type CompanyDraft, type CreateMerchantPayload,
} from '../services/onboardingApi'

const detailFields = [
  { id: 'merchantName', label: 'Merchant Name', type: 'text', autoComplete: 'section-merchant organization' },
  { id: 'ownerName', label: 'Owner Name', type: 'text', autoComplete: 'section-owner name' },
  { id: 'ownerEmail', label: 'Owner Email', type: 'email', autoComplete: 'section-owner email' },
  { id: 'ownerPhone', label: 'Phone', type: 'tel', autoComplete: 'section-owner tel' },
] as const

type DetailField = typeof detailFields[number]['id']

function toCompanyDraft({ code, name }: CompanyDraft): CompanyDraft {
  return { code, name }
}

function withId<T>(entry: T): T & { id: string } {
  return { ...entry, id: crypto.randomUUID() }
}

function toOrganizationDraft(payload?: CreateMerchantPayload): OrganizationDraft {
  return {
    groups: payload?.groups.map(group => withId({ ...group, companies: group.companies.map(withId) })) ?? [],
    independentCompanies: payload?.independentCompanies.map(withId) ?? [],
  }
}

function organizationIds({ groups, independentCompanies }: OrganizationDraft): string[] {
  return [...groups, ...groups.flatMap(group => group.companies), ...independentCompanies].map(({ id }) => id)
}

/** A new merchant is named after its first group, or its first company when it has no group. */
function organizationName({ groups, independentCompanies }: OrganizationDraft): string {
  return (groups[0] ?? independentCompanies[0])?.name ?? ''
}

type MerchantFormProps = {
  title: string
  backTo: string
  backLabel: string
  submitLabel: string
  /** The merchant being edited. Only then can its name be changed here. */
  initial?: CreateMerchantPayload
  /** Why the Owner's details cannot be changed. */
  ownerLocked?: string
  /** Why the groups and companies cannot be changed. */
  organizationLocked?: string
  /** The groups and companies in `initial` stay as they are; new ones can be added. */
  organizationAddOnly?: boolean
  /** Navigates away when it succeeds; its error is shown in the form. */
  onSubmit: (payload: CreateMerchantPayload) => Promise<void>
}

export function MerchantForm({
  title, backTo, backLabel, submitLabel, initial, ownerLocked, organizationLocked, organizationAddOnly = false, onSubmit,
}: MerchantFormProps) {
  const [details, setDetails] = useState({
    merchantName: initial?.merchantName ?? '',
    ownerName: initial?.owner.fullName ?? '',
    ownerEmail: initial?.owner.email ?? '',
    ownerPhone: initial?.owner.phone ?? '',
  })
  const [blurred, setBlurred] = useState<Partial<Record<DetailField, boolean>>>({})
  const owner = { fullName: details.ownerName, email: details.ownerEmail, phone: details.ownerPhone }
  const [draft, setDraft] = useState<OrganizationDraft>(() => toOrganizationDraft(initial))
  const [lockedIds] = useState<ReadonlySet<string>>(() => new Set(organizationAddOnly ? organizationIds(draft) : []))
  const merchantName = initial ? details.merchantName : organizationName(draft)
  const errors = merchantDetailsErrors(merchantName, owner)
  const [dialogOpen, setDialogOpen] = useState(false)
  const orgError = organizationError(draft)
  const hasErrors = dialogOpen || Boolean(orgError) || Object.values(errors).some(Boolean)
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inFlight = useRef(false)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (inFlight.current || hasErrors) return

    inFlight.current = true
    setError('')
    setSubmitting(true)
    try {
      await onSubmit({
        merchantName,
        owner,
        groups: draft.groups.map(({ name, companies }) => ({ name, companies: companies.map(toCompanyDraft) })),
        independentCompanies: draft.independentCompanies.map(toCompanyDraft),
      })
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not save. Try again.')
      setSubmitting(false)
    } finally {
      inFlight.current = false
    }
  }

  const companyCount = draft.groups.reduce((total, group) => total + group.companies.length, draft.independentCompanies.length)

  return (
    <section className="onboarding-page onboarding-page--form" aria-labelledby="merchant-heading">
      <header className="onboarding-page-heading">
        <div>
          <Link className="onboarding-back-link" to={backTo}>‹ {backLabel}</Link>
          <h1 id="merchant-heading">{title}</h1>
        </div>
      </header>

      <form onSubmit={handleSubmit}>
        <TablePanel className="onboarding-form-panel">
          <div className="onboarding-form-content">
            <fieldset className="onboarding-form" disabled={submitting}>
              <div className="onboarding-form-grid">
                <section className="onboarding-form-section onboarding-merchant-details" aria-labelledby="owner-heading">
                  <h2 id="owner-heading">{initial ? 'Merchant & Owner' : 'Owner'}</h2>
                  {detailFields.filter(({ id }) => initial || id !== 'merchantName').map(({ id, label, type, autoComplete }) => {
                    const value = details[id]
                    const isPhone = id === 'ownerPhone'
                    const locked = Boolean(ownerLocked) && id !== 'merchantName'
                    const incomplete = !value || (isPhone && /^[+]?[0-9]{0,7}$/.test(value))
                    const message = blurred[id] || !incomplete ? errors[id] : ''
                    return (
                      <FormField key={id} htmlFor={id} label={label} error={message} hint={isPhone ? OWNER_PHONE_HINT : undefined}>
                        <TextField
                          id={id}
                          name={id}
                          type={type}
                          autoComplete={autoComplete}
                          inputMode={isPhone ? 'tel' : undefined}
                          placeholder={isPhone ? '0123456789 or +60123456789' : undefined}
                          value={value}
                          disabled={locked}
                          onChange={(event) => {
                            const next = event.target.value
                            setDetails(current => ({ ...current, [id]: next }))
                          }}
                          onBlur={() => setBlurred(current => ({ ...current, [id]: true }))}
                          hasError={Boolean(message)}
                          aria-invalid={Boolean(message)}
                          aria-describedby={message ? `${id}-error` : undefined}
                          required
                        />
                      </FormField>
                    )
                  })}
                  {ownerLocked && <p className="onboarding-action-feedback">{ownerLocked}</p>}
                </section>

                {organizationLocked ? (
                  <div className="onboarding-form-section">
                    <OrganizationSummary organizations={draft} />
                    <p className="onboarding-action-feedback">{organizationLocked}</p>
                  </div>
                ) : (
                  <OrganizationEditor draft={draft} lockedIds={lockedIds} onDialogChange={setDialogOpen}
                    onChange={(updated) => { setDraft(updated); setError('') }} />
                )}
              </div>
            </fieldset>
          </div>

          {error && <Alert variant="error">{error}</Alert>}
          <footer className="onboarding-form-footer">
            <p className="onboarding-draft-summary" aria-live="polite">
              {orgError || `${draft.groups.length} ${draft.groups.length === 1 ? 'group' : 'groups'}, ${companyCount} ${companyCount === 1 ? 'company' : 'companies'}`}
            </p>
            <div className="onboarding-form-actions">
              <Link className="ui-button ui-button--md ui-glass-button" to={backTo}>Cancel</Link>
              <GlassButton type="submit" className="onboarding-primary-action" disabled={submitting || hasErrors}>
                {submitting ? 'Submitting…' : submitLabel}
              </GlassButton>
            </div>
          </footer>
        </TablePanel>
      </form>
    </section>
  )
}
