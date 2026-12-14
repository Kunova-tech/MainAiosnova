import { useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Alert } from '@/components/ui/Alert'
import { FormField } from '@/components/ui/FormField'
import { GlassButton } from '@/components/ui/GlassButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { TextField } from '@/components/ui/TextField'
import { OrganizationEditor, type OrganizationDraft } from '../components/OrganizationEditor'
import { onboardingApi, type CompanyDraft } from '../services/onboardingApi'

function toCompanyDraft({ code, name }: CompanyDraft): CompanyDraft {
  return { code, name }
}

export function CreateMerchantPage() {
  const navigate = useNavigate()
  const [draft, setDraft] = useState<OrganizationDraft>({ groups: [], independentCompanies: [] })
  const [error, setError] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const inFlight = useRef(false)

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (inFlight.current) return

    const form = new FormData(event.currentTarget)
    const read = (name: string) => String(form.get(name) ?? '')

    inFlight.current = true
    setError('')
    setSubmitting(true)
    try {
      const request = await onboardingApi.create({
        merchantName: read('merchantName'),
        owner: { fullName: read('ownerName'), email: read('ownerEmail'), phone: read('ownerPhone') },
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
                  <FormField htmlFor="merchantName" label="Merchant Name">
                    <TextField id="merchantName" name="merchantName" autoComplete="section-merchant organization" required />
                  </FormField>
                  <FormField htmlFor="ownerName" label="Owner Name">
                    <TextField id="ownerName" name="ownerName" autoComplete="section-owner name" required />
                  </FormField>
                  <FormField htmlFor="ownerEmail" label="Owner Email">
                    <TextField id="ownerEmail" name="ownerEmail" type="email" autoComplete="section-owner email" required />
                  </FormField>
                  <FormField htmlFor="ownerPhone" label="Phone">
                    <TextField id="ownerPhone" name="ownerPhone" type="tel" autoComplete="section-owner tel" required />
                  </FormField>
                </section>

                <OrganizationEditor draft={draft} onChange={(updated) => { setDraft(updated); setError('') }} />
              </div>
            </fieldset>
          </div>

          {error && <Alert variant="error">{error}</Alert>}
          <footer className="onboarding-form-footer">
            <p className="onboarding-draft-summary" aria-live="polite">
              {draft.groups.length} {draft.groups.length === 1 ? 'group' : 'groups'},
              {' '}{companyCount} {companyCount === 1 ? 'company' : 'companies'}
            </p>
            <div className="onboarding-form-actions">
              <Link className="ui-button ui-button--md ui-glass-button" to="/onboarding/requests">Cancel</Link>
              <GlassButton type="submit" className="onboarding-primary-action" disabled={submitting}>{submitting ? 'Submitting…' : 'Create Merchant'}</GlassButton>
            </div>
          </footer>
        </TablePanel>
      </form>
    </section>
  )
}
