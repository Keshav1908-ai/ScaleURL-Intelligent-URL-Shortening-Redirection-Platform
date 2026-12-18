import { Globe, Monitor, Smartphone, Tablet, Bot, HelpCircle } from 'lucide-react'
import type { BreakdownItem } from '@/api/types'
import { BreakdownBars } from '@/components/charts/BreakdownBars'
import { Panel, PanelHeader, Skeleton } from '@/components/ui/misc'
import { countryName } from '@/lib/format'

export const deviceIcon = (label: string) => {
  const cls = 'size-3.5 text-muted'
  switch (label.toLowerCase()) {
    case 'mobile':
      return <Smartphone className={cls} aria-hidden />
    case 'tablet':
      return <Tablet className={cls} aria-hidden />
    case 'desktop':
      return <Monitor className={cls} aria-hidden />
    case 'bot':
      return <Bot className={cls} aria-hidden />
    default:
      return <HelpCircle className={cls} aria-hidden />
  }
}

export const capitalize = (s: string) => (s ? s[0].toUpperCase() + s.slice(1).toLowerCase() : s)

const flag = (code: string) =>
  /^[A-Z]{2}$/i.test(code) ? (
    <span aria-hidden className="text-[13px] leading-none">
      {String.fromCodePoint(...code.toUpperCase().split('').map((c) => 0x1f1e6 + c.charCodeAt(0) - 65))}
    </span>
  ) : (
    <Globe className="size-3.5 text-muted" aria-hidden />
  )

const referrerLabel = (l: string) => (l === 'Direct' || l === 'direct' ? 'Direct or unknown' : l)

export interface BreakdownSet {
  devices?: BreakdownItem[]
  browsers?: BreakdownItem[]
  operatingSystems?: BreakdownItem[]
  countries?: BreakdownItem[]
  referrers?: BreakdownItem[]
}

export function BreakdownGrid({ data, loading, countryHint }: { data: BreakdownSet; loading: boolean; countryHint?: boolean }) {
  const panels: { key: keyof BreakdownSet; title: string; description?: string; labelFor?: (l: string) => string; iconFor?: (l: string) => React.ReactNode }[] = [
    { key: 'referrers', title: 'Referrers', description: 'The site a visitor came from, domain only', labelFor: referrerLabel },
    { key: 'countries', title: 'Countries', description: countryHint ? 'From the CDN country header when one is configured' : undefined, labelFor: countryName, iconFor: flag },
    { key: 'devices', title: 'Devices', labelFor: capitalize, iconFor: deviceIcon },
    { key: 'browsers', title: 'Browsers' },
    { key: 'operatingSystems', title: 'Operating systems' },
  ]
  return (
    <div className="grid gap-6 md:grid-cols-2">
      {panels.map((p) => (
        <Panel key={p.key} className={p.key === 'referrers' ? 'md:col-span-2 xl:col-span-1' : undefined}>
          <PanelHeader title={p.title} description={p.description} />
          <div className="px-5 pb-5">
            {loading ? (
              <div className="flex flex-col gap-3">
                {Array.from({ length: 4 }, (_, i) => (
                  <Skeleton key={i} className="h-7 w-full" />
                ))}
              </div>
            ) : (
              <BreakdownBars items={data[p.key] ?? []} labelFor={p.labelFor} iconFor={p.iconFor} />
            )}
          </div>
        </Panel>
      ))}
    </div>
  )
}
