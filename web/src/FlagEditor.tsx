import { useState } from 'react'
import { api, ApiError, OPERATORS, type Flag, type Operator, type Rule } from './api.ts'
import Audience from './Audience.tsx'

/** Values are edited as text so that typing a comma does not reformat the field. */
interface DraftRule { attribute: string; operator: Operator; values: string; percent: number }
interface Draft { enabled: boolean; percent: number; rules: DraftRule[]; version: number }

const toDraft = (flag: Flag): Draft => ({
  enabled: flag.enabled,
  percent: flag.rollout / 100,
  version: flag.version,
  rules: flag.rules.map((r) => ({ attribute: r.attribute, operator: r.operator, values: r.values.join(', '), percent: r.rollout / 100 })),
})

const toRule = (rule: DraftRule): Rule => ({
  attribute: rule.attribute.trim(),
  operator: rule.operator,
  values: rule.values.split(',').map((v) => v.trim()).filter(Boolean),
  rollout: Math.round(rule.percent * 100),
})

interface Props {
  environment: string
  flag: Flag
  canWrite: boolean
  isAdmin: boolean
  onChange: () => Promise<void>
}

export default function FlagEditor({ environment, flag, canWrite, isAdmin, onChange }: Props) {
  // Null while nothing has been edited, so that changes made elsewhere keep showing up.
  const [edited, setEdited] = useState<Draft | null>(null)
  const [error, setError] = useState('')
  const [conflict, setConflict] = useState(false)
  const draft = edited ?? toDraft(flag)

  const change = (patch: Partial<Draft>) => setEdited({ ...draft, ...patch })
  const changeRule = (index: number, patch: Partial<DraftRule>) =>
    change({ rules: draft.rules.map((r, i) => (i === index ? { ...r, ...patch } : r)) })

  function discard() {
    setEdited(null)
    setError('')
    setConflict(false)
  }

  async function save() {
    try {
      await api(`/environments/${environment}/flags/${flag.key}`, 'PUT', {
        enabled: draft.enabled,
        rollout: Math.round(draft.percent * 100),
        rules: draft.rules.map(toRule),
        version: draft.version,
      })
      await onChange()
      discard()
    } catch (e) {
      setError((e as Error).message)
      setConflict(e instanceof ApiError && e.status === 409)
      await onChange()
    }
  }

  async function remove() {
    if (!window.confirm(`Delete ${flag.key} from every environment?`)) return
    try {
      await api(`/flags/${flag.key}`, 'DELETE')
      await onChange()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <section className="card">
      <div className="title">
        <div>
          <h2>{flag.key}</h2>
          <p className="muted">{flag.description}</p>
        </div>
        <label className="switch">
          <input type="checkbox" checked={draft.enabled} disabled={!canWrite} onChange={(e) => change({ enabled: e.target.checked })} />
          {draft.enabled ? 'On' : 'Off'}
        </label>
      </div>

      <label className="rollout">
        <span>Rollout</span>
        <input type="range" min={0} max={100} value={draft.percent} disabled={!canWrite} onChange={(e) => change({ percent: Number(e.target.value) })} />
        <output>{draft.percent}%</output>
      </label>

      <Audience flagKey={flag.key} saved={flag.enabled ? flag.rollout : 0} draft={draft.enabled ? Math.round(draft.percent * 100) : 0} />

      <h3>Targeting rules</h3>
      <p className="muted">The first rule that matches decides the rollout for that user.</p>
      {draft.rules.map((rule, i) => (
        <div className="rule" key={i}>
          <input aria-label={`Attribute of rule ${i + 1}`} placeholder="attribute" value={rule.attribute} disabled={!canWrite} onChange={(e) => changeRule(i, { attribute: e.target.value })} />
          <select aria-label={`Operator of rule ${i + 1}`} value={rule.operator} disabled={!canWrite} onChange={(e) => changeRule(i, { operator: e.target.value as Operator })}>
            {OPERATORS.map((op) => <option key={op} value={op}>{op.toLowerCase().replace('_', ' ')}</option>)}
          </select>
          <input aria-label={`Values of rule ${i + 1}`} placeholder="values, comma separated" value={rule.values} disabled={!canWrite} onChange={(e) => changeRule(i, { values: e.target.value })} />
          <input aria-label={`Percentage of rule ${i + 1}`} type="number" min={0} max={100} value={rule.percent} disabled={!canWrite} onChange={(e) => changeRule(i, { percent: Number(e.target.value) })} />
          <span>%</span>
          {canWrite && <button onClick={() => change({ rules: draft.rules.filter((_, j) => j !== i) })}>Remove</button>}
        </div>
      ))}
      {canWrite && (
        <button onClick={() => change({ rules: [...draft.rules, { attribute: '', operator: 'IN', values: '', percent: 100 }] })}>Add rule</button>
      )}

      {error && <p className="error" role="alert">{error}</p>}
      <div className="actions">
        {canWrite && <button className="primary" onClick={save} disabled={!edited || conflict}>Save</button>}
        {edited && <button onClick={discard}>{conflict ? 'Reload' : 'Discard'}</button>}
        {isAdmin && <button className="danger" onClick={remove}>Delete flag</button>}
      </div>
    </section>
  )
}
