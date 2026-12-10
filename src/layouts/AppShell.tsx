import { createContext, useState, type ReactNode } from 'react'
import { Outlet } from 'react-router-dom'
import { Sidebar } from '@/components/navigation/Sidebar'
import type { SidebarLink } from '@/navigation/sidebarNav'
import { ModuleTabs } from './ModuleTabs'
import { CompanyTabs } from './CompanyTabs'
import './AppShell.css'
import { IdentityNavigationAccessProvider } from '@/modules/core/identity/IdentityNavigationAccess'

type PageHeader = {
  titleKey: string
  titleValues?: Record<string, string>
  descriptionKey?: string
  titleAside?: ReactNode
} | null

export const AppShellHeaderContext = createContext<(header: PageHeader) => void>(() => {})

type AppShellProps = { children?: ReactNode; primaryLink?: SidebarLink }

export function AppShell({ children, primaryLink }: AppShellProps) {
  const [, setHeader] = useState<PageHeader>(null)

  const shell = (
    <AppShellHeaderContext.Provider value={setHeader}>
      <div className={primaryLink ? 'app-shell app-shell--single-link' : 'app-shell'}>
        <Sidebar primaryLink={primaryLink} />
        <div className="app-shell__workspace">
          {!primaryLink && (
            <>
              <CompanyTabs />
              <ModuleTabs />
            </>
          )}
          <main className="app-shell__main">{children ?? <Outlet />}</main>
        </div>
      </div>
    </AppShellHeaderContext.Provider>
  )

  return primaryLink ? shell : <IdentityNavigationAccessProvider>{shell}</IdentityNavigationAccessProvider>
}
