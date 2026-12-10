import { AppShell } from '@/layouts/AppShell'
import type { SidebarLink } from '@/navigation/sidebarNav'
import './Onboarding.css'

const requestsLink: SidebarLink = {
  kind: 'link',
  id: 'onboarding.requests',
  label: 'Onboarding Requests',
  path: '/onboarding/requests',
}

export function OnboardingLayout() {
  return <AppShell primaryLink={requestsLink} />
}
