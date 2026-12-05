import { useSyncExternalStore } from 'react'
import { apiLog } from './api'
import ApiEditor from './ApiEditor'
import { bindings, type Project } from './flow'
import type { UiDocument } from './types'

/** Shows the user the APIs behind what they see: their data, the backend calls and the published address. */
export default function ApiDrawer({ project, data, busy, onSave, onRemap, onClose }: {
  project: Project
  data: unknown
  busy: boolean
  onSave: (document: UiDocument) => Promise<void>
  onRemap: (dataUrl: string) => void
  onClose: () => void
}) {
  const calls = useSyncExternalStore(apiLog.subscribe, apiLog.get)
  const dataUrl = project.built?.document.dataUrl || project.apiUrl.trim()
  const bound = project.built ? bindings(project.built.document.nodes) : []
  const sample = data === undefined ? '' : JSON.stringify(data, null, 2)
  const published = project.publishedSlug

  return (
    <aside className="drawer" aria-label="APIs">
      <div className="panel-head">
        <h2>APIs</h2>
        <button type="button" className="btn small" onClick={onClose}>Close</button>
      </div>

      <section>
        <h3>Your data API</h3>
        {dataUrl ? <code>GET {dataUrl}</code> : <p className="muted">This screen uses sample data.</p>}
        {project.built ? (
          <ApiEditor key={project.built.version} built={project.built} busy={busy} onSave={onSave} onRemap={onRemap} />
        ) : (
          <p className="muted">
            Add your API in “API to bind” on the Your idea step. After the build you can change it here.
          </p>
        )}
        {dataUrl && project.built && bound.length === 0 && (
          <p className="muted">Nothing on the screen is bound to this API yet.</p>
        )}
        {sample && <pre>{sample.length > 3000 ? `${sample.slice(0, 3000)}\n…` : sample}</pre>}
      </section>

      <section>
        <h3>Your published screen</h3>
        {published ? (
          <p><a href={`/api/published/${published}`} target="_blank" rel="noreferrer">GET /api/published/{published}</a></p>
        ) : (
          <p className="muted">After Release, your app fetches the screen from <code>GET /api/published/&lt;name&gt;</code></p>
        )}
        {project.slot ? (
          <p>
            DivKit for your app: <a href={`/api/delivery/${project.slot}`} target="_blank" rel="noreferrer">
              GET /api/delivery/{project.slot}
            </a>
          </p>
        ) : (
          <p className="muted">Put it in an app slot on the Release step to deliver it as DivKit JSON.</p>
        )}
      </section>

      <section>
        <h3>Backend calls from this page</h3>
        {calls.length === 0 && <p className="muted">None yet.</p>}
        <ul className="calls">
          {calls.map((c) => (
            <li key={c.id}>
              <b>{c.method}</b>
              <code>{c.path}</code>
              <em className={c.status === undefined ? '' : c.status >= 200 && c.status < 300 ? 'pass' : 'fail'}>
                {c.status === undefined ? '…' : `${c.status || 'failed'} · ${c.ms} ms`}
              </em>
            </li>
          ))}
        </ul>
      </section>
    </aside>
  )
}
