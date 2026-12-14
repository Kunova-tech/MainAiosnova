import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from '@/app/App'
import { ensureMocking } from '@/mocks/runtime'
import { hydrateMainSession } from '@/modules/core/auth/services/authService'
import '@/i18n'
import { applyTheme, useThemeStore } from '@/stores/themeStore'
import '@/design-system/global.css'

applyTheme(useThemeStore.getState().theme)

async function bootstrap() {
  await ensureMocking()

  const rootElement = document.getElementById('root')
  if (!rootElement) {
    throw new Error('Root element not found')
  }

  createRoot(rootElement).render(
    <StrictMode>
      <App />
    </StrictMode>,
  )

  void hydrateMainSession()
}

void bootstrap()
