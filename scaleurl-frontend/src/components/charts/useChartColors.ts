import { useMemo } from 'react'
import { useTheme } from '@/lib/theme'

/** Resolved chart colours for the active theme (SVG attributes cannot rely on var()). */
export function useChartColors() {
  const { resolved } = useTheme()
  return useMemo(() => {
    const css = getComputedStyle(document.documentElement)
    const v = (name: string) => css.getPropertyValue(name).trim()
    return {
      clicks: v('--chart-1'),
      visitors: v('--chart-2'),
      grid: v('--chart-grid'),
      axis: v('--muted'),
      surface: v('--panel'),
      ink: v('--ink'),
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [resolved])
}
