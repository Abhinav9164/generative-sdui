import { type FormEvent, useState } from 'react'
import { bindings, type Built, withApi } from './flow'
import type { UiDocument } from './types'

/** Lets the user change which API the built screen reads, and which fields go where. */
export default function ApiEditor({ built, busy, onSave, onRemap }: {
  built: Built
  busy: boolean
  onSave: (document: UiDocument) => Promise<void>
  onRemap: (dataUrl: string) => void
}) {
  const [url, setUrl] = useState(built.document.dataUrl ?? '')
  const [fields, setFields] = useState(() => bindings(built.document.nodes))
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const address = url.trim()
  const changed = address !== (built.document.dataUrl ?? '')
    || JSON.stringify(fields) !== JSON.stringify(bindings(built.document.nodes))

  async function save(event: FormEvent) {
    event.preventDefault()
    setSaving(true)
    setError('')
    try {
      await onSave(withApi(built.document, address, fields))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <form className="stack" onSubmit={(e) => void save(e)}>
      <input
        className="text-input"
        type="url"
        aria-label="Data API address"
        placeholder="https://… (returns JSON)"
        value={url}
        onChange={(e) => setUrl(e.target.value)}
        maxLength={1000}
      />
      {fields.length > 0 && (
        <ul className="bindings">
          {fields.map((b, i) => (
            <li key={`${b.node} ${b.field}`}>
              <label>
                {b.element} · {b.field}
                <input
                  className="text-input"
                  value={b.value}
                  onChange={(e) => setFields(fields.map((f, j) => (j === i ? { ...f, value: e.target.value } : f)))}
                />
              </label>
            </li>
          ))}
        </ul>
      )}
      {error && <p className="alert" role="alert">{error}</p>}
      <button className="btn primary" disabled={busy || saving || !changed}>
        {saving ? 'Saving…' : 'Save API changes'}
      </button>
      <button type="button" className="btn ghost" disabled={busy || saving || !address} onClick={() => onRemap(address)}>
        Ask the Developer to map the fields
      </button>
      <p className="muted">
        Saving is free and makes a new version, which you approve and test again. Asking the Developer uses API credit.
        A published screen changes only when you release again.
      </p>
    </form>
  )
}
