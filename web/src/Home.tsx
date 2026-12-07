import { type FormEvent, useCallback, useEffect, useState } from 'react'
import * as api from './api'
import { appScreens, type Built, copyOf, type Project, projectName, renameLinks, STAGES } from './flow'

/** Every saved project, with the ways to manage it. */
export default function Home({ current, onOpen, onNew, onRenamed, onDeleted }: {
  current: Project
  onOpen: (project: Project) => void
  onNew: () => void
  onRenamed: (id: string, name: string) => void
  onDeleted: (id: string) => void
}) {
  const [projects, setProjects] = useState<api.ProjectSummary[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [renaming, setRenaming] = useState<{ id: string; name: string } | null>(null)
  const [deleting, setDeleting] = useState('')

  const refresh = useCallback(() => api.listProjects().then(setProjects), [])

  useEffect(() => {
    // The open project is saved first, so work from before projects existed is in the list too.
    const saved = current.started
      ? api.saveProject(current.id, projectName(current), current)
      : Promise.resolve()
    saved.then(refresh)
      .catch((e: Error) => setError(`Could not load your projects: ${e.message}. Is the server up to date?`))
    // Only when the page opens: later changes to the open project are saved by Studio.
  }, [refresh])

  async function run(task: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await task()
      await refresh()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  const load = async (id: string): Promise<Project> => {
    const saved = await api.getProject(id)
    return { ...(saved.state as unknown as Project), id }
  }

  const open = (id: string) => run(async () => onOpen(await load(id)))

  function rename(event: FormEvent) {
    event.preventDefault()
    const { id, name } = renaming!
    void run(async () => {
      const project = { ...(await load(id)), name: name.trim() }
      await api.saveProject(id, projectName(project), project)
      onRenamed(id, project.name)
      setRenaming(null)
    })
  }

  const duplicate = (id: string) => run(async () => {
    const original = await load(id)
    // Every screen of the copy has a screen of its own and a new public name, and its buttons follow.
    const all = appScreens(original)
    const taken = new Set<string>()
    const names: Record<string, string> = {}
    for (const s of all) {
      let next = `${s.slug.slice(0, 51)}-copy`
      for (let i = 2; taken.has(next); i++) next = `${s.slug.slice(0, 48)}-copy-${i}`
      taken.add(next)
      names[s.slug] = next
    }
    const made = new Map<string, { id: string; version: number; built: Built }>()
    for (const s of all) {
      if (!s.built) continue
      const created = await api.createScreen(`${s.title} (copy)`.slice(0, 60))
      const document = renameLinks(s.built.document, names)
      const saved = await api.importJson(created.id, JSON.stringify(document))
      made.set(s.slug, { id: created.id, version: saved.version.number, built: { ...s.built, version: saved.version.number, document: saved.version.document } })
    }
    const first = made.get(all[0].slug)
    const extras = (original.screens ?? []).flatMap((s) => {
      const m = made.get(s.slug)
      return m ? [{ ...s, slug: names[s.slug], screenId: m.id, built: m.built }] : []
    })
    const copy = copyOf(
      { ...original, built: first?.built ?? original.built },
      first && { id: first.id, version: first.version },
      original.screens ? extras : undefined,
      original.screens ? names[all[0].slug] : undefined,
    )
    await api.saveProject(copy.id, projectName(copy), copy)
  })

  const remove = (id: string) => run(async () => {
    await api.deleteProject(id)
    setDeleting('')
    onDeleted(id)
  })

  return (
    <main className="home">
      <div className="home-head">
        <h2>Your projects</h2>
        <button type="button" className="btn primary" disabled={busy} onClick={onNew}>＋ New project</button>
      </div>
      {error && (
        <p className="alert" role="alert">
          {error}
          {current.started && (
            <> <button type="button" className="btn small" onClick={() => onOpen(current)}>Continue current project</button></>
          )}
        </p>
      )}
      {projects?.length === 0 && (
        <p className="card-panel muted">Nothing here yet. Start a project and it is saved as you work.</p>
      )}
      <ul className="project-grid">
        {projects?.map((p) => (
          <li key={p.id} className="card-panel">
            {renaming?.id === p.id ? (
              <form className="stack" onSubmit={rename}>
                <input
                  className="text-input"
                  aria-label="Project name"
                  autoFocus
                  value={renaming.name}
                  onChange={(e) => setRenaming({ id: p.id, name: e.target.value })}
                  maxLength={80}
                />
                <div className="project-actions">
                  <button className="btn small" disabled={busy || !renaming.name.trim()}>Save name</button>
                  <button type="button" className="btn small" onClick={() => setRenaming(null)}>Cancel</button>
                </div>
              </form>
            ) : (
              <>
                <h3>{p.name}</h3>
                <p className="muted">
                  {STAGES.find((s) => s.id === p.stage)?.label ?? p.stage} · {new Date(p.updatedAt).toLocaleString()}
                </p>
                {deleting === p.id ? (
                  <>
                    <p className="muted">Delete this project? Anything it published stays live.</p>
                    <div className="project-actions">
                      <button type="button" className="btn small danger" disabled={busy} onClick={() => void remove(p.id)}>
                        Yes, delete
                      </button>
                      <button type="button" className="btn small" onClick={() => setDeleting('')}>Keep it</button>
                    </div>
                  </>
                ) : (
                  <div className="project-actions">
                    <button type="button" className="btn small open" disabled={busy} onClick={() => void open(p.id)}>Open</button>
                    <button type="button" className="btn small" disabled={busy} onClick={() => setRenaming({ id: p.id, name: p.name })}>
                      Rename
                    </button>
                    <button type="button" className="btn small" disabled={busy} onClick={() => void duplicate(p.id)}>Duplicate</button>
                    <button type="button" className="btn small" disabled={busy} onClick={() => setDeleting(p.id)}>Delete</button>
                  </div>
                )}
              </>
            )}
          </li>
        ))}
      </ul>
    </main>
  )
}
