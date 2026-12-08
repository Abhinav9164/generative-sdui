import { type FormEvent, type ReactNode, useEffect, useRef, useState } from 'react'
import * as api from './api'
import ApiDrawer from './ApiDrawer'
import Home from './Home'
import { readImage } from './image'
import Office from './Office'
import ScreensPanel from './ScreensPanel'
import ElementEditor from './ElementEditor'
import { type Action, Screen } from './Renderer'
import * as studio from './flow'
import { type Project, type Stage, STAGES } from './flow'
import type { Answer, UiDocument, UiNode } from './types'

const EXAMPLES = [
  'A food delivery checkout with a coupon field',
  'A login screen with social sign-in buttons',
  'A fitness app home with today’s stats',
]

/** One screen per stage. Nothing moves to the next agent until the user approves. */
export default function Studio({ nav }: { nav: ReactNode }) {
  const [project, setProject] = useState<Project>(studio.load)
  const [working, setWorking] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [visiting, setVisiting] = useState(false)
  const [showApi, setShowApi] = useState(false)
  const [streamed, setStreamed] = useState<UiNode[]>([])
  const [data, setData] = useState<unknown>(undefined)
  const [message, setMessage] = useState('')
  // The screen on show in the phone, by public name. The first screen is the one built through the stages.
  const [viewing, setViewing] = useState('')
  const p = project
  const busy = working !== null
  const screens = studio.appScreens(p)
  const shown = screens.find((s) => s.slug === viewing) ?? screens[0]
  const [home, setHome] = useState(true)
  const [generator, setGenerator] = useState('')
  const [demo, setDemo] = useState(false)
  // Hand edits: a copy of the screen's elements that is changed in the preview and saved as a new version.
  const [draft, setDraft] = useState<UiNode[] | null>(null)
  const [pickedId, setPickedId] = useState('')
  const [saving, setSaving] = useState(false)
  const editing = draft !== null

  useEffect(() => {
    api.getInfo().then((i) => { setGenerator(i.generator); setDemo(!!i.demo) }).catch(() => setError('The server is not reachable on port 8080'))
  }, [])

  useEffect(() => { studio.save(project) }, [project])

  // Saved on the server too, shortly after the last change, once there is something worth keeping.
  useEffect(() => {
    if (!project.started) return
    const timer = setTimeout(() => {
      api.saveProject(project.id, studio.projectName(project), project)
        .catch((e: Error) => setError(`Not saved to the server: ${e.message}`))
    }, 500)
    return () => clearTimeout(timer)
  }, [project])

  /** Saves before leaving the open project. If that fails, we stay, so no work is dropped. */
  async function leave(then: () => void) {
    setError('')
    try {
      if (p.started) await api.saveProject(p.id, studio.projectName(p), p)
      then()
    } catch (e) {
      setError(`Could not save this project, so it stays open: ${(e as Error).message}`)
    }
  }

  function show(next: Project) {
    setProject({ ...studio.emptyProject(), ...next })
    setStreamed([])
    setMessage('')
    setError('')
    setVisiting(false)
    setShowApi(false)
    setHome(false)
    stopEditing()
    setViewing('')
  }

  function stopEditing() {
    setDraft(null)
    setPickedId('')
  }

  // Each stage is a new screen, so it starts at the top.
  const scroller = useRef<HTMLElement>(null)
  useEffect(() => {
    // The braces matter: some browsers return a promise here, and React treats a return value as cleanup.
    scroller.current?.scrollTo(0, 0)
  }, [project.stage])

  const dataUrl = p.built?.document.dataUrl ?? (working === 'Developer' ? p.apiUrl.trim() : '')
  useEffect(() => {
    setData(undefined)
    if (!dataUrl) return
    let stale = false
    api.previewData(dataUrl)
      .then((d) => { if (!stale) setData(d) })
      .catch((e: Error) => { if (!stale) setError(e.message) })
    return () => { stale = true }
  }, [dataUrl])

  function go(stage: Stage) {
    stopEditing()
    setError('')
    setMessage('')
    setProject((current) => ({ ...current, stage }))
  }

  async function ask(agent: string, task: () => Promise<void>) {
    setWorking(agent)
    setError('')
    setMessage('')
    try {
      await task()
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setWorking(null)
    }
  }

  const input = (from: Project): api.StageInput => ({
    prompt: from.prompt,
    imageBase64: from.image?.base64,
    imageType: from.image?.type,
    apiUrl: from.apiUrl.trim() || undefined,
    answers: from.answers,
    round: from.round,
  })

  async function writeRequirements(from: Project, feedback?: string) {
    const prd = await api.writeRequirements({ ...input(from), requirements: from.prd?.requirements, feedback })
    setProject(studio.withPrd(from, prd))
  }

  /** The PM either asks something or, with nothing left to ask, writes the requirements. */
  async function interview(from: Project) {
    const result = await api.clarify(input(from))
    const next: Project = { ...from, stage: 'questions', understood: result.summary, questions: result.questions }
    setProject(next)
    if (result.questions.length === 0) await writeRequirements(next)
  }

  function start() {
    const fresh: Project = {
      ...studio.emptyProject(), id: p.id, name: p.name, prompt: p.prompt, apiUrl: p.apiUrl, image: p.image, started: true,
    }
    void ask('Product manager', () => interview(fresh))
  }

  function answer(answers: Answer[], skip: boolean) {
    const next: Project = { ...p, answers: [...p.answers, ...answers], round: p.round + 1, questions: [] }
    setProject(next)
    void ask('Product manager', () => (skip ? writeRequirements(next) : interview(next)))
  }

  function design(from: Project, feedback?: string) {
    void ask('Designer', async () => {
      const result = await api.writeDesign({
        ...input(from), requirements: from.prd!.requirements, design: from.design, feedback,
      })
      setProject(studio.withDesign(from, result))
    })
  }

  /** The other screens of the app, so that buttons can lead to them. */
  const others = (from: Project, slug: string) =>
    studio.appScreens(from).filter((s) => s.slug !== slug && s.built).map(({ slug: name, title }) => ({ slug: name, title }))

  /** Builds one more screen of the app, or changes one that exists. */
  function buildExtra(from: Project, target: { slug: string; title: string; goal: string }, feedback?: string, firstName?: string) {
    const existing = from.screens?.find((s) => s.slug === target.slug)
    const base: Project = firstName ? { ...from, mainSlug: firstName } : from
    setStreamed([])
    setViewing(target.slug)
    void ask('Developer', async () => {
      const screenId = existing?.screenId ?? (await api.createScreen(target.title.slice(0, 60) || 'Screen')).id
      const saved = await api.build(
        screenId,
        {
          ...input(base), requirements: base.prd!.requirements, design: base.design,
          document: feedback ? existing?.built.document : undefined, feedback,
          screenGoal: target.goal, screens: others(base, target.slug),
        },
        { node: (n) => setStreamed((all) => [...all, n]), reset: () => setStreamed([]) },
      )
      const entry = {
        ...target, screenId,
        built: { version: saved.version.number, document: saved.version.document, notes: saved.unsupported },
      }
      setProject((current) => {
        const list = current.screens ?? []
        return {
          ...current, mainSlug: current.mainSlug ?? base.mainSlug, stage: 'build', report: undefined,
          screens: list.some((s) => s.slug === target.slug) ? list.map((s) => (s.slug === target.slug ? entry : s)) : [...list, entry],
          approved: { prd: true, design: true },
        }
      })
    })
  }

  function addScreen(title: string, goal: string, firstName?: string) {
    const first = firstName ? studio.freeSlug(firstName, []) : screens[0].slug
    const slug = studio.freeSlug(title, [first, ...screens.map((s) => s.slug)])
    buildExtra(p, { slug, title, goal }, undefined, firstName ? first : undefined)
  }

  /** feedback means "change what you built"; without it the screen is built from scratch. */
  function build(from: Project, feedback?: string) {
    const previous = feedback ? from.built?.document : undefined
    setProject({ ...from, stage: 'build' })
    setStreamed([])
    void ask('Developer', async () => {
      const screenId = from.screenId
        ?? (await api.createScreen(from.prd!.title.slice(0, 60) || 'Untitled')).id
      setProject((current) => ({ ...current, screenId }))
      const saved = await api.build(
        screenId,
        {
          ...input(from), requirements: from.prd!.requirements, design: from.design, document: previous, feedback,
          screens: others(from, studio.appScreens(from)[0].slug),
        },
        { node: (n) => setStreamed((all) => [...all, n]), reset: () => setStreamed([]) },
      )
      setProject(studio.withBuilt({ ...from, screenId }, {
        version: saved.version.number, document: saved.version.document, notes: saved.unsupported,
      }))
    })
  }

  function test(from: Project) {
    setProject({ ...from, stage: 'test' })
    void ask('QA', async () => {
      const report = await api.runTests({
        ...input(from), requirements: from.prd!.requirements, document: from.built!.document,
      })
      setProject(studio.withReport(from, report))
    })
  }

  /** A hand edit of the API: no agent is called, but the new version needs approval and testing again. */
  async function saveApi(document: UiDocument) {
    if (document.dataUrl) await api.previewData(document.dataUrl) // refuse an address that does not work
    const saved = await api.importJson(p.screenId!, JSON.stringify(document))
    setError('')
    setProject((current) => studio.withBuilt({ ...current, apiUrl: document.dataUrl ?? '' }, {
      version: saved.version.number, document: saved.version.document, notes: current.built?.notes ?? [],
    }))
  }

  /** A hand edit becomes a new version of the screen on show, like a change from the Developer, but free. */
  async function saveDocument(document: UiDocument) {
    const target = shown
    if (!target.built || !target.screenId) return
    setSaving(true)
    setError('')
    try {
      const saved = await api.importJson(target.screenId, JSON.stringify(document))
      setProject((current) => studio.withScreenBuilt(current, target.slug, {
        version: saved.version.number, document: saved.version.document, notes: target.built!.notes,
      }))
      stopEditing()
    } catch (e) {
      setError(`Could not save the changes: ${(e as Error).message}`)
    } finally {
      setSaving(false)
    }
  }

  const saveEdits = () => (draft && shown.built ? saveDocument({ ...shown.built.document, nodes: draft }) : Promise.resolve())

  /** Puts a button on the screen on show that opens another screen. */
  function addLink(to: studio.AppScreen) {
    const document = shown.built!.document
    const root = document.nodes.find((n) => n.parent === '' && ['column', 'row', 'card'].includes(n.type))
    if (!root) return setError('This screen has no box to put a button in.')
    let id = `open-${to.slug}`
    while (document.nodes.some((n) => n.id === id)) id += '-2'
    const button = {
      id, parent: root.id, type: 'button',
      props: { label: to.title.slice(0, 40), variant: 'secondary', action: { type: 'navigate', value: to.slug } },
    }
    void saveDocument({ ...document, nodes: [...document.nodes, button] })
  }

  function removeScreen() {
    setProject((current) => studio.withoutScreen(current, shown.slug))
    setViewing('')
  }

  const changeNode = (id: string, props: Record<string, any>) =>
    setDraft((now) => now && now.map((n) => (n.id === id ? { ...n, props } : n)))

  const removeNode = (id: string) => {
    setDraft((now) => now && now.filter((n) => n.id !== id))
    setPickedId('')
  }

  function remapApi(apiUrl: string) {
    setShowApi(false)
    build({ ...p, apiUrl }, 'Bind the screen to the fields of the API, replacing sample or outdated values.')
  }

  const approve = {
    requirements: () => {
      const next: Project = { ...p, stage: 'design', approved: { ...p.approved, prd: true } }
      setProject(next)
      if (!p.design) design(next)
    },
    design: () => {
      const next: Project = { ...p, stage: 'build', approved: { ...p.approved, design: true } }
      if (p.built) setProject(next)
      else build(next)
    },
    build: () => {
      const next: Project = { ...p, stage: 'test', approved: { ...p.approved, build: true } }
      if (p.report) setProject(next)
      else test(next)
    },
    test: () => setProject({ ...p, stage: 'release', approved: { ...p.approved, test: true } }),
  }

  function onAction(action: Action) {
    if (action.type === 'navigate' && screens.some((s) => s.built && s.slug === action.value)) {
      stopEditing()
      setViewing(action.value)
    } else if (action.type === 'openUrl' && action.value.startsWith('https://')) {
      window.open(action.value, '_blank', 'noopener,noreferrer')
    } else if (action.type !== 'none') {
      setMessage(`Action: ${action.type} ${action.value}`)
    }
  }

  const at = STAGES.findIndex((s) => s.id === p.stage)
  const stage = STAGES[at]
  const previous = STAGES[at - 1]
  const following = STAGES[at + 1]
  const preview = p.stage === 'design' && p.design
    ? { nodes: studio.wireframe(p.design), caption: 'Wireframe of the design' }
    : p.stage === 'build' && working === 'Developer'
      ? { nodes: streamed, caption: `Building · ${streamed.length} elements` }
      : ['build', 'test', 'release'].includes(p.stage) && p.built
        ? editing
          ? { nodes: draft, caption: `${shown.slug}, version ${shown.built!.version}. Editing: click an element` }
          : { nodes: shown.built!.document.nodes, caption: `${shown.slug}, version ${shown.built!.version}. Try it` }
        : null

  return (
    <div className="studio">
      <header className="topbar">
        <div className="brand">
          <span className="logo" aria-hidden="true">◆</span>
          <h1>Generative SDUI</h1>
          {nav}
        </div>
        <div className="top-actions">
          {demo && <span className="badge" title="Screens are canned and nothing is kept for long">public demo · resets daily</span>}
          <span className={`badge ${generator ? 'on' : ''}`}>{generator || 'offline'}</span>
          <button
            type="button"
            className="btn ghost"
            aria-pressed={home}
            disabled={busy}
            onClick={() => void leave(() => { setShowApi(false); setVisiting(false); setHome(true) })}
          >
            Projects
          </button>
          <button type="button" className="btn ghost" hidden={home} aria-pressed={showApi} onClick={() => setShowApi((v) => !v)}>
            API
          </button>
          <button type="button" className="btn ghost" hidden={home} aria-pressed={visiting} onClick={() => setVisiting((v) => !v)}>
            {visiting ? 'Back to work' : 'Visit office'}
          </button>
          <button
            type="button"
            className="btn ghost"
            hidden={home}
            disabled={busy}
            onClick={() => void leave(() => show(studio.emptyProject()))}
          >
            New project
          </button>
        </div>
      </header>

      <nav aria-label="Stages" hidden={home}>
        <ol className="stepper">
          {STAGES.map((s, i) => (
            <li key={s.id}>
              <button
                type="button"
                aria-current={s.id === p.stage ? 'step' : undefined}
                className={isApproved(p, s.id) ? 'approved' : ''}
                disabled={busy || !studio.canOpen(p, s.id)}
                onClick={() => go(s.id)}
              >
                <i>{isApproved(p, s.id) ? '✓' : i + 1}</i>
                <span>{s.label}<small>{s.agent}</small></span>
              </button>
            </li>
          ))}
        </ol>
      </nav>

      <div className="workspace">
        {/* The office is scenery until the user visits it; only then can teammates be clicked. */}
        <div className={`backdrop ${visiting ? 'front' : ''}`} inert={!visiting}>
          <Office steps={studio.officeSteps(p, working)} busy={busy} />
        </div>
        {home && error && <p className="alert floating" role="alert">{error}</p>}
        {home && (
          <Home
            current={p}
            onOpen={(next) => (next.id === p.id ? (setError(''), setHome(false)) : void leave(() => show(next)))}
            onNew={() => void leave(() => show(studio.emptyProject()))}
            onRenamed={(id, name) => setProject((now) => (now.id === id ? { ...now, name } : now))}
            onDeleted={(id) => setProject((now) => (now.id === id ? studio.emptyProject() : now))}
          />
        )}
        <main className={`stage-grid ${preview ? 'has-preview' : ''}`} hidden={visiting || home}>
          <section className="card-panel stage-panel" aria-busy={busy} ref={scroller}>
            {error && <p className="alert" role="alert">{error}</p>}
            <div className="stage-nav">
              {previous && (
                <button type="button" className="btn small" disabled={busy} onClick={() => go(previous.id)}>
                  ← Back to {previous.label}
                </button>
              )}
              {following && studio.canOpen(p, following.id) && (
                <button type="button" className="btn small next" disabled={busy} onClick={() => go(following.id)}>
                  {following.label} →
                </button>
              )}
            </div>
            <h2>{stage.agent === 'You' ? stage.label : `${stage.agent} · ${stage.label}`}</h2>
            {working && (
              <p className="working" role="status"><span className="spinner" /> {working} is working…</p>
            )}

            {p.stage === 'brief' && (
              <Brief project={p} busy={busy} onChange={setProject} onStart={start} onError={setError} />
            )}
            {p.stage === 'questions' && (
              <Questions
                key={p.round}
                project={p}
                busy={busy}
                onAnswer={answer}
                onWrite={() => void ask('Product manager', () => writeRequirements(p))}
              />
            )}
            {p.stage === 'requirements' && p.prd && (
              <Requirements
                key={p.prd.requirements.map((r) => r.text).join('|')}
                project={p}
                busy={busy}
                onEdit={(texts) => setProject(studio.withPrd(p, { ...p.prd!, requirements: studio.numbered(texts) }))}
                onRevise={(feedback) => void ask('Product manager', () => writeRequirements(p, feedback))}
                onApprove={approve.requirements}
              />
            )}

            {p.stage === 'design' && (
              <>
                {p.design && (
                  <>
                    <p>{p.design.summary}</p>
                    <ol className="sections">
                      {p.design.sections.map((s, i) => (
                        <li key={i}>
                          <b>{s.title}</b> <em>{s.layout}</em>
                          <p className="muted">{s.purpose}</p>
                        </li>
                      ))}
                    </ol>
                    <Review
                      key={p.design.summary}
                      busy={busy}
                      approve="Approve design, send to Developer"
                      onApprove={approve.design}
                      placeholder="e.g. put the total above the coupon field"
                      onChange={(feedback) => design(p, feedback)}
                    />
                  </>
                )}
                {!p.design && !busy && (
                  <button type="button" className="btn primary" onClick={() => design(p)}>Ask the designer</button>
                )}
              </>
            )}

            {p.stage === 'build' && (
              <>
                {p.built && !busy && (
                  <>
                    <p>The screen is built. Try it in the preview, then approve it or ask for changes.</p>
                    {shown.built!.notes.length > 0 && <ul className="bullets">{shown.built!.notes.map((n, i) => <li key={i}>{n}</li>)}</ul>}
                    {editing ? (
                      <>
                        <p>Click an element in the phone to change it. Nothing is final until you save.</p>
                        <div className="project-actions">
                          <button type="button" className="btn primary" disabled={saving} onClick={() => void saveEdits()}>
                            Save changes
                          </button>
                          <button type="button" className="btn" disabled={saving} onClick={stopEditing}>Discard</button>
                        </div>
                        {draft.find((n) => n.id === pickedId) && (
                          <ElementEditor
                            key={pickedId}
                            node={draft.find((n) => n.id === pickedId)!}
                            screens={screens.filter((s) => s.built).map((s) => s.slug)}
                            canRemove={!draft.some((n) => n.parent === pickedId)}
                            onChange={(props) => changeNode(pickedId, props)}
                            onRemove={() => removeNode(pickedId)}
                          />
                        )}
                      </>
                    ) : (
                      <button type="button" className="btn" onClick={() => setDraft(shown.built!.document.nodes)}>
                        Edit by clicking
                      </button>
                    )}
                    {!editing && <Review
                      key={`${shown.slug}-${shown.built!.version}`}
                      busy={busy}
                      approve="Approve build, send to QA"
                      onApprove={approve.build}
                      placeholder="e.g. make the main button red"
                      onChange={(feedback) => (shown.main ? build(p, feedback) : buildExtra(p, shown as studio.ProjectScreen, feedback))}
                    />}
                    {!editing && (
                      <ScreensPanel
                        key={shown.slug}
                        project={p}
                        shown={shown}
                        busy={busy}
                        onAdd={addScreen}
                        onLink={addLink}
                        onRemove={removeScreen}
                      />
                    )}
                    {!editing && <button type="button" className="btn ghost" onClick={() => (shown.main ? build(p) : buildExtra(p, shown as studio.ProjectScreen))}>Rebuild from scratch</button>}
                  </>
                )}
                {!p.built && !busy && (
                  <button type="button" className="btn primary" onClick={() => build(p)}>Build the screen</button>
                )}
              </>
            )}

            {p.stage === 'test' && (
              <>
                {p.report && !busy && (
                  <TestReport
                    project={p}
                    onFix={() => build(p, studio.failures(p.report!).slice(0, 2000))}
                    onRetest={() => test(p)}
                    onApprove={approve.test}
                  />
                )}
                {!p.report && !busy && (
                  <button type="button" className="btn primary" onClick={() => test(p)}>Run the tests</button>
                )}
              </>
            )}

            {p.stage === 'release' && p.built && p.screenId && (
              <Release
                key={p.id}
                project={p}
                onError={setError}
                onPublished={(publishedSlug) => setProject((current) => ({ ...current, publishedSlug }))}
                onAssigned={(slot) => setProject((current) => ({ ...current, slot }))}
              />
            )}
          </section>

          {preview && (
            <figure className="device">
              {p.built && ['build', 'test', 'release'].includes(p.stage) && screens.length > 1 && (
                <div className="screen-tabs" role="tablist" aria-label="Screens">
                  {screens.map((s) => (
                    <button
                      key={s.slug}
                      type="button"
                      role="tab"
                      aria-selected={s.slug === shown.slug}
                      className={`chip ${s.slug === shown.slug ? 'on' : ''}`}
                      onClick={() => { stopEditing(); setViewing(s.slug) }}
                    >
                      {s.slug}
                    </button>
                  ))}
                </div>
              )}
              <div className={`phone ${p.stage === 'design' ? 'wire' : ''}`}>
                <div className="island" aria-hidden="true" />
                <div className="screen">
                  <Screen nodes={preview.nodes} onAction={onAction} data={data} picked={pickedId} onPick={editing ? setPickedId : undefined} />
                </div>
                {message && <p className="toast" role="status">{message}</p>}
              </div>
              <figcaption>{preview.caption}</figcaption>
            </figure>
          )}
        </main>
        {showApi && (
          <ApiDrawer
            project={p}
            data={data}
            busy={busy}
            onSave={saveApi}
            onRemap={remapApi}
            onClose={() => setShowApi(false)}
          />
        )}
      </div>
    </div>
  )
}

