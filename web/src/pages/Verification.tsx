import { useState } from 'react'
import { api, download } from '../api'
import { Action, day, List, pretty, Row } from '../ui'

async function decide(path: string, decision: string, askExpiry: boolean) {
  const reason = window.prompt('Reason or evidence checked (recorded)')
  if (!reason) return false
  const validUntil = askExpiry && decision === 'VERIFIED' ? window.prompt('Registration valid until (YYYY-MM-DD), or leave empty') || null : null
  await api('POST', path, { decision, reason, validUntil })
  return true
}

function Buttons({ row, path, expiry, again }: { row: Row; path: string; expiry: boolean; again: () => void }) {
  const button = (label: string, decision: string, danger?: boolean) =>
    <Action label={label} danger={danger} run={async () => { if (await decide(path, decision, expiry)) again() }} />
  return (
    <div>
      {row.status !== 'VERIFIED' && button(row.status === 'SUSPENDED' ? 'Reinstate' : 'Verify', 'VERIFIED')}
      {row.status === 'SUBMITTED' && button('Reject', 'REJECTED', true)}
      {row.status === 'VERIFIED' && button('Suspend', 'SUSPENDED', true)}
    </div>
  )
}

function Documents({ id }: { id: string }) {
  const [open, setOpen] = useState(false)
  if (!open) return <button className="quiet" onClick={() => setOpen(true)}>Documents</button>
  return <List path={`/platform/practitioners/${id}/documents`} empty="No documents.">{d =>
    <Action label={`Download ${pretty(d.kind).toLowerCase()} proof`} run={() => download(`/platform/practitioners/${id}/documents/${d.id}`, `${d.kind}.${d.mime.split('/')[1]}`)} />}</List>
}

export default function Verification() {
  return (
    <>
      <div className="card">
        <h2>Professional verification</h2>
        <List path="/platform/practitioners" empty="Nothing waiting or expiring.">{(p, again) => <>
          <div className="row">
            <div>{p.name} <span className="tag">{pretty(p.status)}</span>
              <div className="muted">{p.registrationCouncil} {p.registrationNumber} · {p.qualifications} · {p.specialties}{p.validUntil && ` · expires ${day(p.validUntil)}`}</div></div>
            <Buttons row={p} path={`/platform/practitioners/${p.id}/decision`} expiry again={again} />
          </div>
          <Documents id={p.id} />
        </>}</List>
      </div>
      <div className="card">
        <h2>Facility listings</h2>
        <List path="/platform/facilities" empty="No facilities.">{(f, again) =>
          <div className="row">
            <div>{f.name} <span className="tag">{pretty(f.status)}</span><div className="muted">{f.organization} · {pretty(f.type)} · {f.address}, {f.city} · {f.phone}</div></div>
            <Buttons row={f} path={`/platform/facilities/${f.id}/decision`} expiry={false} again={again} />
          </div>}
        </List>
      </div>
      <div className="card">
        <h2>Listing reports</h2>
        <List path="/platform/listing-reports" empty="No open reports.">{(r, again) => {
          const close = (status: string) => async () => {
            const resolution = window.prompt('What was checked or done?')
            if (resolution) { await api('POST', `/platform/listing-reports/${r.id}`, { status, resolution }); again() }
          }
          return <div className="row"><div>{r.provider}<div className="muted">{r.reason}</div></div>
            <div><Action label="Resolved" run={close('RESOLVED')} /><Action label="Dismiss" run={close('DISMISSED')} /></div></div>
        }}</List>
      </div>
    </>
  )
}
