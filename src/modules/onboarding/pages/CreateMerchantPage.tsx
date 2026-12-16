import { useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Alert } from '@/components/ui/Alert'
import { FormField } from '@/components/ui/FormField'
import { GlassButton } from '@/components/ui/GlassButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { TextField } from '@/components/ui/TextField'
import { OrganizationEditor, type OrganizationDraft } from '../components/OrganizationEditor'
import { merchantDetailsErrors, onboardingApi, organizationError, OWNER_PHONE_HINT, type CompanyDraft } from '../services/onboardingApi'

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

export function CreateMerchantPage() {
  const navigate = useNavigate()
  const [details, setDetails] = useState({ merchantName: '', ownerName: '', ownerEmail: '', ownerPhone: '' })
  const [blurred, setBlurred] = useState<Partial<Record<DetailField, boolean>>>({})
  const owner = { fullName: details.ownerName, email: details.ownerEmail, phone: details.ownerPhone }
  const errors = merchantDetailsErrors(details.merchantName, owner)
  const [draft, setDraft] = useState<OrganizationDraft>({ groups: [], independentCompanies: [] })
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
      const request = await onboardingApi.create({
        merchantName: details.merchantName,
        owner,
        groups: draft.groups.map(({ name, companies }) => ({ name, companies: companies.map(toCompanyDraft) })),
        independentCompanies: draft.independentCompanies.map(toCompanyDraft),
      })
      navigate('/onboarding/requests', {
        replace: true,
        state: { pendingRequestId: request.status === 'PENDING' ? request.requestId : undefined },
      })
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not create the onboarding request.')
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
          <Link className="onboarding-back-link" to="/onboarding/requests">‹ Onboarding Requests</Link>
          <h1 id="merchant-heading">Create Merchant</h1>
        </div>
      </header>

      <form onSubmit={handleSubmit}>
        <TablePanel className="onboarding-form-panel">
          <div className="onboarding-form-content">
            <fieldset className="onboarding-form" disabled={submitting}>
              <div className="onboarding-form-grid">
                <section className="onboarding-form-section onboarding-merchant-details" aria-labelledby="owner-heading">
                  <h2 id="owner-heading">Merchant &amp; Owner</h2>
                  {detailFields.map(({ id, label, type, autoComplete }) => {
                    const value = details[id]
                    const isPhone = id === 'ownerPhone'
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
                </section>

                <OrganizationEditor draft={draft} onDialogChange={setDialogOpen}
                  onChange={(updated) => { setDraft(updated); setError('') }} />
              </div>
            </fieldset>
          </div>

          {error && <Alert variant="error">{error}</Alert>}
          <footer className="onboarding-form-footer">
            <p className="onboarding-draft-summary" aria-live="polite">
              {orgError || `${draft.groups.length} ${draft.groups.length === 1 ? 'group' : 'groups'}, ${companyCount} ${companyCount === 1 ? 'company' : 'companies'}`}
            </p>
            <div className="onboarding-form-actions">
              <Link className="ui-button ui-button--md ui-glass-button" to="/onboarding/requests">Cancel</Link>
              <GlassButton type="submit" className="onboarding-primary-action" disabled={submitting || hasErrors}>
                {submitting ? 'Submitting…' : 'Create Merchant'}
              </GlassButton>
            </div>
          </footer>
        </TablePanel>
      </form>
    </section>
  )
}