function isApproved(p: Project, stage: Stage): boolean {
  switch (stage) {
    case 'brief': return p.started
    case 'questions': return !!p.prd
    case 'requirements': return !!p.approved.prd
    case 'design': return !!p.approved.design
    case 'build': return !!p.approved.build
    case 'test': return !!p.approved.test
    case 'release': return false
  }
}

function Brief({ project, busy, onChange, onStart, onError }: {
  project: Project
  busy: boolean
  onChange: (p: Project) => void
  onStart: () => void
  onError: (message: string) => void
}) {
  const { prompt, apiUrl, image, started } = project

  function submit(event: FormEvent) {
    event.preventDefault()
    if (started && !window.confirm('Start again from this idea? The later stages are cleared.')) return
    onStart()
  }

  return (
    <form className="stack" onSubmit={submit}>
      <p className="muted">Say what you want to build. The product manager asks about the rest.</p>
      <textarea
        aria-label="Your idea"
        placeholder="e.g. a checkout screen for a food delivery app"
        value={prompt}
        onChange={(e) => onChange({ ...project, prompt: e.target.value })}
        maxLength={4000}
        rows={4}
      />
      <div className="chips">
        {EXAMPLES.map((example) => (
          <button type="button" key={example} className="chip" onClick={() => onChange({ ...project, prompt: example })}>
            {example}
          </button>
        ))}
      </div>
      <label className={`drop ${image ? 'filled' : ''}`}>
        <span>{image ? 'Screenshot attached. Click to replace' : '＋ Add a screenshot or mockup'}</span>
        <small>PNG or JPEG, up to 5 MB</small>
        <input
          type="file"
          accept="image/png,image/jpeg"
          onChange={(e) => {
            const file = e.target.files?.[0]
            if (!file) return
            readImage(file)
              .then((read) => onChange({ ...project, image: read }))
              .catch((err: Error) => onError(err.message))
          }}
        />
      </label>
      {image && <img className="thumb" src={image.preview} alt="Uploaded reference" />}
      <input
        className="text-input"
        type="url"
        aria-label="API address"
        placeholder="API to bind (optional): https://…"
        value={apiUrl}
        onChange={(e) => onChange({ ...project, apiUrl: e.target.value })}
      />
      <button className="btn primary" disabled={busy || (!prompt.trim() && !image)}>
        Send to Product manager
      </button>
    </form>
  )
}

