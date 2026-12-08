import { createSseParser } from './sse'
import type { Answer, Design, Prd, Question, Report, Requirement, Saved, UiDocument, UiNode, Version } from './types'

export interface ApiCall {
  id: number
  method: string
  path: string
  status?: number
  ms?: number
}

let calls: ApiCall[] = []
let nextId = 0
const listeners = new Set<() => void>()
const record = (next: ApiCall[]) => {
  calls = next.slice(0, 50)
  listeners.forEach((l) => l())
}

/** The recent requests to the backend, newest first, so the user can see which APIs the app uses. */
export const apiLog = {
  get: () => calls,
  subscribe: (listener: () => void) => {
    listeners.add(listener)
    return () => { listeners.delete(listener) }
  },
}

/** status 0 means the server could not be reached. For streams, the time is until the stream opened. */
async function call(path: string, init?: RequestInit): Promise<Response> {
  const entry: ApiCall = { id: ++nextId, method: init?.method ?? 'GET', path }
  const began = performance.now()
  const finish = (status: number) => record(calls.map((c) =>
    c.id === entry.id ? { ...entry, status, ms: Math.round(performance.now() - began) } : c))
  record([entry, ...calls])
  try {
    const response = await fetch(path, init)
    finish(response.status)
    return response
  } catch (e) {
    finish(0)
    throw e
  }
}

async function json<T>(response: Response): Promise<T> {
  const body = await response.json().catch(() => null)
  if (!response.ok) throw new Error(body?.message ?? body?.error ?? `Request failed (${response.status})`)
  return body as T
}

const post = (url: string, body: string) =>
  call(url, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body })

export const getInfo = () => call('/api/info').then(json<{ generator: string; demo?: boolean }>)

export const createScreen = (name: string) =>
  post('/api/screens', JSON.stringify({ name })).then(json<{ id: string }>)

export const getScreens = () => call('/api/screens').then(json<{ id: string; name: string }[]>)

export const getVersions = (id: string) => call(`/api/screens/${id}/versions`).then(json<Version[]>)

export const importJson = (id: string, text: string) => post(`/api/screens/${id}/import`, text).then(json<Saved>)

export interface GenerateBody {
  prompt: string
  base: UiDocument | null
  imageBase64?: string
  imageType?: string
  apiUrl?: string
}

type Stream = { node: (n: UiNode) => void; reset: () => void }

export const generate = (id: string, body: GenerateBody, on: Stream) =>
  streamScreen(`/api/screens/${id}/generations`, body, on)

export interface StageInput {
  prompt: string
  imageBase64?: string
  imageType?: string
  apiUrl?: string
  answers: Answer[]
  round: number
  requirements?: Requirement[]
  design?: Design
  feedback?: string
  document?: UiDocument
  /** With screens: what this one screen is for, and the others, so that buttons can lead to them. */
  screenGoal?: string
  screens?: { slug: string; title: string }[]
}

const stage = <T>(name: string, body: StageInput) =>
  post(`/api/workflow/${name}`, JSON.stringify(body)).then(json<T>)

export const clarify = (body: StageInput) => stage<{ summary: string; questions: Question[] }>('clarify', body)
export const writeRequirements = (body: StageInput) => stage<Prd>('requirements', body)
export const writeDesign = (body: StageInput) => stage<Design>('design', body)
export const runTests = (body: StageInput) => stage<Report>('test', body)

export const build = (id: string, body: StageInput, on: Stream) => streamScreen(`/api/screens/${id}/build`, body, on)

async function streamScreen(url: string, body: unknown, on: Stream): Promise<Saved> {
  const response = await post(url, JSON.stringify(body))
  if (!response.ok || !response.body) return json<Saved>(response)

  let saved: Saved | undefined
  let failure: string | undefined
  const feed = createSseParser((event, data) => {
    const value = JSON.parse(data)
    if (event === 'node') on.node(value)
    else if (event === 'reset') on.reset()
    else if (event === 'done') saved = value
    else if (event === 'error') failure = value.message
  })
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    feed(value)
  }
  if (failure) throw new Error(failure)
  if (!saved) throw new Error('The connection closed before the screen was finished')
  return saved
}

export interface Published {
  slug: string
  version: number
  document: UiDocument
}

export const publish = (id: string, version: number, slug: string) =>
  post(`/api/screens/${id}/publish`, JSON.stringify({ version, slug })).then(json<Published>)

/** Puts a published screen into a place in the app. GET /api/delivery/{slot} then returns it as DivKit. */
export const assignSlot = (slot: string, slug: string) =>
  call(`/api/slots/${encodeURIComponent(slot)}`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ slug }),
  }).then(json<{ name: string; slug: string; version: number }>)

export interface ProjectSummary {
  id: string
  name: string
  stage: string
  updatedAt: string
}

export const listProjects = () => call('/api/projects').then(json<ProjectSummary[]>)

export const getProject = (id: string) =>
  call(`/api/projects/${id}`).then(json<{ name: string; state: Record<string, unknown> }>)

/** Plain fetch: this runs on every change and would bury the other calls in the API panel. */
export async function saveProject(id: string, name: string, state: object): Promise<void> {
  const response = await fetch(`/api/projects/${id}`, {
    method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name, state }),
  })
  if (!response.ok) await json(response)
}

export async function deleteProject(id: string): Promise<void> {
  const response = await call(`/api/projects/${id}`, { method: 'DELETE' })
  if (!response.ok) await json(response)
}

export const getPublished = (slug: string) =>
  call(`/api/published/${encodeURIComponent(slug)}`).then(json<Published>)

export const previewData = (url: string) => post('/api/data/preview', JSON.stringify({ url })).then(json<unknown>)

export const getPublishedData = (slug: string) =>
  call(`/api/published/${encodeURIComponent(slug)}/data`).then(json<unknown>)
