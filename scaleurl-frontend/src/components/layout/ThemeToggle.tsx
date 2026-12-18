import { Monitor, Moon, Sun } from 'lucide-react'
import { MenuContent, MenuItem, MenuRoot, MenuTrigger } from '@/components/ui/menu'
import { Button } from '@/components/ui/button'
import { useTheme } from '@/lib/theme'
import type { ThemePreference } from '@/api/types'

export function ThemeToggle({ onChange }: { onChange?: (t: ThemePreference) => void }) {
  const { theme, resolved, setTheme } = useTheme()
  const pick = (t: ThemePreference) => {
    setTheme(t)
    onChange?.(t)
  }
  return (
    <MenuRoot>
      <MenuTrigger asChild>
        <Button variant="ghost" size="icon-sm" aria-label={`Theme: ${theme}`}>
          {resolved === 'dark' ? <Moon /> : <Sun />}
        </Button>
      </MenuTrigger>
      <MenuContent className="min-w-36">
        <MenuItem icon={<Sun />} onSelect={() => pick('light')} aria-checked={theme === 'light'}>
          Light {theme === 'light' && <span className="ml-auto text-primary">✓</span>}
        </MenuItem>
        <MenuItem icon={<Moon />} onSelect={() => pick('dark')}>
          Dark {theme === 'dark' && <span className="ml-auto text-primary">✓</span>}
        </MenuItem>
        <MenuItem icon={<Monitor />} onSelect={() => pick('system')}>
          System {theme === 'system' && <span className="ml-auto text-primary">✓</span>}
        </MenuItem>
      </MenuContent>
    </MenuRoot>
  )
}