function Questions({ project, busy, onAnswer, onWrite }: {
  project: Project
  busy: boolean
  onAnswer: (answers: Answer[], skip: boolean) => void
  onWrite: () => void
}) {
  const [values, setValues] = useState<string[]>([])
  const { questions, answers, understood, prd } = project

  function send(skip: boolean) {
    onAnswer(questions.map((q, i) => ({
      question: q.question.slice(0, 500),
      answer: values[i]?.trim() || 'No preference, you decide',
    })), skip)
  }

  const set = (i: number, value: string) => setValues((all) => {
    const next = [...all]
    next[i] = value
    return next
  })

  return (
    <div className="stack">
      {understood && <p>{understood}</p>}
      {answers.length > 0 && (
        <dl className="answered">
          {answers.map((a, i) => (
            <div key={i}><dt>{a.question}</dt><dd>{a.answer}</dd></div>
          ))}
        </dl>
      )}
      {questions.length > 0 && (
        <form className="stack" onSubmit={(e) => { e.preventDefault(); send(false) }}>
          {questions.map((q, i) => (
            <fieldset key={i}>
              <legend>{q.question}</legend>
              <div className="chips">
                {q.options.map((option) => (
                  <button
                    type="button"
                    key={option}
                    className={`chip ${values[i] === option ? 'picked' : ''}`}
                    aria-pressed={values[i] === option}
                    onClick={() => set(i, option)}
                  >
                    {option}
                  </button>
                ))}
              </div>
              <input
                className="text-input"
                aria-label={`Your answer: ${q.question}`}
                placeholder="Or write your own answer"
                value={values[i] ?? ''}
                onChange={(e) => set(i, e.target.value)}
                maxLength={1000}
              />
            </fieldset>
          ))}
          <button className="btn primary" disabled={busy}>Send answers</button>
          <button type="button" className="btn ghost" disabled={busy} onClick={() => send(true)}>
            Stop asking, write the requirements
          </button>
        </form>
      )}
      {questions.length === 0 && !busy && !prd && (
        <button type="button" className="btn primary" onClick={onWrite}>Write the requirements</button>
      )}
      {prd && <p className="muted">Done. The requirements are on the next screen.</p>}
    </div>
  )
}

