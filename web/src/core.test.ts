import { expect, test } from 'vitest'
import { fill } from './bind'
import { childrenByParent } from './Renderer'
import { createSseParser } from './sse'
import * as studio from './flow'
import { latestStep, moodOf } from './team'

test('parses events split across chunks', () => {
  const seen: string[] = []
  const feed = createSseParser((event, data) => seen.push(`${event}=${data}`))
  for (const char of 'event:node\ndata:{"id":"a"}\n\nevent:done\ndata: {}\n\n') feed(char)
  expect(seen).toEqual(['node={"id":"a"}', 'done={}'])
})

test('groups the flat list by parent', () => {
  const tree = childrenByParent([
    { id: 'root', parent: '', type: 'column', props: {} },
    { id: 'a', parent: 'root', type: 'text', props: {} },
    { id: 'b', parent: 'root', type: 'text', props: {} },
  ])
  expect(tree.get('root')?.map((n) => n.id)).toEqual(['a', 'b'])
})

test('fills bindings from data and ignores inherited properties', () => {
  const scope = { data: { results: [{ name: 'Ada' }] }, item: { name: 'Lin' } }
  expect(fill('Hi {{data.results.0.name}} and {{item.name}}{{data.missing}}', scope)).toBe('Hi Ada and Lin')
  expect(fill('{{data.constructor.name}}', scope)).toBe('')
})

test('a teammate follows their most recent step', () => {
  const steps = [
    { agent: 'QA', status: 'done' as const, summary: 'first', notes: [] },
    { agent: 'QA', status: 'working' as const, summary: 'again', notes: [] },
  ]
  expect(moodOf(steps, 'QA')).toBe('working')
  expect(latestStep(steps, 'QA')?.summary).toBe('again')
  expect(moodOf(steps, 'Designer')).toBe('waiting')
})

const prd = { summary: 's', title: 't', requirements: [{ id: 'R1', text: 'a' }], outOfScope: [] }

test('a stage opens only after the one before it is approved', () => {
  let p = studio.withPrd({ ...studio.emptyProject(), started: true }, prd)
  expect(studio.canOpen(p, 'requirements')).toBe(true)
  expect(studio.canOpen(p, 'design')).toBe(false)
  p = { ...p, approved: { prd: true } }
  expect(studio.canOpen(p, 'design')).toBe(true)
  expect(studio.canOpen(p, 'build')).toBe(false)
})

test('changing an earlier stage cancels the later work', () => {
  const finished = {
    ...studio.emptyProject(), prd, built: { version: 1, document: { schemaVersion: 1, nodes: [] }, notes: [] },
    approved: { prd: true, design: true, build: true, test: true },
  }
  const changed = studio.withPrd(finished, prd)
  expect(changed.built).toBeUndefined()
  expect(studio.canOpen(changed, 'design')).toBe(false)
  expect(studio.canOpen(changed, 'release')).toBe(false)
})

test('a design becomes a wireframe the renderer can draw', () => {
  const nodes = studio.wireframe({
    summary: '',
    sections: [{ title: 'Pay', purpose: '', layout: 'card', elements: [{ type: 'button', label: 'Pay now' }] }],
  })
  const tree = childrenByParent(nodes)
  expect(tree.get('s0-body')?.[0].props.label).toBe('Pay now')
  expect(nodes.find((n) => n.id === 's0-body')?.type).toBe('card')
})

test('lists the fields filled from the data API', () => {
    const found = studio.bindings([
      { id: 'list', parent: '', type: 'column', props: { repeat: 'data.videos' } },
      { id: 'title', parent: 'list', type: 'text', props: { value: '{{item.title}}', variant: 'body' } },
      { id: 'go', parent: 'list', type: 'button', props: { label: 'Watch', action: { type: 'showMessage', value: '{{item.name}}' } } },
    ])
    expect(found.map((b) => `${b.field}=${b.value}`)).toEqual([
      'repeat=data.videos', 'value={{item.title}}', 'action.value={{item.name}}',
    ])
})

test('changes the API address and bindings without touching the original screen', () => {
  const document = {
    schemaVersion: 1,
    nodes: [{ id: 'go', parent: '', type: 'button', props: { label: '{{data.a}}', action: { type: 'showMessage', value: '{{data.a}}' } } }],
  }
  const edits = studio.bindings(document.nodes).map((b) => ({ ...b, value: '{{data.b}}' }))
  const next = studio.withApi(document, 'https://example.com/x', edits)
  expect(next.dataUrl).toBe('https://example.com/x')
  expect(next.nodes[0].props).toEqual({ label: '{{data.b}}', action: { type: 'showMessage', value: '{{data.b}}' } })
  expect(document.nodes[0].props.label).toBe('{{data.a}}')
})

test('a copy of a project gets its own screen and publishes nothing', () => {
  const original = {
    ...studio.emptyProject(), prompt: 'shop', screenId: 'old', publishedSlug: 'shop', slot: 'home',
    built: { version: 3, notes: [], document: { schemaVersion: 1, nodes: [] } },
  }
  const copy = studio.copyOf(original, { id: 'new', version: 1 })
  expect(copy.id).not.toBe(original.id)
  expect(copy.name).toBe('shop (copy)')
  expect([copy.screenId, copy.built?.version, copy.publishedSlug, copy.slot]).toEqual(['new', 1, undefined, undefined])
  expect(original.slot).toBe('home')
})

const doc = (...links: string[]) => ({
  schemaVersion: 1,
  nodes: [
    { id: 'root', parent: '', type: 'column', props: {} as Record<string, any> },
    ...links.map((to, i) => ({
      id: `b${i}`, parent: 'root', type: 'button', props: { label: 'Go', action: { type: 'navigate', value: to } },
    })),
  ],
})

const twoScreens = () => ({
  ...studio.emptyProject(), mainSlug: 'home', screenId: 'a',
  built: { version: 1, notes: [], document: doc('watch') },
  screens: [{ slug: 'watch', title: 'Watch', goal: 'player', screenId: 'b', built: { version: 1, notes: [], document: doc('home', 'gone') } }],
})

test('public names are made from words and never repeat', () => {
  expect(studio.slugify('  Watch Page! ')).toBe('watch-page')
  expect(studio.freeSlug('Watch', ['home'])).toBe('watch')
  expect(studio.freeSlug('Watch', ['watch', 'watch-2'])).toBe('watch-3')
  expect(studio.freeSlug('???', [])).toBe('screen')
})

test('links between screens are checked and can be renamed', () => {
  const p = twoScreens()
  expect(studio.appScreens(p).map((s) => s.slug)).toEqual(['home', 'watch'])
  expect(studio.brokenLinks(p)).toEqual([{ from: 'watch', to: 'gone' }])
  expect(studio.linksTo(p, 'watch')).toBe(1)
  expect(studio.linksTo(p, 'home')).toBe(1)
  const renamed = studio.renameLinks(p.built.document, { watch: 'watch-copy' })
  expect(renamed.nodes[1].props.action.value).toBe('watch-copy')
  expect(p.built.document.nodes[1].props.action.value).toBe('watch')
})

test('changing any screen needs QA and approval again', () => {
  const p = { ...twoScreens(), stage: 'release' as const, approved: { prd: true, design: true, build: true, test: true } }
  const next = studio.withScreenBuilt(p, 'watch', { version: 2, notes: [], document: doc() })
  expect(next.screens![0].built.version).toBe(2)
  expect(next.built!.version).toBe(1)
  expect([next.stage, next.approved.build]).toEqual(['build', undefined])
  expect(studio.withoutScreen(p, 'watch').screens).toEqual([])
})
