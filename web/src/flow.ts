import type { Image } from './image'
import type { AgentStep, Answer, Design, Prd, Question, Report, UiDocument, UiNode } from './types'

export const STAGES = [
  { id: 'brief', label: 'Your idea', agent: 'You' },
  { id: 'questions', label: 'Questions', agent: 'Product manager' },
  { id: 'requirements', label: 'Requirements', agent: 'Product manager' },
  { id: 'design', label: 'Design', agent: 'Designer' },
  { id: 'build', label: 'Build', agent: 'Developer' },
  { id: 'test', label: 'Test', agent: 'QA' },
  { id: 'release', label: 'Release', agent: 'You' },
] as const

export type Stage = (typeof STAGES)[number]['id']

export interface Built {
  version: number
  document: UiDocument
  notes: string[]
}

export interface Project {
  id: string
  /** Set once the user renames it; until then the name follows the work. */
  name?: string
  stage: Stage
  prompt: string
  apiUrl: string
  image?: Image
  started: boolean
  understood: string
  questions: Question[]
  answers: Answer[]
  round: number
  prd?: Prd
  design?: Design
  screenId?: string
  built?: Built
  report?: Report
  publishedSlug?: string
  /** The place in the app this screen was put in. */
  slot?: string
  /** What the user has accepted. A stage opens only after the one before it is approved. */
  approved: { prd?: boolean; design?: boolean; build?: boolean; test?: boolean }
}

export const emptyProject = (): Project => ({
  id: crypto.randomUUID(), stage: 'brief', prompt: '', apiUrl: '', started: false, understood: '', questions: [], answers: [], round: 0,
  approved: {},
})

export function canOpen(p: Project, stage: Stage): boolean {
  switch (stage) {
    case 'brief': return true
    case 'questions': return p.started
    case 'requirements': return !!p.prd
    case 'design': return !!p.approved.prd
    case 'build': return !!p.approved.design
    case 'test': return !!p.approved.build
    case 'release': return !!p.approved.test
  }
}

// New output at one stage cancels everything that was based on the old one.
export const withPrd = (p: Project, prd: Prd): Project => ({
  ...p, prd, stage: 'requirements', questions: [], design: undefined, built: undefined, report: undefined, approved: {},
})

export const withDesign = (p: Project, design: Design): Project => ({
  ...p, design, stage: 'design', built: undefined, report: undefined, approved: { prd: true },
})

export const withBuilt = (p: Project, built: Built): Project => ({
  ...p, built, stage: 'build', report: undefined, approved: { prd: true, design: true },
})

export const withReport = (p: Project, report: Report): Project => ({
  ...p, report, stage: 'test', approved: { prd: true, design: true, build: true },
})

export const numbered = (texts: string[]) =>
  texts.map((t) => t.trim()).filter(Boolean).map((text, i) => ({ id: `R${i + 1}`, text }))

/** What QA rejected, phrased as work for the developer. */
export function failures(report: Report): string {
  return [
    ...report.checks.filter((c) => !c.passed).map((c) => `${c.id} ${c.requirement}: ${c.finding}`),
    ...report.automatic.filter((a) => !a.passed).map((a) => `${a.name}: ${a.detail}`),
  ].join('\n')
}

export interface Binding {
  node: string
  element: string
  field: string
  value: string
}

