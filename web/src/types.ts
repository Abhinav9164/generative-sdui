export interface UiNode {
  id: string
  parent: string
  type: string
  props: Record<string, any>
}

export interface UiDocument {
  schemaVersion: number
  nodes: UiNode[]
  dataUrl?: string
}

export interface Version {
  number: number
  document: UiDocument
  prompt: string
  sourceType: string
}

export interface Saved {
  version: Version
  unsupported: string[]
}

export interface AgentStep {
  agent: string
  status: 'working' | 'done'
  summary: string
  notes: string[]
}

export interface Question {
  question: string
  options: string[]
}

export interface Answer {
  question: string
  answer: string
}

export interface Requirement {
  id: string
  text: string
}

export interface Prd {
  summary: string
  title: string
  requirements: Requirement[]
  outOfScope: string[]
}

export interface Design {
  summary: string
  sections: {
    title: string
    purpose: string
    layout: 'stack' | 'row' | 'card'
    elements: { type: 'text' | 'image' | 'button' | 'textInput' | 'checkbox'; label: string }[]
  }[]
}

export interface Report {
  summary: string
  checks: { id: string; requirement: string; passed: boolean; how: string; finding: string }[]
  automatic: { name: string; passed: boolean; detail: string }[]
  approved: boolean
}
