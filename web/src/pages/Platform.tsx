import ReviewModeration from './ReviewModeration'
import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Action, Field, Form, List, pretty } from '../ui'
import Verification from './Verification'
import { VehicleChecks } from './Dispatch'
import { CareWorkerChecks } from './CareWork'

export default function Platform() {
  const { me } = useAuth()
  const [q, setQ] = useState('')
  const [n, setN] = useState(0)
  if (!me?.platformAdmin) return <p>This area is for platform administrators.</p>
  if (!me.mfaSession) return <p className="error">Turn on two-step sign-in under Settings to use platform administration.</p>
  return (
    <>
      <h1>Platform administration</h1>
      <div className="card">
        <h2>Organizations</h2>
        <List path="/platform/organizations" empty="No organizations.">{(o, again) => {
          const set = (status: string) => async () => {
            const reason = window.prompt('Reason (recorded)')
            if (!reason) return
            await api('PUT', `/platform/organizations/${o.id}/status`, { status, reason }); again()
          }
          return (
            <div className="row">
              <div>{o.name} <span className="tag">{pretty(o.status)}</span><div className="muted">{pretty(o.type)} {o.statusReason && `· ${o.statusReason}`}</div></div>
              <div>
                {o.status !== 'ACTIVE' && o.status !== 'CLOSED' && <Action label="Approve" run={set('ACTIVE')} />}
                {o.status === 'ACTIVE' && <Action danger label="Suspend" run={set('SUSPENDED')} />}
              </div>
            </div>)
        }}</List>
      </div>
      <Verification />
      <VehicleChecks />
      <CareWorkerChecks />
      <ReviewModeration />
      <div className="card">
        <h2>Users</h2>
        <Form submit="Search" onSubmit={async v => setQ(v.q)}><Field label="Name, email or mobile" name="q" /></Form>
        <List path={`/platform/users?q=${encodeURIComponent(q)}`} empty="No users found.">{(u, again) =>
          <div className="row">
            <div>{u.displayName} <span className="tag">{pretty(u.status)}</span><div className="muted">{u.email ?? u.phone}</div></div>
            {u.id !== me.id && u.status !== 'PENDING' &&
              <Action danger={u.status === 'ACTIVE'} label={u.status === 'ACTIVE' ? 'Suspend' : 'Reinstate'} confirm="Change this account's status?"
                run={async () => { await api('PUT', `/platform/users/${u.id}/status`, { status: u.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE' }); again() }} />}
          </div>}
        </List>
      </div>
      <div className="card">
        <h2>Feature flags</h2>
        <List path="/platform/feature-flags" empty="No flags yet." refreshKey={n}>{(f, again) =>
          <div className="row">
            <div><code>{f.key}</code> <span className="tag">{f.enabled ? 'On' : 'Off'}</span><div className="muted">{f.description}</div></div>
            <Action label={f.enabled ? 'Turn off' : 'Turn on'} run={async () => { await api('PUT', `/platform/feature-flags/${f.key}`, { enabled: !f.enabled }); again() }} />
          </div>}
        </List>
        <Form submit="Add flag (off)" onSubmit={async (v, form) => { await api('PUT', `/platform/feature-flags/${v.key}`, { enabled: false, description: v.description }); form.reset(); setN(n + 1) }}>
          <Field label="Key" name="key" pattern="[a-z0-9.\-]{2,60}" required />
          <Field label="Description" name="description" />
        </Form>
      </div>
    </>
  )
}
