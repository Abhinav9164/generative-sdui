export type Scope = { data?: unknown; item?: unknown }

/** Follows a dotted path such as data.results.0.name. Only own properties are read. */
export function lookup(path: string, scope: Scope): unknown {
  let value: unknown = scope
  for (const key of path.split('.')) {
    if (value === null || typeof value !== 'object' || !Object.hasOwn(value, key)) return undefined
    value = (value as Record<string, unknown>)[key]
  }
  return value
}

/** Replaces {{path}} with the value as plain text. Missing values become empty. */
export function fill(template: string, scope: Scope): string {
  return template.replace(/\{\{([A-Za-z0-9_.-]+)\}\}/g, (_, path: string) => {
    const value = lookup(path, scope)
    return value === null || value === undefined || typeof value === 'object' ? '' : String(value)
  })
}
