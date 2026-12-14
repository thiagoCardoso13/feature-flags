import { useState, type FormEvent } from 'react'
import { api, type Evaluation, type Flag } from './api.ts'

/** "name=value" pairs separated by commas. */
export function parseAttributes(text: string): Record<string, string> {
  return Object.fromEntries(
    text.split(',')
      .map((pair) => pair.split('='))
      .filter((parts) => parts.length >= 2 && parts[0].trim())
      .map(([name, ...rest]) => [name.trim(), rest.join('=').trim()]),
  )
}

function explain(result: Evaluation) {
  if (result.reason === 'OFF') return 'the flag is off'
  const source = result.reason === 'RULE' ? `rule ${result.rule! + 1}` : 'the default rollout'
  return `${source}, user bucket ${(result.bucket! / 100).toFixed(2)}`
}

export default function Playground({ environment, flag }: { environment: string; flag: Flag }) {
  const [user, setUser] = useState('user-42')
  const [attributes, setAttributes] = useState('country=ES, email=ana@acme.test')
  const [result, setResult] = useState<Evaluation>()
  const [error, setError] = useState('')

  async function ask(event: FormEvent) {
    event.preventDefault()
    try {
      setResult(await api<Evaluation>(`/environments/${environment}/evaluate`, 'POST', { flag: flag.key, user, attributes: parseAttributes(attributes) }))
      setError('')
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <section className="card">
      <h3>Try a user</h3>
      <p className="muted">Uses the saved configuration and the same code as the SDK.</p>
      <form onSubmit={ask} className="try">
        <input aria-label="User key" value={user} onChange={(e) => setUser(e.target.value)} required />
        <input aria-label="Attributes" value={attributes} onChange={(e) => setAttributes(e.target.value)} />
        <button type="submit">Evaluate</button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {result && (
        <p className={result.value ? 'answer yes' : 'answer no'} role="status">
          <b>{result.value ? 'Enabled' : 'Disabled'}</b> because of {explain(result)}
        </p>
      )}
    </section>
  )
}
