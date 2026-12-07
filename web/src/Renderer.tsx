import { type CSSProperties, Fragment, type ReactNode } from 'react'
import { fill, lookup, type Scope } from './bind'
import type { UiNode } from './types'

export type Action = { type: string; value: string }

const space: Record<string, number> = { none: 0, sm: 8, md: 12, lg: 20 }
const flex: Record<string, string> = {
  start: 'flex-start', center: 'center', end: 'flex-end', stretch: 'stretch', between: 'space-between',
}

/** Builds the tree from the flat list. Parents always precede children, so partial lists render. */
export function childrenByParent(nodes: UiNode[]) {
  const map = new Map<string, UiNode[]>()
  for (const node of nodes) {
    const list = map.get(node.parent)
    if (list) list.push(node)
    else map.set(node.parent, [node])
  }
  return map
}

/** With onPick, a click selects the element instead of acting, so the screen can be edited by hand. */
export function Screen({ nodes, onAction, data, picked, onPick }: {
  nodes: UiNode[]
  onAction: (a: Action) => void
  data?: unknown
  picked?: string
  onPick?: (id: string) => void
}) {
  const tree = childrenByParent(nodes)

  const render = (node: UiNode, scope: Scope): ReactNode => {
    // Fill {{bindings}} in every string prop before drawing.
    const p: Record<string, any> = Object.fromEntries(
      Object.entries(node.props).map(([k, v]) => [k, typeof v === 'string' ? fill(v, scope) : v]),
    )
    const children = () => {
      const list = tree.get(node.id)
      const repeat = node.props.repeat
      if (!repeat) return list?.map((child) => render(child, scope))
      const items = lookup(repeat, scope)
      if (!Array.isArray(items)) return null
      return items.slice(0, 20).map((item, i) => (
        <Fragment key={i}>{list?.map((child) => render(child, { ...scope, item }))}</Fragment>
      ))
    }
    const mark = { 'data-node': node.id, 'data-picked': picked === node.id ? '' : undefined }
    const box: CSSProperties = { gap: space[p.gap], padding: space[p.padding] }

    switch (node.type) {
      case 'column':
        return <div key={node.id} {...mark} className="ui-column" style={{ ...box, alignItems: flex[p.align] }}>{children()}</div>
      case 'row':
        return (
          <div key={node.id} {...mark} className="ui-row" style={{ ...box, alignItems: flex[p.align], justifyContent: flex[p.justify] }}>
            {children()}
          </div>
        )
      case 'card':
        return <div key={node.id} {...mark} className={`ui-card bg-${p.background}`} style={box}>{children()}</div>
      case 'text':
        return (
          <p key={node.id} {...mark} className={`ui-text v-${p.variant} c-${p.color} w-${p.weight}`} style={{ textAlign: p.align }}>
            {p.value}
          </p>
        )
      case 'image':
        return p.url.startsWith('https://') ? (
          <img key={node.id} {...mark} className={`ui-image s-${p.size}`} src={p.url} alt={p.alt} referrerPolicy="no-referrer" />
        ) : (
          <div key={node.id} {...mark} className={`ui-image placeholder s-${p.size}`}>{p.alt || 'image'}</div>
        )
      case 'button':
        return (
          <button key={node.id} {...mark} type="button" className={`ui-button b-${p.variant}`} onClick={() => onAction({ type: p.action.type, value: fill(p.action.value, scope) })}>
            {p.label}
          </button>
        )
      case 'textInput':
        return (
          <label key={node.id} {...mark} className="ui-field">
            {p.label && <span>{p.label}</span>}
            <input name={p.name} type={p.inputType} placeholder={p.placeholder} />
          </label>
        )
      case 'checkbox':
        return (
          <label key={node.id} {...mark} className="ui-check">
            <input type="checkbox" name={p.name} /> {p.label}
          </label>
        )
      default:
        // Newer server, older client: show a placeholder instead of crashing.
        return <div key={node.id} {...mark} className="ui-unknown">Unsupported component: {node.type}</div>
    }
  }

  const rendered = tree.get('')?.map((node) => render(node, { data }))
  if (!onPick) return <>{rendered}</>
  return (
    <div
      className="ui-editing"
      onClickCapture={(e) => {
        const id = (e.target as HTMLElement).closest('[data-node]')?.getAttribute('data-node')
        e.preventDefault()
        e.stopPropagation()
        if (id) onPick(id)
      }}
    >
      {rendered}
    </div>
  )
}
