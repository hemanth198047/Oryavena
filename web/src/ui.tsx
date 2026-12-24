import { FormEvent, ReactNode, useCallback, useEffect, useState } from 'react'
import { api, ApiError } from './api'

export type Row = Record<string, any>

export function Problem({ error }: { error: unknown }) {
  if (!error) return null
  const e = error as ApiError
  return <div className="error" role="alert"><strong>{e.message}</strong>{e.nextAction && <div>{e.nextAction}</div>}</div>
}

/** Loading, empty, error and retry states for every list in one place. */
export function useLoad<T>(path: string) {
  const [data, setData] = useState<T>()
  const [error, setError] = useState<unknown>()
  const reload = useCallback(() => {
    setError(undefined)
    api<T>('GET', path).then(setData, setError)
  }, [path])
  useEffect(() => { setData(undefined); reload() }, [reload])
  return { data, error, reload }
}

export function List({ path, empty, children, refreshKey }: {
  path: string; empty: string; refreshKey?: number; children: (row: Row, reload: () => void) => ReactNode
}) {
  const { data, error, reload } = useLoad<Row[]>(path)
  useEffect(() => { if (refreshKey) reload() }, [refreshKey, reload])
  if (error) return <><Problem error={error} /><button className="quiet" onClick={reload}>Try again</button></>
  if (!data) return <p className="muted" role="status">Loading…</p>
  if (data.length === 0) return <p className="muted">{empty}</p>
  return <ul className="list">{data.map((r, i) => <li key={r.id ?? r.key ?? i}>{children(r, reload)}</li>)}</ul>
}

/** Submits named fields as an object; disables while busy and shows the outcome. */
export function Form({ submit, onSubmit, children, done }: {
  submit: string; onSubmit: (v: Record<string, string>, form: HTMLFormElement) => Promise<unknown>; children: ReactNode; done?: string
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>()
  const [ok, setOk] = useState(false)
  async function handle(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const form = e.currentTarget
    setBusy(true); setError(undefined); setOk(false)
    try {
      await onSubmit(Object.fromEntries(new FormData(form)) as Record<string, string>, form)
      setOk(true)
    } catch (err) { setError(err) } finally { setBusy(false) }
  }
  return (
    <form onSubmit={handle}>
      {children}
      <Problem error={error} />
      {ok && done && <div className="success" role="status">{done}</div>}
      <button disabled={busy}>{busy ? 'Please wait…' : submit}</button>
    </form>
  )
}

export function Action({ label, run, confirm, danger }: { label: string; run: () => Promise<unknown>; confirm?: string; danger?: boolean }) {
  const [error, setError] = useState<unknown>()
  const [busy, setBusy] = useState(false)
  return (
    <span>
      <button className={danger ? 'danger' : 'quiet'} disabled={busy} onClick={async () => {
        if (confirm && !window.confirm(confirm)) return
        setBusy(true); setError(undefined)
        try { await run() } catch (e) { setError(e) } finally { setBusy(false) }
      }}>{label}</button>
      <Problem error={error} />
    </span>
  )
}

export function Field({ label, ...props }: { label: string } & React.InputHTMLAttributes<HTMLInputElement>) {
  return <label>{label}<input {...props} /></label>
}

export function Select({ label, options, ...props }: { label: string; options: (string | [string, string])[] } & React.SelectHTMLAttributes<HTMLSelectElement>) {
  return (
    <label>{label}
      <select {...props}>{options.map(o => {
        const [value, text] = Array.isArray(o) ? o : [o, pretty(o)]
        return <option key={value} value={value}>{text}</option>
      })}</select>
    </label>
  )
}

export const pretty = (s: string) => s.charAt(0) + s.slice(1).toLowerCase().replace(/_/g, ' ')
export const when = (s?: string) => (s ? new Date(s).toLocaleString('en-IN', { dateStyle: 'medium', timeStyle: 'short' }) : '')
export const day = (s?: string) => (s ? new Date(s).toLocaleDateString('en-IN', { dateStyle: 'medium' }) : '')
