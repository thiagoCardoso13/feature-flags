import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import App from './App.tsx'
import { describe as describeEntry } from './History.tsx'
import { parseAttributes } from './Playground.tsx'

const flag = { key: 'new-checkout', description: 'Checkout', enabled: true, rollout: 2500, rules: [], version: 3 }
let info = { publicDemo: true, admin: false }
let saveStatus = 200
let calls: { method: string; url: string; body?: string }[] = []

beforeEach(() => {
  info = { publicDemo: true, admin: false }
  saveStatus = 200
  calls = []
  vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
    calls.push({ method: init.method!, url, body: init.body as string })
    const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status })
    if (url === '/api/info') return json(info)
    if (url.includes('/buckets')) return json([100, 3000, 6000, 9000])
    if (url.endsWith('/flags') && init.method === 'GET') return json([flag])
    if (url.endsWith('/audit')) return json([])
    if (url.endsWith('/evaluate')) return json({ value: true, reason: 'DEFAULT', rule: null, bucket: 120 })
    return saveStatus === 200 ? json(flag) : json({ detail: 'the flag is now at version 4' }, saveStatus)
  })
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  sessionStorage.clear()
})

test('shows who a new rollout would reach and saves it with the version read', async () => {
  const user = userEvent.setup()
  render(<App />)
  expect(await screen.findByText('new-checkout', { selector: 'h2' })).toBeTruthy()
  expect(await screen.findByRole('img', { name: '1 of 4 sample users get the feature' })).toBeTruthy()

  const slider = screen.getByRole('slider')
  fireEvent.change(slider, { target: { value: '70' } })
  expect(screen.getByRole('img', { name: '3 of 4 sample users get the feature' })).toBeTruthy()
  expect(screen.getByText('+2 on save')).toBeTruthy()

  await user.click(screen.getByRole('button', { name: 'Save' }))
  const put = calls.find((c) => c.method === 'PUT')!
  expect(put.url).toBe('/api/environments/sandbox/flags/new-checkout')
  expect(JSON.parse(put.body!)).toEqual({ enabled: true, rollout: 7000, rules: [], version: 3 })
})

test('a conflicting edit is explained and has to be reloaded', async () => {
  saveStatus = 409
  const user = userEvent.setup()
  render(<App />)
  await user.click(await screen.findByRole('checkbox'))
  await user.click(screen.getByRole('button', { name: 'Save' }))
  expect((await screen.findByRole('alert')).textContent).toContain('version 4')
  await user.click(screen.getByRole('button', { name: 'Reload' }))
  expect(screen.queryByRole('alert')).toBeNull()
})

test('production is read-only for visitors', async () => {
  const user = userEvent.setup()
  render(<App />)
  await user.click(screen.getByRole('button', { name: 'production' }))
  expect((await screen.findByRole<HTMLInputElement>('checkbox')).disabled).toBe(true)
  expect(screen.queryByRole('button', { name: 'Save' })).toBeNull()
})

test('a private installation asks for the token before anything else', async () => {
  info = { publicDemo: false, admin: false }
  render(<App />)
  expect(await screen.findByText('Enter the admin token to see the flags.')).toBeTruthy()
  expect(calls.map((c) => c.url)).toEqual(['/api/info'])
})

test('tries a user', async () => {
  const user = userEvent.setup()
  render(<App />)
  await user.click(await screen.findByRole('button', { name: 'Evaluate' }))
  const answer = await screen.findByText(/because of/)
  expect(answer.textContent).toBe('Enabled because of the default rollout, user bucket 1.20')
})

test('reads attributes and describes changes', () => {
  expect(parseAttributes('country = ES, note=a=b, junk, =x')).toEqual({ country: 'ES', note: 'a=b' })
  const before = { enabled: false, rollout: 100, rules: [] }
  const entry = { id: 1, at: '', actor: 'a', action: 'updated', flagKey: 'f', before, after: { ...before, enabled: true, rollout: 500 } }
  expect(describeEntry(entry)).toBe('switched on, rollout 1% → 5%')
})
