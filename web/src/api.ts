export const OPERATORS = ['IN', 'NOT_IN', 'STARTS_WITH', 'ENDS_WITH', 'CONTAINS'] as const
export type Operator = (typeof OPERATORS)[number]

export interface Rule { attribute: string; operator: Operator; values: string[]; rollout: number }
export interface Flag { key: string; description: string; enabled: boolean; rollout: number; rules: Rule[]; version: number }
export interface Info { publicDemo: boolean; admin: boolean }
export interface Evaluation { value: boolean; reason: 'OFF' | 'RULE' | 'DEFAULT'; rule: number | null; bucket: number | null }
export interface AuditEntry {
  id: number
  at: string
  actor: string
  action: string
  flagKey: string
  before: { enabled: boolean; rollout: number; rules: Rule[] } | null
  after: { enabled: boolean; rollout: number; rules: Rule[] } | null
}

export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

export const token = {
  get: () => sessionStorage.getItem('adminToken') ?? '',
  set: (value: string) => sessionStorage.setItem('adminToken', value),
}

export async function api<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  if (token.get()) headers.Authorization = `Bearer ${token.get()}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const response = await fetch(`/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  const text = await response.text()
  if (!response.ok) {
    let detail = `request failed (${response.status})`
    try {
      detail = JSON.parse(text).detail ?? detail
    } catch {
      // not a problem document, keep the default message
    }
    throw new ApiError(response.status, detail)
  }
  return (text ? JSON.parse(text) : undefined) as T
}
