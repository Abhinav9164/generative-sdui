import { useEffect, useState } from 'react'
import * as api from './api'
import { Screen } from './Renderer'

/** A minimal client: it knows only the public name and renders whatever the server publishes. */
export default function PublishedView({ slug }: { slug: string }) {
  const [view, setView] = useState<api.Published | null>(null)
  const [error, setError] = useState('')
  const [data, setData] = useState<unknown>(undefined)
  const dataUrl = view?.document.dataUrl

  useEffect(() => {
    if (!dataUrl) return setData(undefined)
    // Live data: refresh now and every 15 seconds.
    const load = () => api.getPublishedData(slug).then(setData).catch((e: Error) => setError(e.message))
    void load()
    const timer = setInterval(() => void load(), 15000)
    return () => clearInterval(timer)
  }, [slug, dataUrl])

  useEffect(() => {
    const load = () =>
      api.getPublished(slug)
        .then((v) => { setView(v); setError('') })
        .catch((e: Error) => setError(e.message))
    void load()
    // Pick up a new publish or rollback without reloading the page.
    const timer = setInterval(() => void load(), 3000)
    return () => clearInterval(timer)
  }, [slug])

  return (
    <main className="viewer">
      {error && <p className="alert" role="alert">{error}</p>}
      {view && <Screen nodes={view.document.nodes} onAction={() => {}} data={data} />}
    </main>
  )
}
