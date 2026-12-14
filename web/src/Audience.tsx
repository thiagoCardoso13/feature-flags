import { useEffect, useState } from 'react'
import { api } from './api.ts'

const USERS = 400

/** Who the default rollout reaches, over a fixed sample of users. Rules are not applied here. */
export default function Audience({ flagKey, saved, draft }: { flagKey: string; saved: number; draft: number }) {
  const [buckets, setBuckets] = useState<number[]>([])

  useEffect(() => {
    api<number[]>(`/flags/${flagKey}/buckets?count=${USERS}`).then(setBuckets, () => setBuckets([]))
  }, [flagKey])

  const state = (bucket: number) => {
    const before = bucket < saved
    const after = bucket < draft
    if (before && after) return 'on'
    if (after) return 'gaining'
    if (before) return 'losing'
    return 'off'
  }
  const states = buckets.map(state)
  const count = (name: string) => states.filter((s) => s === name).length

  return (
    <figure className="audience">
      <div className="grid" role="img" aria-label={`${count('on') + count('gaining')} of ${buckets.length} sample users get the feature`}>
        {states.map((s, i) => <span key={i} className={s} title={`user-${i + 1}`} />)}
      </div>
      <figcaption>
        <b>{count('on') + count('gaining')}</b> of {buckets.length} sample users
        {count('gaining') > 0 && <span className="gain"> +{count('gaining')} on save</span>}
        {count('losing') > 0 && <span className="loss"> −{count('losing')} on save</span>}
      </figcaption>
    </figure>
  )
}
