import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClientProvider } from '@tanstack/react-query'
import { Tooltip } from 'radix-ui'
import { Toaster } from 'sonner'
import App from './App'
import { AuthProvider } from './features/auth'
import { queryClient } from './lib/queryClient'
import { useTheme } from './lib/theme'
import './index.css'

function ThemedToaster() {
  const { resolved } = useTheme()
  return (
    <Toaster
      theme={resolved}
      position="bottom-right"
      closeButton
      toastOptions={{
        classNames: {
          toast: '!rounded-[10px] !border !border-line-strong !bg-panel !text-ink !shadow-xl !font-sans',
          description: '!text-muted',
        },
      }}
    />
  )
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <Tooltip.Provider delayDuration={250}>
          <App />
          <ThemedToaster />
        </Tooltip.Provider>
      </AuthProvider>
    </QueryClientProvider>
  </StrictMode>,
)
