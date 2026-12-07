import { useEffect, useState } from 'react'
import * as api from './api'
import { type Action, Screen } from './Renderer'

const NAME = /^[a-z0-9]+(-[a-z0-9]+)*$/

/** A minimal client: it knows only the public name and renders whatever the server publishes. */
export default function PublishedView({ slug: first }: { slug: string }) {
  // The screens opened so far, so that Back returns to the one before.
  const [trail, setTrail] = useState([first])
  const slug = trail[trail.length - 1]
  const [view, setView] = useState<api.Published | null>(null)
  const [error, setError] = useState('')
  const [data, setData] = useState<unknown>(undefined)
  const dataUrl = view?.document.dataUrl

  useEffect(() => setTrail([first]), [first])

  useEffect(() => {
    setView(null)
    setError('')
  }, [slug])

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

  function onAction(action: Action) {
    if (action.type === 'navigate' && NAME.test(action.value) && action.value.length <= 60) {
      setTrail((now) => [...now, action.value])
    } else if (action.type === 'openUrl' && action.value.startsWith('https://')) {
      window.open(action.value, '_blank', 'noopener,noreferrer')
    }
  }

  return (
    <main className="viewer">
      {trail.length > 1 && (
        <button type="button" className="btn small" onClick={() => setTrail((now) => now.slice(0, -1))}>← Back</button>
      )}
      {error && <p className="alert" role="alert">{error}</p>}
      {view && <Screen nodes={view.document.nodes} onAction={onAction} data={data} />}
    </main>
  )
}
