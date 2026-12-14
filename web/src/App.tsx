import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { api, token, type AuditEntry, type Flag, type Info } from './api.ts'
import FlagEditor from './FlagEditor.tsx'
import History from './History.tsx'
import Playground from './Playground.tsx'

const ENVIRONMENTS = ['sandbox', 'production']
const REFRESH_MS = 5000

export default function App() {
  const [info, setInfo] = useState<Info>()
  const [environment, setEnvironment] = useState('sandbox')
  const [flags, setFlags] = useState<Flag[]>([])
  const [audit, setAudit] = useState<AuditEntry[]>([])
  const [selected, setSelected] = useState<string>()
  const [error, setError] = useState('')
  const [adminToken, setAdminToken] = useState(token.get())

  const load = useCallback(async () => {
    try {
      const current = await api<Info>('/info')
      setInfo(current)
      if (!current.publicDemo && !current.admin) {
        setFlags([])
        setAudit([])
        setError('')
        return
      }
      const [list, log] = await Promise.all([
        api<Flag[]>(`/environments/${environment}/flags`),
        api<AuditEntry[]>(`/environments/${environment}/audit`),
      ])
      setFlags(list)
      setAudit(log)
      setError('')
    } catch (e) {
      setError((e as Error).message)
    }
  }, [environment])

  useEffect(() => {
    void load()
    const timer = setInterval(() => void load(), REFRESH_MS)
    return () => clearInterval(timer)
  }, [load])

  const flag = flags.find((f) => f.key === selected) ?? flags[0]
  const canWrite = !!info && (info.admin || (info.publicDemo && environment === 'sandbox'))

  function switchTo(next: string) {
    setFlags([])
    setAudit([])
    setEnvironment(next)
  }

  async function signIn(event: FormEvent) {
    event.preventDefault()
    token.set(adminToken)
    await load()
  }

  async function createFlag(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    try {
      await api('/flags', 'POST', { key: data.get('key'), description: data.get('description') })
      setSelected(String(data.get('key')))
      form.reset()
      await load()
    } catch (e) {
      setError((e as Error).message)
    }
  }

  return (
    <>
      <header>
        <h1>Feature flags</h1>
        <nav>
          {ENVIRONMENTS.map((name) => (
            <button key={name} className={name === environment ? 'tab active' : 'tab'} onClick={() => switchTo(name)}>
              {name}
            </button>
          ))}
        </nav>
        <form onSubmit={signIn} className="token">
          <input type="password" aria-label="Admin token" placeholder="Admin token" value={adminToken} onChange={(e) => setAdminToken(e.target.value)} />
          <button type="submit">Use</button>
        </form>
      </header>

      {info?.publicDemo && !info.admin && (
        <p className="banner">
          Public demo: change anything in <b>sandbox</b>, it resets every hour. <b>production</b> is read-only.
        </p>
      )}
      {info && !info.publicDemo && !info.admin && <p className="banner">Enter the admin token to see the flags.</p>}
      {error && <p className="error" role="alert">{error}</p>}

      <main>
        <aside>
          <ul>
            {flags.map((f) => (
              <li key={f.key}>
                <button className={f.key === flag?.key ? 'flag active' : 'flag'} onClick={() => setSelected(f.key)}>
                  <span className={f.enabled ? 'dot on' : 'dot'} />
                  <span className="name">{f.key}</span>
                  <span className="share">{f.enabled ? `${f.rollout / 100}%` : 'off'}</span>
                </button>
              </li>
            ))}
          </ul>
          {info?.admin && (
            <form onSubmit={createFlag} className="card new-flag">
              <h3>New flag</h3>
              <input name="key" aria-label="Key" placeholder="key-like-this" required />
              <input name="description" aria-label="Description" placeholder="What it controls" required />
              <button type="submit">Create</button>
            </form>
          )}
        </aside>

        {flag && (
          <div className="content">
            <FlagEditor key={`${environment}/${flag.key}`} environment={environment} flag={flag} canWrite={canWrite} isAdmin={!!info?.admin} onChange={load} />
            <Playground key={`try/${environment}/${flag.key}`} environment={environment} flag={flag} />
            <History entries={audit} />
          </div>
        )}
      </main>
    </>
  )
}
