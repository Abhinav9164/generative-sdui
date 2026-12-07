import { type FormEvent, useState } from 'react'
import { type AppScreen, appScreens, brokenLinks, linksTo, type Project } from './flow'

/** The screens of the app: add one, link the one on show to another, or remove it. */
export default function ScreensPanel({ project, shown, busy, onAdd, onLink, onRemove }: {
  project: Project
  shown: AppScreen
  busy: boolean
  onAdd: (title: string, goal: string, firstName?: string) => void
  onLink: (to: AppScreen) => void
  onRemove: () => void
}) {
  const screens = appScreens(project)
  const others = screens.filter((s) => s.slug !== shown.slug)
  const [open, setOpen] = useState(false)
  const [title, setTitle] = useState('')
  const [goal, setGoal] = useState('')
  const [firstName, setFirstName] = useState('home')
  const [target, setTarget] = useState('')
  const broken = brokenLinks(project)
  const incoming = linksTo(project, shown.slug)

  function submit(event: FormEvent) {
    event.preventDefault()
    onAdd(title.trim(), goal.trim(), project.mainSlug ? undefined : firstName.trim())
    setOpen(false)
    setTitle('')
    setGoal('')
  }

  return (
    <div className="card-panel stack">
      <h3>Screens</h3>
      <p className="muted">
        {screens.length === 1
          ? 'One screen so far. Add more, then give buttons somewhere to go.'
          : `${screens.length} screens: ${screens.map((s) => s.slug).join(', ')}. You are looking at ${shown.slug}.`}
      </p>
      {broken.length > 0 && (
        <p className="alert" role="alert">
          {broken.map((b) => `A button on ${b.from} opens "${b.to}", which does not exist.`).join(' ')}
        </p>
      )}

      {others.length > 0 && (
        <form
          className="stack"
          onSubmit={(e) => { e.preventDefault(); const to = others.find((s) => s.slug === target); if (to) onLink(to) }}
        >
          <label className="stack">
            <span className="muted">Add a button on {shown.slug} that opens</span>
            <select className="text-input" value={target} onChange={(e) => setTarget(e.target.value)}>
              <option value="">Choose a screen</option>
              {others.map((s) => <option key={s.slug} value={s.slug}>{s.slug}</option>)}
            </select>
          </label>
          <button className="btn small" disabled={busy || !target}>Add the button</button>
        </form>
      )}

      {!shown.main && (
        <>
          <button
            type="button"
            className="btn small danger"
            disabled={busy || incoming > 0}
            onClick={() => { if (window.confirm(`Remove the screen ${shown.slug}?`)) onRemove() }}
          >
            Remove this screen
          </button>
          {incoming > 0 && <p className="muted">{incoming} button(s) on other screens still open it. Change those first.</p>}
        </>
      )}

      {open ? (
        <form className="stack" onSubmit={submit}>
          {!project.mainSlug && (
            <label className="stack">
              <span className="muted">Name for the first screen, used in links</span>
              <input className="text-input" value={firstName} maxLength={40} onChange={(e) => setFirstName(e.target.value)} />
            </label>
          )}
          <label className="stack">
            <span className="muted">Name of the new screen</span>
            <input className="text-input" autoFocus value={title} maxLength={40} placeholder="e.g. watch" onChange={(e) => setTitle(e.target.value)} />
          </label>
          <label className="stack">
            <span className="muted">What is on it</span>
            <textarea rows={3} maxLength={1000} value={goal} placeholder="e.g. a video player with its title, channel and comments" onChange={(e) => setGoal(e.target.value)} />
          </label>
          <div className="project-actions">
            <button className="btn primary" disabled={busy || !title.trim() || !goal.trim() || (!project.mainSlug && !firstName.trim())}>
              Build this screen
            </button>
            <button type="button" className="btn" onClick={() => setOpen(false)}>Cancel</button>
          </div>
        </form>
      ) : (
        <button type="button" className="btn" disabled={busy} onClick={() => setOpen(true)}>＋ Add a screen</button>
      )}
    </div>
  )
}
