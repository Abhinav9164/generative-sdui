import type { AgentStep } from './types'

/** Names match the roles the server sends. */
export const CREW = [
  { role: 'Product manager', short: 'PM', name: 'Milo', desk: 130, color: '#f59e0b', skin: '#86efac' },
  { role: 'Designer', short: 'Design', name: 'Nova', desk: 590, color: '#ec4899', skin: '#c4b5fd' },
  { role: 'Developer', short: 'Dev', name: 'Pixel', desk: 740, color: '#38bdf8', skin: '#5eead4' },
  { role: 'QA', short: 'QA', name: 'Sage', desk: 890, color: '#a3e635', skin: '#93c5fd' },
] as const

export type Member = (typeof CREW)[number]
export type Mood = 'waiting' | 'working' | 'done'

/** The most recent step for a role; the developer and QA can have more than one. */
export const latestStep = (steps: AgentStep[], role: string) => steps.filter((s) => s.agent === role).at(-1)

export const moodOf = (steps: AgentStep[], role: string): Mood => latestStep(steps, role)?.status ?? 'waiting'

export const shorten = (text: string, max: number) =>
  text.length > max ? `${text.slice(0, max - 1).trimEnd()}…` : text