function Requirements({ project, busy, onEdit, onRevise, onApprove }: {
  project: Project
  busy: boolean
  onEdit: (texts: string[]) => void
  onRevise: (feedback: string) => void
  onApprove: () => void
}) {
  const prd = project.prd!
  const original = prd.requirements.map((r) => r.text)
  const [texts, setTexts] = useState(original)
  const changed = texts.join('\n') !== original.join('\n')

  return (
    <div className="stack">
      <h3>{prd.title}</h3>
      <p>{prd.summary}</p>
      <ol className="requirements">
        {texts.map((text, i) => (
          <li key={i}>
            <b>R{i + 1}</b>
            <textarea
              aria-label={`Requirement ${i + 1}`}
              value={text}
              rows={2}
              maxLength={500}
              disabled={busy}
              onChange={(e) => setTexts(texts.map((t, j) => (j === i ? e.target.value : t)))}
            />
            <button
              type="button"
              className="btn small"
              aria-label={`Remove requirement ${i + 1}`}
              disabled={busy || texts.length === 1}
              onClick={() => setTexts(texts.filter((_, j) => j !== i))}
            >
              ✕
            </button>
          </li>
        ))}
      </ol>
      <button type="button" className="btn small" disabled={busy || texts.length >= 10} onClick={() => setTexts([...texts, ''])}>
        ＋ Add requirement
      </button>
      {prd.outOfScope.length > 0 && (
        <>
          <b>Not included</b>
          <ul className="bullets">{prd.outOfScope.map((item, i) => <li key={i}>{item}</li>)}</ul>
        </>
      )}
      {changed ? (
        <div className="gate">
          <button type="button" className="btn primary" disabled={busy || !texts.some((t) => t.trim())} onClick={() => onEdit(texts)}>
            Save my edits
          </button>
          <button type="button" className="btn ghost" onClick={() => setTexts(original)}>Discard</button>
        </div>
      ) : (
        <Review
          busy={busy}
          approve="Approve requirements, send to Designer"
          onApprove={onApprove}
          placeholder="e.g. also let the user choose a delivery time"
          onChange={onRevise}
        />
      )}
    </div>
  )
}

