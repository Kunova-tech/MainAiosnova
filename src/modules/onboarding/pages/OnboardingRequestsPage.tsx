import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { IconPaperPlane, IconRefresh } from '@/components/icons/Icons'
import { DataTable } from '@/components/ui/DataTable'
import { IconButton } from '@/components/ui/IconButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { ApiError } from '@/services/httpClient'
import { onboardingApi, type OnboardingRequest } from '../services/onboardingApi'

type RowSubmission = {
  submitting: boolean
  message?: string
  error?: string
}

function ResendOwnerInvitationAction({
  requestId,
  merchantName,
}: {
  requestId: string
  merchantName: string
}) {
  const [canResend, setCanResend] = useState(false)
  const [retrying, setRetrying] = useState(false)
  const [statusVersion, setStatusVersion] = useState(0)
  const [message, setMessage] = useState('')
  const [actionError, setActionError] = useState('')
  const [statusError, setStatusError] = useState('')
  const inFlight = useRef(false)

  useEffect(() => {
    const controller = new AbortController()

    onboardingApi.getOwnerInvitationStatus(requestId, controller.signal)
      .then((status) => {
        if (controller.signal.aborted) return
        setCanResend(status.canResend)
        setStatusError('')
      })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return
        setCanResend(false)
        setStatusError(cause instanceof ApiError && cause.status === 404
          ? ''
          : 'Could not check the Owner invitation status.')
      })

    return () => controller.abort()
  }, [requestId, statusVersion])

  async function handleResend() {
    if (!canResend || inFlight.current) return

    inFlight.current = true
    setRetrying(true)
    setMessage('')
    setActionError('')

    try {
      const result = await onboardingApi.resendOwnerInvitation(requestId)
      setMessage(result.invitationStatus === 'pending'
        ? 'Owner invitation queued.'
        : 'Owner invitation already sent.')
      setCanResend(false)
      setStatusVersion((current) => current + 1)
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 409) {
        setActionError('This invitation is no longer eligible for resend.')
        setCanResend(false)
        setStatusVersion((current) => current + 1)
      } else {
        setActionError('Could not confirm the resend. You can try again.')
      }
    } finally {
      inFlight.current = false
      setRetrying(false)
    }
  }

  return (
    <>
      {canResend && (
        <IconButton
          type="button"
          disabled={retrying}
          aria-busy={retrying}
          label={`${retrying ? 'Resending invitation' : 'Resend Invitation'}: ${merchantName}`}
          onClick={() => void handleResend()}
        >
          <IconRefresh aria-hidden="true" />
        </IconButton>
      )}
      {message && <p className="onboarding-action-feedback" role="status">{message}</p>}
      {(actionError || statusError) && (
        <p className="onboarding-action-feedback" role="alert">{actionError || statusError}</p>
      )}
    </>
  )
}

export function OnboardingRequestsPage() {
  const { state } = useLocation() as { state: { pendingRequestId?: string } | null }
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
          ? {
            ...request,
            status: result.status,
            aiosnovaMerchantId: result.aiosnovaMerchantId,
          }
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
            <th scope="col" className="onboarding-actions-column">Actions</th>
          </tr>
        </thead>

        <tbody>
          {requests?.length ? requests.map(({ requestId, merchantName, ownerEmail, status }) => {
            const submission = submissions[requestId]
            const pendingAfterCreate = status === 'PENDING' && state?.pendingRequestId === requestId && !submission

            return (
              <tr key={requestId}>
                <td>{merchantName}</td>
                <td>{ownerEmail}</td>
                <td>
                  <span className="onboarding-request-status">{status}</span>
                </td>
                <td className="onboarding-actions-column">
                  <div className="onboarding-row-actions">
                    {status === 'PENDING' && (
                      <IconButton
                        type="button"
                        disabled={submission?.submitting}
                        aria-busy={submission?.submitting}
                        label={`${submission?.submitting ? 'Submitting to AIOSNova' : 'Submit to AIOSNova'}: ${merchantName}`}
                        onClick={() => void handleSubmit(requestId)}
                      >
                        <IconPaperPlane aria-hidden="true" />
                      </IconButton>
                    )}

                    {status === 'COMPLETED' && (
                      <ResendOwnerInvitationAction
                        requestId={requestId}
                        merchantName={merchantName}
                      />
                    )}
                    {submission?.message && (
                      <p className="onboarding-action-feedback" role="status">{submission.message}</p>
                    )}
                    {pendingAfterCreate && (
                      <p className="onboarding-action-feedback" role="status">Request saved. Awaiting AIOSNova confirmation.</p>
                    )}
                    {submission?.error && (
                      <p className="onboarding-action-feedback" role="alert">{submission.error}</p>
                    )}
                  </div>
                </td>
              </tr>
            )
          }) : (
            <tr>
              <td colSpan={4} className="onboarding-table-message">{tableMessage}</td>
            </tr>
          )}
        </tbody>
      </DataTable>
    </TablePanel>
  )
}
