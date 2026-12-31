import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { IconPaperPlane, IconPencil, IconRefresh } from '@/components/icons/Icons'
import { DataTable } from '@/components/ui/DataTable'
import { FormField } from '@/components/ui/FormField'
import { GlassFormDialog } from '@/components/ui/GlassFormDialog'
import { IconButton } from '@/components/ui/IconButton'
import { TablePanel } from '@/components/ui/TablePanel'
import { TextField } from '@/components/ui/TextField'
import { ApiError } from '@/services/httpClient'
import {
  onboardingApi, ownerEmailError, type OnboardingRequest, type OnboardingSubmissionResult,
} from '../services/onboardingApi'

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

function ChangeOwnerEmailDialog({ request, onResult, onClose }: {
  request: OnboardingRequest
  onResult: (result: OnboardingSubmissionResult, ownerEmail: string) => void
  onClose: () => void
}) {
  const [email, setEmail] = useState(request.ownerEmail)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const body = useRef<HTMLDivElement>(null)
  const unchanged = email.trim().toLowerCase() === request.ownerEmail.toLowerCase()
  const fieldError = ownerEmailError(email)
  const invalid = unchanged || Boolean(fieldError)

  useEffect(() => { body.current?.querySelector('input')?.select() }, [])

  async function handleSave() {
    if (invalid || busy) return
    setBusy(true)
    setError('')
    try {
      const result = await onboardingApi.changeOwnerEmail(request.requestId, email)
      onResult(result, email.trim())
      if (result.failureReason === 'OWNER_EMAIL_IN_USE') {
        setError('This email is also used by an AIOSNova account. Enter another one.')
      } else {
        onClose()
      }
    } catch (cause) {
      setError(cause instanceof ApiError && cause.status === 409
        ? 'This request has changed. Close this and reload the page.'
        : 'Could not change the Owner email. Try again.')
    } finally {
      setBusy(false)
    }
  }

  return (
    <GlassFormDialog
      open
      title="Change Owner Email"
      confirmLabel="Save and submit"
      cancelLabel="Cancel"
      busy={busy}
      busyLabel="Submitting…"
      confirmDisabled={invalid}
      error={error || null}
      onConfirm={handleSave}
      onCancel={onClose}
      description={(
        <div className="onboarding-dialog-body" ref={body} onKeyDown={(event) => {
          if (event.key === 'Enter' && !event.nativeEvent.isComposing && event.target instanceof HTMLInputElement) {
            event.preventDefault()
            void handleSave()
          }
        }}>
          <FormField htmlFor="onboarding-owner-email" label={`Owner Email for ${request.merchantName}`} error={fieldError}>
            <TextField id="onboarding-owner-email" type="email" value={email} required disabled={busy}
              hasError={Boolean(fieldError)} aria-invalid={Boolean(fieldError)}
              aria-describedby={fieldError ? 'onboarding-owner-email-error' : undefined}
              onChange={(event) => { setEmail(event.target.value); setError('') }} />
          </FormField>
        </div>
      )}
    />
  )
}

export function OnboardingRequestsPage() {
  const { state } = useLocation() as { state: { pendingRequestId?: string } | null }
  const [requests, setRequests] = useState<OnboardingRequest[] | null>(null)
  const [error, setError] = useState(false)
  const [submissions, setSubmissions] = useState<Record<string, RowSubmission>>({})
  const [emailRequest, setEmailRequest] = useState<OnboardingRequest | null>(null)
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

  function applyResult(result: OnboardingSubmissionResult, changes: Partial<OnboardingRequest> = {}) {
    const { requestId, status, aiosnovaMerchantId, failureReason } = result
    setRequests((current) => current?.map((request) =>
      request.requestId === requestId
        ? { ...request, ...changes, status, aiosnovaMerchantId, failureReason }
        : request,
    ) ?? null)

    setSubmissions((current) => ({
      ...current,
      [requestId]: {
        submitting: false,
        message: status === 'PENDING' && !failureReason
          ? 'AIOSNova has not confirmed this request yet. You can retry.'
          : undefined,
      },
    }))
  }

  async function handleSubmit(requestId: string) {
    if (inFlight.current.has(requestId)) return
    inFlight.current.add(requestId)

    setSubmissions((current) => ({
      ...current,
      [requestId]: { submitting: true },
    }))

    try {
      applyResult(await onboardingApi.submit(requestId))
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
          {requests?.length ? requests.map((request) => {
            const { requestId, merchantName, ownerEmail, status } = request
            const submission = submissions[requestId]
            const emailInUse = status === 'PENDING' && request.failureReason === 'OWNER_EMAIL_IN_USE'
            const pendingAfterCreate = status === 'PENDING' && !emailInUse && state?.pendingRequestId === requestId && !submission

            return (
              <tr key={requestId}>
                <td>{merchantName}</td>
                <td>
                  {ownerEmail}
                  {emailInUse && !submission?.submitting && (
                    <p className="onboarding-action-feedback" role="alert">
                      This Owner email already has an AIOSNova account. Change it to continue.
                    </p>
                  )}
                </td>
                <td>
                  <span className="onboarding-request-status">{status}</span>
                </td>
                <td className="onboarding-actions-column">
                  <div className="onboarding-row-actions">
                    {status === 'PENDING' && (
                      <div className="onboarding-row-buttons">
                        {emailInUse && (
                          <IconButton
                            type="button"
                            disabled={submission?.submitting}
                            label={`Change Owner Email: ${merchantName}`}
                            onClick={() => setEmailRequest(request)}
                          >
                            <IconPencil aria-hidden="true" />
                          </IconButton>
                        )}
                        <IconButton
                          type="button"
                          disabled={submission?.submitting}
                          aria-busy={submission?.submitting}
                          label={`${submission?.submitting ? 'Submitting to AIOSNova' : 'Submit to AIOSNova'}: ${merchantName}`}
                          onClick={() => void handleSubmit(requestId)}
                        >
                          <IconPaperPlane aria-hidden="true" />
                        </IconButton>
                      </div>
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
      {emailRequest && (
        <ChangeOwnerEmailDialog
          request={emailRequest}
          onResult={(result, ownerEmail) => applyResult(result, { ownerEmail })}
          onClose={() => setEmailRequest(null)}
        />
      )}
    </TablePanel>
  )
}
