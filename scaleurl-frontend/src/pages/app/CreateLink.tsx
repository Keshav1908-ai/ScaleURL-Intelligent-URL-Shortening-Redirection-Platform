import { useNavigate } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { linksApi } from '@/api/endpoints'
import { PageHeader } from '@/components/layout/PageHeader'
import { Panel } from '@/components/ui/misc'
import { useAuth } from '@/features/auth'
import { LinkForm } from '@/features/links/LinkForm'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

export default function CreateLink() {
  useDocumentTitle('New link')
  const { user } = useAuth()
  const navigate = useNavigate()
  const qc = useQueryClient()

  return (
    <>
      <PageHeader title="New link" description="Shorten a URL and choose how it behaves." back={{ to: '/app/links', label: 'Links' }} />
      <div className="grid gap-8 lg:grid-cols-[minmax(0,640px)_1fr]">
        <Panel className="p-5 sm:p-6">
          <LinkForm
            defaultExpiryDays={user?.preferences.defaultExpiryDays}
            submitLabel="Create link"
            onSubmit={async (v) => {
              const link = await linksApi.create({
                originalUrl: v.originalUrl,
                customAlias: v.customAlias || null,
                title: v.title || null,
                expiresAt: v.expiresAt,
              })
              qc.setQueryData(['link', link.id], link)
              void qc.invalidateQueries({ queryKey: ['links'] })
              void qc.invalidateQueries({ queryKey: ['analytics'] })
              toast.success(`/${link.shortCode} is ready to share`)
              navigate(`/app/links/${link.id}`, { state: { created: true } })
            }}
          />
        </Panel>
        <aside className="hidden text-sm text-muted lg:block">
          <h2 className="text-[13px] font-semibold text-ink-2">Good to know</h2>
          <ul className="mt-3 flex flex-col gap-3 leading-relaxed">
            <li>Aliases are not case-sensitive: /Spring-Sale and /spring-sale are the same link.</li>
            <li>You can change the destination, title and expiry later. The short link itself stays the same.</li>
            <li>Disabled and expired links show visitors a clear page explaining that the link no longer works.</li>
            <li>
              Default expiry and code length are set in <a href="/app/settings?tab=preferences" className="text-primary hover:underline">Settings</a>.
            </li>
          </ul>
        </aside>
      </div>
    </>
  )
}
