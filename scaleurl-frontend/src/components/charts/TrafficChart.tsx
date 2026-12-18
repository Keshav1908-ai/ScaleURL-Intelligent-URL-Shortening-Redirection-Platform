import { useState } from 'react'
import { Area, CartesianGrid, ComposedChart, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { Table2, LineChart as LineIcon } from 'lucide-react'
import type { Granularity, SeriesPoint } from '@/api/types'
import { Button } from '@/components/ui/button'
import { formatFull } from '@/lib/format'
import { axisNumber, bucketLabel, niceMax, tickLabel } from './time'
import { useChartColors } from './useChartColors'

interface Props {
  points: SeriesPoint[]
  granularity: Granularity
  height?: number
  /** Hide the unique-visitors line (e.g. admin platform chart). */
  clicksOnly?: boolean
  label: string
}

/**
 * Clicks (indigo, with a 10% wash) and unique visitors (cyan line) on one shared axis:
 * both are counts of the same events, so a single scale is honest.
 */
export function TrafficChart({ points, granularity, height = 260, clicksOnly = false, label }: Props) {
  const colors = useChartColors()
  const [asTable, setAsTable] = useState(false)
  const total = points.reduce((s, p) => s + p.clicks, 0)

  return (
    <figure aria-label={label} className="m-0">
      <div className="mb-3 flex items-center justify-between gap-3 px-1">
        {clicksOnly ? (
          <span />
        ) : (
          <ul className="flex items-center gap-4 text-[13px] text-ink-2" aria-label="Legend">
            <li className="flex items-center gap-1.5">
              <span className="h-0.5 w-3.5 rounded-full" style={{ background: colors.clicks }} aria-hidden />
              Clicks
            </li>
            <li className="flex items-center gap-1.5">
              <span className="h-0.5 w-3.5 rounded-full" style={{ background: colors.visitors }} aria-hidden />
              Unique visitors
            </li>
          </ul>
        )}
        <Button variant="ghost" size="sm" onClick={() => setAsTable((v) => !v)} aria-pressed={asTable}>
          {asTable ? <LineIcon /> : <Table2 />}
          {asTable ? 'Show chart' : 'Show table'}
        </Button>
      </div>

      {asTable ? (
        <div className="max-h-[320px] overflow-auto rounded-md border border-line">
          <table className="w-full text-sm">
            <thead className="sticky top-0 bg-panel text-left text-[13px] text-muted">
              <tr>
                <th className="px-3 py-2 font-medium">Period</th>
                <th className="px-3 py-2 text-right font-medium">Clicks</th>
                {!clicksOnly && <th className="px-3 py-2 text-right font-medium">Unique visitors</th>}
              </tr>
            </thead>
            <tbody className="tabular">
              {points.map((p) => (
                <tr key={p.bucket} className="border-t border-line">
                  <td className="px-3 py-1.5 text-ink-2">{bucketLabel(p.bucket, granularity)}</td>
                  <td className="px-3 py-1.5 text-right text-ink">{formatFull(p.clicks)}</td>
                  {!clicksOnly && <td className="px-3 py-1.5 text-right text-ink">{formatFull(p.uniqueVisitors)}</td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <div style={{ height }} className="relative">
          {total === 0 && (
            <p className="pointer-events-none absolute inset-0 z-10 grid place-items-center text-sm text-muted">No clicks in this period yet</p>
          )}
          <ResponsiveContainer width="100%" height="100%">
            <ComposedChart data={points} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
              <defs>
                <linearGradient id="clicksWash" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor={colors.clicks} stopOpacity={0.16} />
                  <stop offset="100%" stopColor={colors.clicks} stopOpacity={0.02} />
                </linearGradient>
              </defs>
              <CartesianGrid vertical={false} stroke={colors.grid} strokeWidth={1} />
              <XAxis
                dataKey="bucket"
                tickFormatter={(b: string) => tickLabel(b, granularity)}
                tick={{ fill: colors.axis, fontSize: 12 }}
                tickLine={false}
                axisLine={{ stroke: colors.grid }}
                minTickGap={28}
                tickMargin={8}
              />
              <YAxis
                allowDecimals={false}
                tickFormatter={axisNumber}
                tick={{ fill: colors.axis, fontSize: 12 }}
                tickLine={false}
                axisLine={false}
                width={44}
                domain={[0, niceMax(Math.max(0, ...points.map((p) => p.clicks)))]}
                tickCount={5}
              />
              <Tooltip
                cursor={{ stroke: colors.axis, strokeWidth: 1, strokeOpacity: 0.5 }}
                content={(props) => (
                  <ChartTooltip active={props.active} payload={props.payload as unknown as TooltipEntry[] | undefined} label={props.label} granularity={granularity} clicksOnly={clicksOnly} colors={colors} />
                )}
                isAnimationActive={false}
              />
              <Area
                type="monotone"
                dataKey="clicks"
                name="Clicks"
                stroke={colors.clicks}
                strokeWidth={2}
                fill="url(#clicksWash)"
                activeDot={{ r: 4.5, fill: colors.clicks, stroke: colors.surface, strokeWidth: 2 }}
                dot={false}
                isAnimationActive={false}
              />
              {!clicksOnly && (
                <Line
                  type="monotone"
                  dataKey="uniqueVisitors"
                  name="Unique visitors"
                  stroke={colors.visitors}
                  strokeWidth={2}
                  dot={false}
                  activeDot={{ r: 4.5, fill: colors.visitors, stroke: colors.surface, strokeWidth: 2 }}
                  isAnimationActive={false}
                />
              )}
            </ComposedChart>
          </ResponsiveContainer>
        </div>
      )}
    </figure>
  )
}

interface TooltipEntry {
  payload: SeriesPoint
}

function ChartTooltip({
  active,
  payload,
  label,
  granularity,
  clicksOnly,
  colors,
}: {
  active?: boolean
  payload?: TooltipEntry[]
  label?: unknown
  granularity: Granularity
  clicksOnly: boolean
  colors: ReturnType<typeof useChartColors>
}) {
  if (!active || !payload?.length) return null
  const p = payload[0].payload
  return (
    <div className="min-w-44 rounded-lg border border-line-strong bg-panel px-3 py-2 text-[13px] shadow-xl shadow-black/20">
      <p className="mb-1.5 text-muted">{bucketLabel(String(label), granularity)}</p>
      <p className="flex items-center justify-between gap-4 text-ink-2">
        <span className="flex items-center gap-1.5">
          <span className="h-0.5 w-3 rounded-full" style={{ background: colors.clicks }} />
          Clicks
        </span>
        <span className="tabular font-semibold text-ink">{formatFull(p.clicks)}</span>
      </p>
      {!clicksOnly && (
        <p className="mt-0.5 flex items-center justify-between gap-4 text-ink-2">
          <span className="flex items-center gap-1.5">
            <span className="h-0.5 w-3 rounded-full" style={{ background: colors.visitors }} />
            Unique visitors
          </span>
          <span className="tabular font-semibold text-ink">{formatFull(p.uniqueVisitors)}</span>
        </p>
      )}
    </div>
  )
}
