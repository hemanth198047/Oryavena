import { useState } from 'react'
import { api } from '../api'
import OrgListings from './OrgListings'
import { Action, Field, Form, List, pretty, Row, Select, useLoad } from '../ui'

const TYPES = ['CLINIC', 'HOSPITAL', 'PHARMACY', 'LABORATORY', 'AMBULANCE', 'HOMECARE', 'THERAPY', 'CORPORATE']
const ROLES = ['DOCTOR', 'NURSE', 'THERAPIST', 'CARE_WORKER', 'RECEPTIONIST', 'PHARMACIST', 'LAB_TECHNICIAN', 'DIAGNOSTIC_SIGNATORY', 'BILLING', 'AMBULANCE_DISPATCHER', 'AMBULANCE_CREW', 'BRANCH_ADMIN', 'ORG_ADMIN']

function Manage({ org }: { org: Row }) {
  const [n, setN] = useState(0)
  const [token, setToken] = useState('')
  const branches = useLoad<Row[]>(`/organizations/${org.id}/branches`)
  return (
    <div className="card">
      <h2>{org.name}</h2>
      {org.status !== 'ACTIVE' && <p className="error">This organization is {org.status.toLowerCase()}. Staff and branch changes open after platform approval.</p>}
      <h2>Members</h2>
      <List path={`/organizations/${org.id}/members`} empty="No members visible." refreshKey={n}>{(m, again) =>
        <div className="row">
          <div>{m.displayName}<div className="muted">{pretty(m.role)}</div></div>
          <Action danger label="Remove" confirm={`Remove ${m.displayName}?`} run={async () => { await api('DELETE', `/organizations/${org.id}/members/${m.id}`); again() }} />
        </div>}
      </List>
      <h2>Invite a colleague</h2>
      <Form submit="Create invitation" onSubmit={async v => {
        const r = await api<{ token: string }>('POST', `/organizations/${org.id}/invitations`, { ...v, branchId: v.branchId || null })
        setToken(r.token); setN(n + 1)
      }}>
        <Field label="Their email or mobile" name="contact" required />
        <Select label="Role" name="role" options={ROLES} />
        <Select label="Branch" name="branchId" options={[['', 'All branches'], ...(branches.data ?? []).map(b => [b.id, b.name] as [string, string])]} />
      </Form>
      {token && <p className="success">Share this code with them privately. It works once, for 7 days:<br /><code>{token}</code></p>}
      <h2>Add a branch</h2>
      <Form submit="Add branch" done="Branch added." onSubmit={async (v, f) => { await api('POST', `/organizations/${org.id}/branches`, v); f.reset(); branches.reload() }}>
        <Field label="Branch name" name="name" required />
        <Field label="City" name="city" required />
        <Field label="Address" name="address" />
      </Form>
    </div>
  )
}

export default function Organizations() {
  const [n, setN] = useState(0)
  const [selected, setSelected] = useState<Row>()
  return (
    <>
      <h1>Organizations</h1>
      <div className="card">
        <List path="/organizations" empty="You do not belong to an organization yet." refreshKey={n}>{o =>
          <div className="row">
            <div>{o.name} <span className="tag">{pretty(o.status)}</span><div className="muted">{pretty(o.type)} · {o.roles.split(',').map(pretty).join(', ')}</div></div>
            {o.roles.includes('ADMIN') && <button className="quiet" onClick={() => setSelected(o)}>Manage</button>}
          </div>}
        </List>
      </div>
      {selected && <Manage org={selected} key={selected.id} />}
      {selected?.roles.split(',').includes('ORG_ADMIN') && <OrgListings orgId={selected.id} key={`l-${selected.id}`} />}
      <div className="card">
        <h2>Register a provider organization</h2>
        <Form submit="Register" done="Submitted for platform approval." onSubmit={async (v, f) => { await api('POST', '/organizations', v); f.reset(); setN(n + 1) }}>
          <Field label="Name" name="name" required maxLength={160} />
          <Select label="Type" name="type" options={TYPES} />
          <Field label="City" name="city" required />
        </Form>
      </div>
      <div className="card">
        <h2>Accept an invitation</h2>
        <Form submit="Accept" done="You have joined." onSubmit={async (v, f) => { await api('POST', '/invitations/accept', v); f.reset(); setN(n + 1) }}>
          <Field label="Invitation code" name="token" required />
        </Form>
      </div>
    </>
  )
}
