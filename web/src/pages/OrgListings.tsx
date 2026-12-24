import { useState } from 'react'
import { api } from '../api'
import { ACCESS, FACILITY_TYPES, labels, list, rupees } from '../directory'
import { Action, Field, Form, List, pretty, Problem, Row, Select, useLoad } from '../ui'
import { Checks } from '../ui-checks'

/** Public listing, services and doctor requests for an organization's branches. */
export default function OrgListings({ orgId }: { orgId: string }) {
  const base = `/organizations/${orgId}`
  const branches = useLoad<Row[]>(`${base}/branches`)
  const facilities = useLoad<Row[]>(`${base}/facilities`)
  const [branch, setBranch] = useState('')
  const [n, setN] = useState(0)
  if (branches.error || facilities.error) return <Problem error={branches.error ?? facilities.error} />
  if (!branches.data || !facilities.data) return <p role="status">Loading…</p>
  const branchId = branch || branches.data[0]?.id
  const f = facilities.data.find(x => x.branchId === branchId)
  return (
    <div className="card">
      <h2>Public listing</h2>
      <Select label="Branch" value={branchId} onChange={e => setBranch(e.target.value)} options={branches.data.map(b => [b.id, b.name] as [string, string])} />
      {f && <p>Status: <strong>{pretty(f.status)}</strong>{f.statusReason && ` · ${f.statusReason}`}</p>}
      <div key={branchId}>
        <Form submit="Save listing" done="Saved." onSubmit={async (v, form) => {
          const d = new FormData(form)
          await api('PUT', `${base}/facilities`, { ...v, branchId, lat: Number(v.lat), lng: Number(v.lng), hasEmergency: 'hasEmergency' in v,
            accessibility: d.getAll('accessibility'), insurers: v.insurers.split(',').map(s => s.trim()).filter(Boolean) })
          facilities.reload()
        }}>
          <p className="muted">Changing the name, type or location needs verification again.</p>
          <Field label="Public name" name="name" defaultValue={f?.name} required />
          <Select label="Type" name="type" options={FACILITY_TYPES} defaultValue={f?.type} />
          <Field label="Address" name="address" defaultValue={f?.address} required />
          <Field label="City" name="city" defaultValue={f?.city} required />
          <Field label="Latitude" name="lat" type="number" step="any" defaultValue={f?.lat} required />
          <Field label="Longitude" name="lng" type="number" step="any" defaultValue={f?.lng} required />
          <Field label="Phone" name="phone" type="tel" defaultValue={f?.phone} required />
          <Field label="Opening hours" name="openingHours" defaultValue={f?.openingHours ?? ''} />
          <label className="check"><input type="checkbox" name="hasEmergency" defaultChecked={f?.hasEmergency} />We run an emergency department now (saving confirms this)</label>
          <Checks legend="Accessibility" name="accessibility" options={ACCESS} selected={list(f?.accessibility)} />
          <Field label="Insurers accepted (comma separated)" name="insurers" defaultValue={f?.insurers ?? ''} />
        </Form>
      </div>
      {f && <div key={f.id}>
        <h2>Services</h2>
        <List path={`${base}/facilities/${f.id}/services`} empty="No services yet." refreshKey={n}>{(s, again) =>
          <div className="row"><div>{s.name} · {rupees(s.feeMinor)}</div>
            <Action danger label="Remove" run={async () => { await api('DELETE', `${base}/facilities/${f.id}/services/${s.id}`); again() }} /></div>}
        </List>
        <Form submit="Add service" onSubmit={async (v, form) => { await api('POST', `${base}/facilities/${f.id}/services`, { name: v.name, fee: v.fee ? Number(v.fee) : null }); form.reset(); setN(n + 1) }}>
          <Field label="Service" name="name" required />
          <Field label="Fee (₹)" name="fee" type="number" min={0} />
        </Form>
      </div>}
      <h2>Doctor requests</h2>
      <List path={`${base}/affiliations`} empty="No requests.">{(a, again) => {
        const set = (status: string) => async () => { await api('POST', `${base}/affiliations/${a.id}`, { status }); again() }
        return (
          <div className="row">
            <div>{a.doctor} → {a.facility} <span className="tag">{pretty(a.status)}</span>
              <div className="muted">Registration {a.registrationNumber} ({pretty(a.doctorStatus)}) · {rupees(a.feeMinor)} · {labels(a.modes)}</div></div>
            <div>{a.status === 'REQUESTED' ? <><Action label="Accept" run={set('ACTIVE')} /><Action danger label="Decline" run={set('DECLINED')} /></> : <Action danger label="End" confirm="Remove this doctor?" run={set('ENDED')} />}</div>
          </div>)
      }}</List>
    </div>
  )
}
