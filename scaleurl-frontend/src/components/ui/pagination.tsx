import { ChevronLeft, ChevronRight } from 'lucide-react'
import { formatFull } from '@/lib/format'
import { Button } from './button'

export function Pagination({ page, totalPages, totalItems, size, onPage, noun = 'links' }: { page: number; totalPages: number; totalItems: number; size: number; onPage: (p: number) => void; noun?: string }) {
  if (totalItems === 0) return null
  const from = page * size + 1
  const to = Math.min(totalItems, (page + 1) * size)
  return (
    <div className="flex items-center justify-between gap-3 border-t border-line px-4 py-3 text-[13px] text-muted">
      <span className="tabular">
        {formatFull(from)}–{formatFull(to)} of {formatFull(totalItems)} {noun}
      </span>
      <div className="flex items-center gap-1">
        <Button variant="ghost" size="icon-sm" aria-label="Previous page" disabled={page === 0} onClick={() => onPage(page - 1)}>
          <ChevronLeft />
        </Button>
        <span className="tabular px-1">
          Page {page + 1} of {Math.max(1, totalPages)}
        </span>
        <Button variant="ghost" size="icon-sm" aria-label="Next page" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>
          <ChevronRight />
        </Button>
      </div>
    </div>
  )
}
