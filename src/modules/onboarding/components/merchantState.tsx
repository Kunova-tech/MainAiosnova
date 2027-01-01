import type { MerchantStatus, OnboardingStatus } from '../services/onboardingApi'

/** What AIOSNova says about a created merchant: its status, `missing`, or undefined while unknown. */
export type MerchantLookup = MerchantStatus | 'missing' | undefined

export type MerchantState = 'pending' | 'invited' | 'active' | 'disabled' | 'missing' | 'completed'

const LABELS: Record<MerchantState, string> = {
  pending: 'PENDING',
  invited: 'INVITED',
  active: 'ACTIVE',
  disabled: 'DISABLED',
  missing: 'NOT FOUND',
  completed: 'COMPLETED',
}

export function merchantState(status: OnboardingStatus, lookup: MerchantLookup): MerchantState {
  if (status === 'PENDING') return 'pending'
  if (lookup === undefined) return 'completed'
  return lookup === 'pending' ? 'invited' : lookup
}

/** AIOSNova enforces the same rules; this only hides what it would refuse. */
export function allowedActions(state: MerchantState) {
  return {
    edit: state === 'pending' || state === 'invited' || state === 'active' || state === 'disabled',
    // An active merchant must be disabled first, so one in use is never deleted in a single step.
    delete: state === 'pending' || state === 'invited' || state === 'disabled' || state === 'missing',
    disable: state === 'active',
    enable: state === 'disabled',
  }
}

export function MerchantStateBadge({ state }: { state: MerchantState }) {
  return <span className={`onboarding-request-status onboarding-request-status--${state}`}>{LABELS[state]}</span>
}
