import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { DataTable } from '@/components/ui/DataTable'
import { TablePanel } from '@/components/ui/TablePanel'
import '@/components/ui/GlassButton.css'
import { onboardingApi, type OnboardingRequest } from '../services/onboardingApi'

export function OnboardingRequestsPage() {
  const [requests, setRequests] = useState<OnboardingRequest[] | null>(null)
  const [error, setError] = useState(false)

  useEffect(() => {
    let ignore = false
    onboardingApi.list().then((items) => {
      if (!ignore) setRequests(items)
    }).catch(() => {
      if (!ignore) setError(true)
    })
    return () => { ignore = true }
  }, [])

  const tableMessage = error ? 'Could not load onboarding requests.'
    : requests === null ? 'Loading requests…' : 'No onboarding requests yet.'

  return (
    <TablePanel className="onboarding-page onboarding-requests-panel" aria-labelledby="requests-heading" header={(
      <header className="onboarding-page-heading ui-table-panel__header">
        <div>
          <h1 id="requests-heading">Onboarding Requests</h1>
          <p>Local mock requests reset when you reload the page.</p>
        </div>
        <Link className="ui-button ui-button--md ui-glass-button onboarding-primary-action" to="new">Create Merchant</Link>
      </header>
    )}>

      <DataTable className="onboarding-table" ariaLabel="Onboarding requests" ariaBusy={requests === null && !error}>
        <thead>
          <tr>
            <th scope="col">Merchant Name</th>
            <th scope="col">Owner Email</th>
            <th scope="col">Status</th>
          </tr>
        </thead>
        <tbody>
          {requests?.length ? requests.map(({ requestId, payload, status }) => (
            <tr key={requestId}>
              <td>{payload.merchantName}</td>
              <td>{payload.owner.email}</td>
              <td><span className="onboarding-request-status">{status}</span></td>
            </tr>
          )) : (
            <tr><td colSpan={3} className="onboarding-table-message">{tableMessage}</td></tr>
          )}
        </tbody>
      </DataTable>
    </TablePanel>
  )
}
