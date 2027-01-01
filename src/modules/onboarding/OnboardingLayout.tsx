import { AppShell } from '@/layouts/AppShell'
import type { SidebarLink } from '@/navigation/sidebarNav'
import { useAuthStore } from '@/stores/authStore'
import './Onboarding.css'

const adminLinks: SidebarLink[] = [
  { kind: 'link', id: 'onboarding.requests', label: 'Onboarding Requests', path: '/onboarding/requests' },
]

const superAdminLinks: SidebarLink[] = [
  ...adminLinks,
  { kind: 'link', id: 'onboarding.merchants', label: 'Merchants', path: '/merchants' },
]

export function OnboardingLayout() {
  const superAdmin = useAuthStore((state) => state.user?.superAdmin)
  return <AppShell primaryLinks={superAdmin ? superAdminLinks : adminLinks} />
}