/** The approval gate: accept the work, or say what is wrong with it. */
function Review({ busy, approve, onApprove, placeholder, onChange }: {
  busy: boolean
  approve: string
  onApprove: () => void
  placeholder: string
  onChange: (feedback: string) => void
}) {
  const [feedback, setFeedback] = useState('')
  return (
    <div className="gate">
      <button type="button" className="btn primary" disabled={busy} onClick={onApprove}>✓ {approve}</button>
      <form onSubmit={(e) => { e.preventDefault(); onChange(feedback.trim()) }}>
        <textarea
          aria-label="What should change"
          placeholder={placeholder}
          value={feedback}
          onChange={(e) => setFeedback(e.target.value)}
          maxLength={2000}
          rows={2}
        />
        <button className="btn ghost" disabled={busy || !feedback.trim()}>Request changes</button>
      </form>
    </div>
  )
}

function TestReport({ project, onFix, onRetest, onApprove }: {
  project: Project
  onFix: () => void
  onRetest: () => void
  onApprove: () => void
}) {
  const report = project.report!
  const total = report.checks.length + report.automatic.length
  const failed = [...report.checks, ...report.automatic].filter((c) => !c.passed).length

  return (
    <div className="stack">
      <p className={`verdict ${report.approved ? 'pass' : 'fail'}`}>
        {report.approved ? `All ${total} checks passed` : `${failed} of ${total} checks failed`}
      </p>
      <p>{report.summary}</p>
      <b>Requirements, reviewed by QA</b>
      <ul className="checks">
        {report.checks.map((c) => (
          <li key={c.id} className={c.passed ? 'pass' : 'fail'}>
            <i aria-label={c.passed ? 'Passed' : 'Failed'}>{c.passed ? '✓' : '✗'}</i>
            <div>
              <b>{c.id}</b> {c.requirement}
              <p className="muted">{[c.how, c.finding].filter(Boolean).join(' → ')}</p>
            </div>
          </li>
        ))}
      </ul>
      <b>Automatic checks, run by code</b>
      <ul className="checks">
        {report.automatic.map((a) => (
          <li key={a.name} className={a.passed ? 'pass' : 'fail'}>
            <i aria-label={a.passed ? 'Passed' : 'Failed'}>{a.passed ? '✓' : '✗'}</i>
            <div>{a.name}<p className="muted">{a.detail}</p></div>
          </li>
        ))}
      </ul>
      <p className="muted">QA reads the screen definition; it does not click through it. Try the preview yourself too.</p>
      <div className="gate">
        {report.approved ? (
          <button type="button" className="btn primary" onClick={onApprove}>✓ Approve for release</button>
        ) : (
          <>
            <button type="button" className="btn primary" onClick={onFix}>Send failures back to Developer</button>
            <button type="button" className="btn ghost" onClick={onApprove}>Release anyway</button>
          </>
        )}
        <button type="button" className="btn ghost" onClick={onRetest}>Test again</button>
      </div>
    </div>
  )
}

