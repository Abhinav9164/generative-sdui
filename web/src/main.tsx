import { useState } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import PublishedView from './PublishedView'
import Studio from './Studio'
import './styles.css'

/** Both modes stay mounted, so switching never interrupts a running request. */
function Shell() {
  const [mode, setMode] = useState<'studio' | 'editor'>('studio')
  const nav = (
    <div className="modes" role="group" aria-label="Mode">
      {(['studio', 'editor'] as const).map((m) => (
        <button type="button" key={m} aria-pressed={mode === m} onClick={() => setMode(m)}>
          {m === 'studio' ? 'Studio' : 'Editor'}
        </button>
      ))}
    </div>
  )
  return (
    <>
      <div hidden={mode !== 'studio'}><Studio nav={nav} /></div>
      <div hidden={mode !== 'editor'}><App nav={nav} /></div>
    </>
  )
}

const view = new URLSearchParams(window.location.search).get('view')

createRoot(document.getElementById('root')!).render(view ? <PublishedView slug={view} /> : <Shell />)
