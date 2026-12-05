import { type FormEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import * as api from './api'
import { type Image, readImage } from './image'
import { type Action, Screen } from './Renderer'
import type { Saved, UiNode, Version } from './types'

const EXAMPLES = [
  'A food delivery checkout with a coupon field',
  'A login screen with social sign-in buttons',
  'A fitness app home with today\u2019s stats',
  'A product page with price and add to cart',
]

export default function App({ nav }: { nav: ReactNode }) {
  const [generator, setGenerator] = useState('')
  const [nodes, setNodes] = useState<UiNode[]>([])
  const [versions, setVersions] = useState<Version[]>([])
  const [current, setCurrent] = useState<number | null>(null)
  const [prompt, setPrompt] = useState('')
  const [image, setImage] = useState<Image | null>(null)
  const [importText, setImportText] = useState('')
  const [notes, setNotes] = useState<string[]>([])
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [copied, setCopied] = useState(false)
  const [fileKey, setFileKey] = useState(0)
  const [slug, setSlug] = useState('')
  const [live, setLive] = useState<api.Published | null>(null)
  const [saved, setSaved] = useState<{ id: string; name: string }[]>([])
  const [openId, setOpenId] = useState<string | null>(null)
  const [apiUrl, setApiUrl] = useState('')
  const [data, setData] = useState<unknown>(undefined)
  const screenId = useRef<string | null>(null)

  useEffect(() => {
    api.getInfo().then((i) => setGenerator(i.generator)).catch(() => setError('The server is not reachable on port 8080'))
    void refreshScreens()
    // Screens can also be created outside this tab, for example by an agent over MCP.
    const onFocus = () => void refreshScreens()
    window.addEventListener('focus', onFocus)
    return () => window.removeEventListener('focus', onFocus)
  }, [])

  const base = versions.find((v) => v.number === current)?.document ?? null

  const dataUrl = busy ? apiUrl.trim() || base?.dataUrl : versions.find((v) => v.number === current)?.document.dataUrl

  useEffect(() => {
    setData(undefined)
    if (!dataUrl) return
    let stale = false
    api.previewData(dataUrl)
      .then((d) => { if (!stale) setData(d) })
      .catch((e: Error) => { if (!stale) setError(e.message) })
    return () => { stale = true }
  }, [dataUrl])

  async function refreshScreens() {
    try {
      setSaved(await api.getScreens())
    } catch {
      // The offline badge and error message already cover an unreachable server.
    }
  }

  /** Opens a saved screen at its latest version. */
  async function openScreen(id: string) {
    startOver()
    try {
      const found = await api.getVersions(id)
      screenId.current = id
      setOpenId(id)
      setVersions(found)
      setCurrent(found[0]?.number ?? null)
      setNodes(found[0]?.document.nodes ?? [])
    } catch (e) {
      setError((e as Error).message)
    }
  }

  async function ensureScreen() {
    screenId.current ??= (await api.createScreen(prompt.slice(0, 60) || 'Untitled')).id
    return screenId.current
  }

  async function run(work: (id: string) => Promise<Saved>) {
    const before = nodes
    setBusy(true)
    setError('')
    setMessage('')
    setNotes([])
    try {
      const id = await ensureScreen()
      setOpenId(id)
      const result = await work(id)
      setNodes(result.version.document.nodes)
      setCurrent(result.version.number)
      setNotes(result.unsupported)
      setVersions(await api.getVersions(id))
    } catch (e) {
      setNodes(before)
      setError((e as Error).message)
    } finally {
      setBusy(false)
      void refreshScreens()
    }
  }

  function submit(event: FormEvent) {
    event.preventDefault()
    // An image means "recreate this", so it does not build on the current screen.
    const editing = image ? null : base
    void run((id) => {
      setNodes([])
      return api.generate(
        id,
        { prompt, base: editing, imageBase64: image?.base64, imageType: image?.type,
          apiUrl: apiUrl.trim() || undefined },
        {
          node: (n) => setNodes((all) => [...all, n]),
          reset: () => setNodes([]),
        },
      )
    })
  }

  function pickImage(file: File | undefined) {
    if (!file) return setImage(null)
    readImage(file).then(setImage).catch((e: Error) => setError(e.message))
  }

  function startOver() {
    screenId.current = null
    setOpenId(null)
    setNodes([])
    setVersions([])
    setCurrent(null)
    setNotes([])
    setImage(null)
    setFileKey((k) => k + 1) // remount the file input so it forgets the old file name
    setPrompt('')
    setError('')
    setMessage('')
    setSlug('')
    setLive(null)
    setApiUrl('')
  }

  async function publish(event: FormEvent) {
    event.preventDefault()
    if (!screenId.current || current === null) return
    setError('')
    try {
      setLive(await api.publish(screenId.current, current, slug))
    } catch (e) {
      setError((e as Error).message)
    }
  }

  function onAction(action: Action) {
    if (action.type === 'openUrl' && action.value.startsWith('https://')) {
      window.open(action.value, '_blank', 'noopener,noreferrer')
    } else if (action.type !== 'none') {
      setMessage(`Action: ${action.type} ${action.value}`)
    }
  }

  const json = JSON.stringify({ schemaVersion: 1, nodes, dataUrl }, null, 2)

  async function copyJson() {
    await navigator.clipboard.writeText(json)
    setCopied(true)
    setTimeout(() => setCopied(false), 1500)
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="logo" aria-hidden="true">◆</span>
          <h1>Generative SDUI</h1>
          {nav}
        </div>
        <div className="top-actions">
          <span className={`badge ${generator ? 'on' : ''}`}>{generator || 'offline'}</span>
          <button type="button" className="btn ghost" onClick={startOver} disabled={busy}>New screen</button>
        </div>
      </header>

      <aside className="sidebar">
        <form className="card-panel" onSubmit={submit}>
          <h2>{base && !image ? 'Refine this screen' : 'Describe a screen'}</h2>
          <textarea
            aria-label="Prompt"
            placeholder={base ? 'e.g. make the main button red' : 'e.g. a login form with email and password'}
            value={prompt}
            onChange={(e) => setPrompt(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) e.currentTarget.form?.requestSubmit()
            }}
            maxLength={4000}
            rows={4}
          />
          {!base && (
            <div className="chips">
              {EXAMPLES.map((example) => (
                <button type="button" key={example} className="chip" onClick={() => setPrompt(example)}>
                  {example}
                </button>
              ))}
            </div>
          )}
          <label className={`drop ${image ? 'filled' : ''}`}>
            <span>{image ? 'Screenshot attached. Click to replace' : '＋ Add a screenshot or mockup'}</span>
            <small>PNG or JPEG, up to 5 MB</small>
            <input
              key={fileKey}
              type="file"
              accept="image/png,image/jpeg"
              onChange={(e) => pickImage(e.target.files?.[0])}
            />
          </label>
          <input
            className="text-input"
            type="url"
            aria-label="API address"
            placeholder={base?.dataUrl ?? 'API to bind (optional): https://…'}
            value={apiUrl}
            onChange={(e) => setApiUrl(e.target.value)}
          />
          <button className="btn primary" disabled={busy || !generator || (!prompt.trim() && !image)}>
            {busy ? <><span className="spinner" /> Working…</> : base && !image ? 'Apply change' : 'Generate'}
          </button>
          <small className="hint">⌘ + Return to send</small>
        </form>

        {error && <p className="alert" role="alert">{error}</p>}
        {notes.length > 0 && (
          <div className="card-panel notes">
            <h2>Notes</h2>
            <ul>{notes.map((n, i) => <li key={i}>{n}</li>)}</ul>
          </div>
        )}

        <details className="card-panel">
          <summary>Import JSON (DivKit or our format)</summary>
          <textarea aria-label="JSON to import" value={importText} onChange={(e) => setImportText(e.target.value)} rows={8} />
          <button type="button" className="btn ghost" disabled={busy || !importText.trim()} onClick={() => void run((id) => api.importJson(id, importText))}>
            Import
          </button>
        </details>

        {versions.length > 0 && (
          <form className="card-panel" onSubmit={(e) => void publish(e)}>
            <h2>Publish</h2>
            <input
              className="text-input"
              aria-label="Public name"
              placeholder="public-name, e.g. checkout"
              value={slug}
              onChange={(e) => setSlug(e.target.value.toLowerCase())}
              maxLength={60}
            />
            <button className="btn ghost" disabled={busy || !slug || current === null}>Publish v{current}</button>
            {live && (
              <small className="hint">
                Live: v{live.version} at <a href={`/?view=${live.slug}`} target="_blank" rel="noreferrer">/?view={live.slug}</a>
              </small>
            )}
          </form>
        )}

        {versions.length > 0 && (
          <div className="card-panel">
            <h2>History</h2>
            <ul className="versions">
              {versions.map((v) => (
                <li key={v.number}>
                  <button
                    type="button"
                    className={v.number === current ? 'active' : ''}
                    disabled={busy}
                    onClick={() => { setCurrent(v.number); setNodes(v.document.nodes); setNotes([]) }}
                  >
                    <b>v{v.number}</b>
                    <span>{v.prompt || 'From image'}</span>
                    <em>{v.sourceType}</em>
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}

        {saved.length > 0 && (
          <div className="card-panel">
            <div className="panel-head">
              <h2>Saved screens</h2>
              <button type="button" className="btn small" onClick={() => void refreshScreens()}>Refresh</button>
            </div>
            <ul className="versions">
              {saved.map((s) => (
                <li key={s.id}>
                  <button
                    type="button"
                    className={s.id === openId ? 'active' : ''}
                    disabled={busy}
                    onClick={() => void openScreen(s.id)}
                  >
                    <span>{s.name}</span>
                    <em>{s.id.slice(0, 4)}</em>
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}
      </aside>

      <main className="canvas">
        {image && (
          <figure className="reference">
            <img src={image.preview} alt="Uploaded reference" />
            <figcaption>Reference</figcaption>
          </figure>
        )}
        <figure className="device">
          <div className="phone">
            <div className="island" aria-hidden="true" />
            <div className="screen" key={current ?? 'draft'}>
              {nodes.length > 0 && <Screen nodes={nodes} onAction={onAction} data={data} />}
              {busy && (
                <div className="skeleton" role="status" aria-label="Generating">
                  <i /><i /><i />
                </div>
              )}
              {!busy && nodes.length === 0 && (
                <div className="empty">
                  <strong>Your screen appears here</strong>
                  <span>Describe it, attach a screenshot, or import JSON.</span>
                </div>
              )}
            </div>
            {message && <p className="toast" role="status">{message}</p>}
          </div>
          <figcaption>{busy ? `Streaming · ${nodes.length} elements` : 'Live preview'}</figcaption>
        </figure>
      </main>

      <aside className="inspector">
        <div className="inspector-head">
          <h2>JSON · {nodes.length} nodes</h2>
          <button type="button" className="btn small" onClick={() => void copyJson()} disabled={!nodes.length}>
            {copied ? 'Copied' : 'Copy'}
          </button>
        </div>
        <pre>{nodes.length ? json : '// The generated document shows here'}</pre>
      </aside>
    </div>
  )
}