function Release({ project, onError, onPublished, onAssigned }: {
  project: Project
  onError: (message: string) => void
  onPublished: (slug: string) => void
  onAssigned: (slot: string) => void
}) {
  const built = project.built!
  const [slug, setSlug] = useState('')
  const [live, setLive] = useState<api.Published | null>(null)
  const [copied, setCopied] = useState(false)
  const [slot, setSlot] = useState(project.slot ?? '')
  const screens = studio.appScreens(project)
  const many = screens.length > 1
  const broken = studio.brokenLinks(project)
  const [livePages, setLivePages] = useState<string[]>([])

  /** Every screen goes live under its own name, so buttons can open each other. */
  async function publishAll(event: FormEvent) {
    event.preventDefault()
    onError('')
    const done: string[] = []
    try {
      for (const s of screens) {
        await api.publish(s.screenId!, s.built!.version, s.slug)
        done.push(s.slug)
      }
      onPublished(screens[0].slug)
    } catch (e) {
      onError(`${(e as Error).message}${done.length ? ` (Already live: ${done.join(', ')}.)` : ''}`)
    }
    setLivePages(done)
  }

  async function assign(event: FormEvent) {
    event.preventDefault()
    onError('')
    try {
      onAssigned((await api.assignSlot(slot, project.publishedSlug!)).name)
    } catch (e) {
      onError((e as Error).message)
    }
  }

  async function publish(event: FormEvent) {
    event.preventDefault()
    onError('')
    try {
      const published = await api.publish(project.screenId!, built.version, slug)
      setLive(published)
      onPublished(published.slug)
    } catch (e) {
      onError((e as Error).message)
    }
  }

  return (
    <div className="stack">
      <p>
        You approved version {built.version}.
        {!project.report?.approved && ' Some QA checks were still failing.'}
      </p>
      {many ? (
        <form className="stack" onSubmit={(e) => void publishAll(e)}>
          <p className="muted">
            Each screen goes live under its own name: {screens.map((x) => `${x.slug} (version ${x.built!.version})`).join(', ')}.
          </p>
          {broken.length > 0 && (
            <p className="alert" role="alert">
              {broken.map((b) => `A button on ${b.from} opens "${b.to}", which does not exist.`).join(' ')} Fix this before publishing.
            </p>
          )}
          <button className="btn primary" disabled={broken.length > 0}>Publish all {screens.length} screens</button>
          {livePages.length > 0 && (
            <p>
              Live at <a href={`/?view=${screens[0].slug}`} target="_blank" rel="noreferrer">/?view={screens[0].slug}</a>.
              A mobile app gets any screen as DivKit at /api/delivery/screens/{'{name}'}.
            </p>
          )}
        </form>
      ) : (
      <form className="stack" onSubmit={(e) => void publish(e)}>
        <input
          className="text-input"
          aria-label="Public name"
          placeholder="public-name, e.g. checkout"
          value={slug}
          onChange={(e) => setSlug(e.target.value.toLowerCase())}
          maxLength={60}
        />
        <button className="btn primary" disabled={!slug}>Publish version {built.version}</button>
      </form>
      )}
      {live && (
        <p>Live at <a href={`/?view=${live.slug}`} target="_blank" rel="noreferrer">/?view={live.slug}</a></p>
      )}
      {project.publishedSlug && (
        <form className="stack" onSubmit={(e) => void assign(e)}>
          <p className="muted">
            Choose the place in your mobile app that shows it. The app gets it as DivKit JSON.
          </p>
          <input
            className="text-input"
            aria-label="App slot"
            placeholder="app slot, e.g. home"
            value={slot}
            onChange={(e) => setSlot(e.target.value.toLowerCase())}
            maxLength={60}
          />
          <button className="btn ghost" disabled={!slot}>Put it in this slot</button>
          {project.slot && (
            <p>
              Delivered at <a href={`/api/delivery/${project.slot}`} target="_blank" rel="noreferrer">
                /api/delivery/{project.slot}
              </a>
            </p>
          )}
        </form>
      )}
      <button
        type="button"
        className="btn ghost"
        onClick={() => {
          void navigator.clipboard.writeText(JSON.stringify(built.document, null, 2)).then(() => setCopied(true))
        }}
      >
        {copied ? 'Copied' : 'Copy screen JSON'}
      </button>
    </div>
  )
}
