import { useEffect } from 'react'

export function useDocumentTitle(title: string | null) {
  useEffect(() => {
    document.title = title ? `${title} | ScaleURL` : 'ScaleURL: short links that report back'
  }, [title])
}
