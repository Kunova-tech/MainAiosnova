import { useState } from 'react'
import { DeleteDialog } from '@/components/ui/DeleteDialog'
import { GlassFormDialog } from '@/components/ui/GlassFormDialog'
import { onboardingApi } from '../services/onboardingApi'
import type { MerchantState } from './merchantState'

export type MerchantAction = 'delete' | 'disable' | 'enable'

function deleteDescription(state: MerchantState): string {
  if (state === 'pending') return 'This request leaves the list and will not be submitted. You cannot undo this.'
  if (state === 'disabled') {
    return 'This merchant leaves AIOSNova with its groups, companies and accounts, and nobody can sign in or enter it again. '
      + 'Emails used only here can be used again. You cannot undo this.'
  }
  return 'The Owner’s invitation link stops working and their email can be used again. You cannot undo this.'
}

export function MerchantActionDialog({ action, requestId, merchantName, state, onDone, onClose }: {
  action: MerchantAction
  requestId: string
  merchantName: string
  state: MerchantState
  onDone: () => void
  onClose: () => void
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleConfirm() {
    setBusy(true)
    setError(null)
    try {
      if (action === 'delete') await onboardingApi.remove(requestId)
      else await onboardingApi.setEnabled(requestId, action === 'enable')
      onDone()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not complete this. Try again.')
      setBusy(false)
    }
  }

  const shared = { open: true, busy, error, cancelLabel: 'Cancel', onConfirm: handleConfirm, onCancel: onClose }

  if (action === 'delete') {
    return (
      <DeleteDialog {...shared} title="Delete merchant?" confirmLabel="Delete" busyLabel="Deleting…"
        items={[{ id: requestId, name: merchantName }]}
        description={deleteDescription(state)} />
    )
  }

  return action === 'disable' ? (
    <GlassFormDialog {...shared} variant="default" title={`Disable ${merchantName}?`} confirmLabel="Disable" busyLabel="Disabling…"
      description="Everyone in this merchant is signed out and cannot sign in until you enable it again. Its data is kept." />
  ) : (
    <GlassFormDialog {...shared} title={`Enable ${merchantName}?`} confirmLabel="Enable" busyLabel="Enabling…"
      description="Everyone in this merchant can sign in again." />
  )
}