/** Which parts of the screen are filled from the data API. */
export function bindings(nodes: UiNode[]): Binding[] {
  const found: Binding[] = []
  const walk = (node: string, element: string, field: string, value: unknown) => {
    if (typeof value === 'string') {
      if (field === 'repeat' ? value : /\{\{\s*(data|item)\b/.test(value)) found.push({ node, element, field, value })
    } else if (value && typeof value === 'object') {
      for (const [key, child] of Object.entries(value)) walk(node, element, field ? `${field}.${key}` : key, child)
    }
  }
  for (const node of nodes) walk(node.id, `${node.type} #${node.id}`, '', node.props)
  return found
}

/** The same screen reading from another address, with some bindings rewritten. */
export function withApi(document: UiDocument, dataUrl: string, edits: Binding[]): UiDocument {
  const next = structuredClone(document)
  next.dataUrl = dataUrl || undefined
  for (const edit of edits) {
    const keys = edit.field.split('.')
    const last = keys.pop()!
    let target = next.nodes.find((n) => n.id === edit.node)?.props
    for (const key of keys) target = target?.[key]
    if (target) target[last] = edit.value
  }
  return next
}

export const projectName = (p: Project): string =>
  (p.name || p.prd?.title || p.prompt.trim() || 'Untitled').slice(0, 80)

/** A separate project with the same work. It has its own screen and nothing published. */
export function copyOf(p: Project, screen?: { id: string; version: number }): Project {
  return {
    ...p,
    id: crypto.randomUUID(),
    name: `${projectName(p)} (copy)`,
    screenId: screen?.id,
    built: p.built && screen ? { ...p.built, version: screen.version } : undefined,
    publishedSlug: undefined,
    slot: undefined,
  }
}

/** Draws a design as a rough screen, so it can be judged before anything is built. */
export function wireframe(design: Design): UiNode[] {
  const nodes: UiNode[] = []
  const add = (id: string, parent: string, type: string, props: Record<string, unknown>) =>
    nodes.push({ id, parent, type, props })
  add('root', '', 'column', { padding: 'md', gap: 'lg' })
  design.sections.forEach((section, i) => {
    const wrap = `s${i}`
    const body = `${wrap}-body`
    add(wrap, 'root', 'column', { gap: 'sm' })
    add(`${wrap}-title`, wrap, 'text', { value: section.title, variant: 'caption', color: 'muted' })
    const type = section.layout === 'stack' ? 'column' : section.layout
    add(body, wrap, type, { gap: 'sm', padding: section.layout === 'card' ? 'md' : 'none' })
    section.elements.forEach((element, j) => {
      const id = `${body}-${j}`
      const { label } = element
      const props = {
        text: { value: label, variant: 'body' },
        image: { url: '', alt: label, size: section.layout === 'row' ? 'md' : 'full' },
        button: { label, variant: 'primary', action: { type: 'none', value: '' } },
        textInput: { name: id, label, placeholder: '', inputType: 'text' },
        checkbox: { name: id, label },
      }[element.type]
      add(id, body, element.type, props ?? {})
    })
  })
  return nodes
}

/** The office shows what has actually happened, plus whoever is working now. */
export function officeSteps(p: Project, working: string | null): AgentStep[] {
  const steps: AgentStep[] = []
  const done = (agent: string, summary: string, notes: string[]) =>
    steps.push({ agent, status: 'done', summary, notes })
  if (p.prd) done('Product manager', p.prd.summary, p.prd.requirements.map((r) => `${r.id}. ${r.text}`))
  else if (p.questions.length) {
    done('Product manager', `I have ${p.questions.length} questions`, p.questions.map((q) => q.question))
  }
  if (p.design) done('Designer', p.design.summary, p.design.sections.map((s) => `${s.title}: ${s.purpose}`))
  if (p.built) done('Developer', `Built version ${p.built.version}`, p.built.notes)
  if (p.report) {
    done('QA', p.report.summary, p.report.checks.map((c) => `${c.passed ? '✓' : '✗'} ${c.id} ${c.requirement}`))
  }
  if (working) {
    // A rework replaces that agent's earlier result and puts them last, at the board.
    return [...steps.filter((s) => s.agent !== working),
      { agent: working, status: 'working', summary: 'Working on it', notes: [] }]
  }
  return steps
}

const KEY = 'sdui.studio'

export function load(): Project {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) ?? 'null')
    return saved ? { ...emptyProject(), ...saved } : emptyProject()
  } catch {
    return emptyProject()
  }
}

/** Kept in the browser so a reload does not lose work that cost money to produce. */
export function save(project: Project) {
  try {
    localStorage.setItem(KEY, JSON.stringify(project))
  } catch {
    // A large screenshot can exceed the storage quota; keep everything else.
    try {
      localStorage.setItem(KEY, JSON.stringify({ ...project, image: undefined }))
    } catch { /* storage unavailable */ }
  }
}
