import { useState } from 'react'
import { api } from '../api'
import { labels, LANGUAGES, list, MODES, rupees, SYSTEMS } from '../directory'
import { Action, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'
import { Checks } from '../ui-checks'

function Affiliations() {
  const [n, setN] = useState(0)
  const [places, setPlaces] = useState<Row[]>([])
  return (
    <div className="card">
      <h2>Where I practise</h2>
      <List path="/practitioner/affiliations" empty="No facility links yet." refreshKey={n}>{(a, again) =>
        <div className="row">
          <div>{a.name}, {a.city} <span className="tag">{pretty(a.status)}</span><div className="muted">{rupees(a.feeMinor)} · {labels(a.modes)}</div></div>
          {(a.status === 'ACTIVE' || a.status === 'REQUESTED') && <Action danger label="End" confirm="End this link?" run={async () => { await api('POST', `/practitioner/affiliations/${a.id}/end`); again() }} />}
        </div>}
      </List>
      <h2>Ask to be listed at a facility</h2>
      <Form submit="Find facility" onSubmit={async v => setPlaces(await api<Row[]>('POST', '/public/search/facilities', { q: v.q, emergencyOnly: false }))}>
        <Field label="Facility name" name="q" required />
      </Form>
      {places.length > 0 && <Form submit="Send request" done="Sent to the facility." onSubmit={async (v, f) => {
        await api('POST', '/practitioner/affiliations', { facilityId: v.facilityId, fee: v.fee ? Number(v.fee) : null, modes: new FormData(f).getAll('modes') })
        setN(n + 1)
      }}>
        <Select label="Facility" name="facilityId" options={places.map(p => [p.id, `${p.name}, ${p.city}`] as [string, string])} />
        <Field label="Consultation fee (₹)" name="fee" type="number" min={0} />
        <Checks legend="Consultation types" name="modes" options={MODES} />
      </Form>}
    </div>
  )
}

export default function Practice() {
  const { data, error, reload } = useLoad<{ profile: Row | null }>('/practitioner')
  const specialties = useLoad<Row[]>('/public/specialties')
  const [n, setN] = useState(0)
  if (error) return <Problem error={error} />
  if (!data || !specialties.data) return <p role="status">Loading…</p>
  const p = data.profile
  return (
    <>
      <h1>My professional profile</h1>
      {p && <p className="card">Status: <strong>{pretty(p.status)}</strong>{p.statusReason && ` · ${p.statusReason}`}
        {p.status !== 'VERIFIED' && <><br /><span className="muted">You are not shown in search until your registration is verified.</span></>}</p>}
      <div className="card">
        <Form submit="Save profile" done="Saved." onSubmit={async (v, f) => {
          const form = new FormData(f)
          await api('PUT', '/practitioner', { ...v, practisingSince: v.practisingSince ? Number(v.practisingSince) : null, languages: form.getAll('languages'), specialties: form.getAll('specialties'), listed: 'listed' in v })
          reload()
        }}>
          <p className="muted">Changing your name, registration, qualifications or specialties needs verification again.</p>
          <Field label="Professional name" name="displayName" defaultValue={p?.displayName} required />
          <Select label="System of medicine or profession" name="practiceSystem" options={SYSTEMS} defaultValue={p?.practiceSystem} />
          <Field label="Registration council" name="registrationCouncil" defaultValue={p?.registrationCouncil} required />
          <Field label="Registration number" name="registrationNumber" defaultValue={p?.registrationNumber} required />
          <Field label="Qualifications" name="qualifications" defaultValue={p?.qualifications} required />
          <Field label="Practising since (year)" name="practisingSince" type="number" min={1950} max={new Date().getFullYear()} defaultValue={p?.practisingSince ?? ''} />
          <Field label="About you" name="bio" defaultValue={p?.bio ?? ''} maxLength={1500} />
          <Checks legend="Languages" name="languages" options={LANGUAGES} selected={list(p?.languages)} />
          <details><summary>Specialties (up to 5)</summary>
            <Checks legend="Specialties" name="specialties" options={specialties.data.map(s => [s.code, s.name] as [string, string])} selected={list(p?.specialties)} />
          </details>
          <label className="check"><input type="checkbox" name="listed" defaultChecked={p?.listed ?? true} />Show me in public search once verified</label>
        </Form>
      </div>
      {p && <>
        <div className="card">
          <h2>Verification documents</h2>
          <List path="/practitioner/documents" empty="Upload proof of identity and of registration." refreshKey={n}>{d => <>{pretty(d.kind)} <span className="muted">uploaded {when(d.uploadedAt)}</span></>}</List>
          <Form submit="Upload" done="Uploaded." onSubmit={async (_, f) => { await api('POST', '/practitioner/documents', new FormData(f)); f.reset(); setN(n + 1) }}>
            <Field label="File (PDF, PNG or JPEG)" name="file" type="file" accept="application/pdf,image/png,image/jpeg" required />
            <Select label="It proves my" name="kind" options={['IDENTITY', 'REGISTRATION', 'QUALIFICATION']} />
          </Form>
          {(p.status === 'DRAFT' || p.status === 'REJECTED') && <Action label="Submit for verification" run={async () => { await api('POST', '/practitioner/submit'); reload() }} />}
        </div>
        <Affiliations />
        <div className="card">
          <h2>Reviews of my visits</h2>
          <List path="/practitioner/reviews" empty="No published reviews.">{(r, again) => <div>
            {r.rating}/5 <span className="tag">{pretty(r.status)}</span><div>{r.comment}</div>
            {r.status === 'PUBLISHED' && <Action label="Dispute" run={async () => {
              const reason = window.prompt('Why should this be reviewed? (at least 10 characters, no patient details)')
              if (!reason) return
              await api('POST', `/practitioner/reviews/${r.id}/dispute`, { reason }); again()
            }} />}
          </div>}
          </List>
        </div>
      </>}
    </>
  )
}
