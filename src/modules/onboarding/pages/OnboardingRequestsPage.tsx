import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { DataTable } from '@/components/ui/DataTable'
import { GlassButton } from '@/components/ui/GlassButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { onboardingApi, type OnboardingRequest } from '../services/onboardingApi'

type RowSubmission = {
  submitting: boolean
  message?: string
  error?: string
}

export function OnboardingRequestsPage() {
  const [requests, setRequests] = useState<OnboardingRequest[] | null>(null)
  const [error, setError] = useState(false)
  const [submissions, setSubmissions] = useState<Record<string, RowSubmission>>({})
  const inFlight = useRef(new Set<string>())

  useEffect(() => {
    let ignore = false

    onboardingApi.list().then((items) => {
      if (!ignore) setRequests(items)
    }).catch(() => {
      if (!ignore) setError(true)
    })

    return () => { ignore = true }
  }, [])

  async function handleSubmit(requestId: string) {
    if (inFlight.current.has(requestId)) return
    inFlight.current.add(requestId)

    setSubmissions((current) => ({
      ...current,
      [requestId]: { submitting: true },
    }))

    try {
      const result = await onboardingApi.submit(requestId)

      setRequests((current) => current?.map((request) =>
        request.requestId === requestId
          ? { ...request, status: result.status }
          : request,
      ) ?? null)

      setSubmissions((current) => ({
        ...current,
        [requestId]: {
          submitting: false,
          message: result.status === 'PENDING'
            ? 'AIOSNova has not confirmed this request yet. You can retry.'
            : undefined,
        },
      }))
    } catch (cause) {
      setSubmissions((current) => ({
        ...current,
        [requestId]: {
          submitting: false,
          error: cause instanceof Error ? cause.message : 'Could not submit to AIOSNova.',
        },
      }))
    } finally {
      inFlight.current.delete(requestId)
    }
  }

  const tableMessage = error
    ? 'Could not load onboarding requests.'
    : requests === null
      ? 'Loading requests…'
      : 'No onboarding requests yet.'

  return (
    <TablePanel
      className="onboarding-page onboarding-requests-panel"
      aria-labelledby="requests-heading"
      header={(
        <header className="onboarding-page-heading ui-table-panel__header">
          <div>
            <h1 id="requests-heading">Onboarding Requests</h1>
          </div>
          <Link className="ui-button ui-button--md ui-glass-button onboarding-primary-action" to="new">
            Create Merchant
          </Link>
        </header>
      )}
    >
      <DataTable
        className="onboarding-table"
        ariaLabel="Onboarding requests"
        ariaBusy={requests === null && !error}
      >
        <thead>
          <tr>
            <th scope="col">Merchant Name</th>
            <th scope="col">Owner Email</th>
            <th scope="col">Status</th>
          </tr>
        </thead>

        <tbody>
          {requests?.length ? requests.map(({ requestId, payload, status }) => {
            const submission = submissions[requestId]

            return (
              <tr key={requestId}>
                <td>{payload.merchantName}</td>
                <td>{payload.owner.email}</td>
                <td>
                  <div style={{ display: 'flex', alignItems: 'center', flexWrap: 'wrap', gap: '.5rem' }}>
                    <span className="onboarding-request-status">{status}</span>

                    {status === 'PENDING' && (
                      <GlassButton
                        type="button"
                        disabled={submission?.submitting}
                        aria-label={`Submit to AIOSNova: ${payload.merchantName}`}
                        onClick={() => void handleSubmit(requestId)}
                      >
                        {submission?.submitting ? 'Submitting…' : 'Submit to AIOSNova'}
                      </GlassButton>
                    )}
                  </div>

                  {submission?.message && <p role="status">{submission.message}</p>}
                  {submission?.error && <p role="alert">{submission.error}</p>}
                </td>
              </tr>
            )
          }) : (
            <tr>
              <td colSpan={3} className="onboarding-table-message">{tableMessage}</td>
            </tr>
          )}
        </tbody>
      </DataTable>
    </TablePanel>
  )
}