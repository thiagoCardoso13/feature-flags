import type { AuditEntry } from './api.ts'

export function describe(entry: AuditEntry): string {
  if (!entry.before || !entry.after) return entry.action
  const changes = []
  if (entry.before.enabled !== entry.after.enabled) changes.push(entry.after.enabled ? 'switched on' : 'switched off')
  if (entry.before.rollout !== entry.after.rollout) changes.push(`rollout ${entry.before.rollout / 100}% → ${entry.after.rollout / 100}%`)
  if (JSON.stringify(entry.before.rules) !== JSON.stringify(entry.after.rules)) changes.push('rules changed')
  return changes.join(', ') || 'saved without changes'
}

export default function History({ entries }: { entries: AuditEntry[] }) {
  return (
    <section className="card">
      <h3>History</h3>
      {entries.length === 0 && <p className="muted">No changes yet.</p>}
      <ul className="history">
        {entries.slice(0, 10).map((e) => (
          <li key={e.id}>
            <time dateTime={e.at}>{new Date(e.at).toLocaleTimeString()}</time>
            <b>{e.flagKey}</b>
            <span>{describe(e)}</span>
            <span className="muted">{e.actor}</span>
          </li>
        ))}
      </ul>
    </section>
  )
}
