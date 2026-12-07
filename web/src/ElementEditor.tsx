import type { UiNode } from './types'

type Field = { key: string; label: string; options?: string[]; long?: boolean }

const gap = ['none', 'sm', 'md', 'lg']

/** The properties a person may change by hand. Choices match the server's component catalogue. */
const FIELDS: Record<string, Field[]> = {
  column: [{ key: 'gap', label: 'Gap', options: gap }, { key: 'padding', label: 'Padding', options: gap },
    { key: 'align', label: 'Align', options: ['stretch', 'start', 'center', 'end'] }],
  row: [{ key: 'gap', label: 'Gap', options: gap },
    { key: 'align', label: 'Align', options: ['center', 'start', 'end', 'stretch'] },
    { key: 'justify', label: 'Justify', options: ['start', 'center', 'end', 'between'] }],
  card: [{ key: 'gap', label: 'Gap', options: gap }, { key: 'padding', label: 'Padding', options: gap },
    { key: 'background', label: 'Background', options: ['surface', 'muted', 'primary', 'danger', 'success'] }],
  text: [{ key: 'value', label: 'Text', long: true },
    { key: 'variant', label: 'Size', options: ['body', 'title', 'heading', 'caption'] },
    { key: 'color', label: 'Color', options: ['default', 'muted', 'primary', 'danger', 'success', 'inverse'] },
    { key: 'weight', label: 'Weight', options: ['regular', 'medium', 'bold'] },
    { key: 'align', label: 'Align', options: ['start', 'center', 'end'] }],
  image: [{ key: 'url', label: 'Image address (https)' }, { key: 'alt', label: 'Description' },
    { key: 'size', label: 'Size', options: ['sm', 'md', 'lg', 'full'] }],
  button: [{ key: 'label', label: 'Label' },
    { key: 'variant', label: 'Style', options: ['primary', 'secondary', 'outline', 'danger'] }],
  textInput: [{ key: 'label', label: 'Label' }, { key: 'placeholder', label: 'Placeholder' },
    { key: 'inputType', label: 'Kind', options: ['text', 'email', 'password', 'number'] }],
  checkbox: [{ key: 'label', label: 'Label' }],
}

const ACTIONS: Record<string, string> = {
  none: 'Does nothing', navigate: 'Opens a screen', openUrl: 'Opens a web address', showMessage: 'Shows a message', submit: 'Submits',
}

/** Edits one element of the screen. Changes show in the preview at once and are saved with "Save changes". */
export default function ElementEditor({ node, screens, canRemove, onChange, onRemove }: {
  node: UiNode
  /** Public names of the screens a button can open. */
  screens: string[]
  canRemove: boolean
  onChange: (props: Record<string, any>) => void
  onRemove: () => void
}) {
  const fields = FIELDS[node.type] ?? []
  const set = (key: string, value: string) => onChange({ ...node.props, [key]: value })

  return (
    <div className="card-panel element-editor">
      <h3>{node.type}</h3>
      {fields.length === 0 && <p className="muted">This kind of element has nothing to change here.</p>}
      {fields.map((f) => (
        <label key={f.key} className="stack">
          <span className="muted">{f.label}</span>
          {f.options ? (
            <select className="text-input" value={node.props[f.key] ?? ''} onChange={(e) => set(f.key, e.target.value)}>
              {!f.options.includes(node.props[f.key]) && <option value="">(not set)</option>}
              {f.options.map((o) => <option key={o}>{o}</option>)}
            </select>
          ) : f.long ? (
            <textarea rows={3} maxLength={2000} value={node.props[f.key] ?? ''} onChange={(e) => set(f.key, e.target.value)} />
          ) : (
            <input className="text-input" maxLength={2000} value={node.props[f.key] ?? ''} onChange={(e) => set(f.key, e.target.value)} />
          )}
        </label>
      ))}
      {node.type === 'button' && (
        <>
          <label className="stack">
            <span className="muted">When pressed</span>
            <select
              className="text-input"
              value={node.props.action?.type ?? 'none'}
              onChange={(e) => onChange({ ...node.props, action: { type: e.target.value, value: '' } })}
            >
              {Object.entries(ACTIONS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          {node.props.action?.type === 'navigate' && (
            <label className="stack">
              <span className="muted">Screen to open</span>
              <select
                className="text-input"
                value={node.props.action.value ?? ''}
                onChange={(e) => onChange({ ...node.props, action: { type: 'navigate', value: e.target.value } })}
              >
                {!screens.includes(node.props.action.value) && <option value="">Choose a screen</option>}
                {screens.map((s) => <option key={s}>{s}</option>)}
              </select>
            </label>
          )}
          {node.props.action && !['none', 'navigate'].includes(node.props.action.type) && (
            <label className="stack">
              <span className="muted">{node.props.action.type === 'openUrl' ? 'Address (https)' : 'Value'}</span>
              <input
                className="text-input"
                maxLength={2000}
                value={node.props.action.value ?? ''}
                onChange={(e) => onChange({ ...node.props, action: { ...node.props.action, value: e.target.value } })}
              />
            </label>
          )}
        </>
      )}
      {canRemove && <button type="button" className="btn small danger" onClick={onRemove}>Remove this element</button>}
    </div>
  )
}
