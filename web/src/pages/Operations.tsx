import { useState } from 'react'
import { api } from '../api'
import { Action, day, Field, Form, List, pretty, Row, Select, useLoad, when } from '../ui'

const options = (rows: Row[] | undefined, value: string, label: (r: Row) => string): [string, string][] =>
  [['', 'Choose'], ...(rows ?? []).map(r => [r[value], label(r)] as [string, string])]

export function Theatre({ base, setup }: { base: string; setup: boolean }) {
  const theatres = useLoad<Row[]>(`${base}/theatres`)
  const doctors = useLoad<Row[]>(`${base}/doctors`)
  const admissions = useLoad<Row[]>(`${base}/admissions`)
  const [n, setN] = useState(0)
  const refresh = () => setN(x => x + 1)
  const doctorOptions = options(doctors.data, 'affiliationId', d => d.name)
  return (
    <div className="card">
      <h2>Theatre bookings</h2>
      <List path={`${base}/procedures`} empty="None." refreshKey={n}>{p => <div>
        <strong>{p.name}</strong> <span className="tag">{pretty(p.status)}</span> {!p.consented && p.status === 'SCHEDULED' && <span className="tag">No consent yet</span>}
        <div className="muted">{when(p.startsAt)} to {when(p.endsAt)} · {p.theatre} · {p.patient} · {p.surgeon}{p.anaesthetist && ` with ${p.anaesthetist}`}</div>
        {p.status === 'SCHEDULED' && <Action danger label="Cancel" run={async () => { const reason = window.prompt('Reason'); if (reason) { await api('POST', `${base}/procedures/${p.id}/cancel`, { reason }); refresh() } }} />}
      </div>}
      </List>
      <h2>Book a procedure</h2>
      <Form submit="Book" done="Booked." onSubmit={async (v, f) => {
        await api('POST', `${base}/procedures`, { ...v, anaesthetistAffiliationId: v.anaesthetistAffiliationId || null, startsAt: new Date(v.startsAt).toISOString(), minutes: Number(v.minutes) }); f.reset(); refresh()
      }}>
        <Select label="Patient" name="admissionId" required options={options(admissions.data?.filter(a => ['APPROVED', 'ADMITTED'].includes(a.status)), 'id', a => `${a.patient} (${pretty(a.status)})`)} />
        <Field label="Procedure" name="name" required />
        <Select label="Theatre" name="theatreId" required options={options(theatres.data, 'id', t => t.name)} />
        <Select label="Surgeon" name="surgeonAffiliationId" required options={doctorOptions} />
        <Select label="Anaesthetist" name="anaesthetistAffiliationId" options={doctorOptions} />
        <Field label="Starts" name="startsAt" type="datetime-local" required />
        <Field label="Minutes" name="minutes" type="number" min={5} max={1440} defaultValue={60} required />
      </Form>
      {setup && <Form submit="Add theatre" done="Added." onSubmit={async (v, f) => { await api('POST', `${base}/theatres`, v); f.reset(); theatres.reload() }}>
        <Field label="Theatre name" name="name" required />
      </Form>}
    </div>
  )
}

export function Rota({ base, setup }: { base: string; setup: boolean }) {
  const wards = useLoad<Row[]>(`${base}/board`)
  const nurses = useLoad<Row[]>(`${base}/nurses`)
  const [n, setN] = useState(0)
  return (
    <div className="card">
      <h2>Nursing shifts</h2>
      <List path={`${base}/shifts`} empty="No shifts." refreshKey={n}>{(s, reload) => <div>
        <strong>{s.nurse}</strong> · {s.ward} <span className="muted">{when(s.startsAt)} to {when(s.endsAt)}</span>
        {setup && <Action danger label="Remove" run={async () => { await api('DELETE', `${base}/shifts/${s.id}`); reload() }} />}
      </div>}
      </List>
      {setup && <Form submit="Add shift" done="Added." onSubmit={async v => {
        await api('POST', `${base}/shifts`, { wardId: v.wardId, userId: v.userId, startsAt: new Date(v.startsAt).toISOString(), endsAt: new Date(v.endsAt).toISOString() }); setN(n + 1)
      }}>
        <Select label="Nurse" name="userId" required options={options(nurses.data, 'userId', x => x.name)} />
        <Select label="Ward" name="wardId" required options={options(wards.data, 'id', w => w.name)} />
        <Field label="From" name="startsAt" type="datetime-local" required />
        <Field label="To" name="endsAt" type="datetime-local" required />
      </Form>}
    </div>
  )
}

export function Visitors({ base }: { base: string }) {
  const admissions = useLoad<Row[]>(`${base}/admissions`)
  const [n, setN] = useState(0)
  return (
    <div className="card">
      <h2>Visitor and attendant passes</h2>
      <List path={`${base}/visitors`} empty="No current passes." refreshKey={n}>{(v, reload) => <div>
        <strong>{v.name}</strong> ({v.relation}) for {v.patient} {v.attendant && <span className="tag">Attendant</span>} <span className="muted">until {when(v.validUntil)}</span>
        <Action label="Withdraw" run={async () => { await api('POST', `${base}/visitors/${v.id}/revoke`); reload() }} />
      </div>}
      </List>
      <Form submit="Issue pass" onSubmit={async (v, f) => {
        await api('POST', `${base}/admissions/${v.admissionId}/visitors`, { name: v.name, relation: v.relation, hours: Number(v.hours), attendant: 'attendant' in v }); f.reset(); setN(n + 1)
      }}>
        <Select label="Patient" name="admissionId" required options={options(admissions.data?.filter(a => a.status === 'ADMITTED'), 'id', a => a.patient)} />
        <Field label="Visitor's name" name="name" required />
        <Field label="Relationship" name="relation" required />
        <Field label="Valid for (hours)" name="hours" type="number" min={1} max={72} defaultValue={12} required />
        <label className="check"><input type="checkbox" name="attendant" />Staying attendant</label>
      </Form>
    </div>
  )
}

export function Supplies({ base, setup }: { base: string; setup: boolean }) {
  const [n, setN] = useState(0)
  const refresh = () => setN(x => x + 1)
  return (
    <>
      <div className="card">
        <h2>Ward supplies</h2>
        <List path={`${base}/supplies`} empty="No items." refreshKey={n}>{i => <div>
          <strong>{i.name}</strong> · {i.quantity} {i.unit} {i.low && <span className="tag">Low</span>}
          <Action label="Use or receive" run={async () => {
            const delta = Number(window.prompt('Change in quantity: negative for used, positive for received'))
            const reason = delta ? window.prompt('Reason') : null
            if (reason) { await api('POST', `${base}/supplies/${i.id}/movements`, { delta, reason }); refresh() }
          }} />
        </div>}
        </List>
        {setup && <Form submit="Add item" onSubmit={async (v, f) => { await api('POST', `${base}/supplies`, { ...v, reorderLevel: Number(v.reorderLevel) }); f.reset(); refresh() }}>
          <Field label="Item" name="name" required />
          <Field label="Unit (box, piece…)" name="unit" required />
          <Field label="Low when at or below" name="reorderLevel" type="number" min={0} defaultValue={0} required />
        </Form>}
      </div>
      <div className="card">
        <h2>Equipment</h2>
        <List path={`${base}/equipment`} empty="No equipment." refreshKey={n}>{e => <div>
          <strong>{e.name}</strong> {e.serialNo} <span className="tag">{e.inService ? 'In service' : 'Out of service'}</span> {e.due && <span className="tag">Service due</span>}
          {e.serviceDue && <span className="muted"> next service {day(e.serviceDue)}</span>}
          <Action label={e.inService ? 'Take out of service' : 'Return to service'} run={async () => {
            const note = window.prompt('What happened or was done?'); if (!note) return
            const serviceDue = e.inService ? null : window.prompt('Next service date, YYYY-MM-DD (optional)') || null
            await api('POST', `${base}/equipment/${e.id}/service`, { inService: !e.inService, serviceDue, note }); refresh()
          }} />
        </div>}
        </List>
        {setup && <Form submit="Add equipment" onSubmit={async (v, f) => { await api('POST', `${base}/equipment`, { ...v, serviceDue: v.serviceDue || null }); f.reset(); refresh() }}>
          <Field label="Name" name="name" required />
          <Field label="Serial number" name="serialNo" required />
          <Field label="Next service" name="serviceDue" type="date" />
        </Form>}
      </div>
    </>
  )
}

export function Housekeeping({ base }: { base: string }) {
  const [n, setN] = useState(0)
  return (
    <div className="card">
      <h2>Housekeeping</h2>
      <List path={`${base}/housekeeping`} empty="Nothing waiting." refreshKey={n}>{(t, reload) => <div>
        {t.description} <span className="muted">since {when(t.createdAt)}</span>
        <Action label={t.bed ? 'Cleaned: bed is ready' : 'Done'} run={async () => { await api('POST', `${base}/housekeeping/${t.id}/done`); reload() }} />
      </div>}
      </List>
      <Form submit="Add task" onSubmit={async (v, f) => { await api('POST', `${base}/housekeeping`, v); f.reset(); setN(n + 1) }}>
        <Field label="Other cleaning or linen task" name="description" required />
      </Form>
    </div>
  )
}

export function Incidents({ base, review }: { base: string; review: boolean }) {
  return (
    <div className="card">
      <h2>Report an incident or near miss</h2>
      <Form submit="Send report" done="Recorded. Thank you." onSubmit={async (v, f) => { await api('POST', `${base}/incidents`, v); f.reset() }}>
        <Select label="Category" name="category" options={['PATIENT_SAFETY', 'MEDICATION', 'FALL', 'INFECTION', 'EQUIPMENT', 'SECURITY', 'OTHER']} />
        <Select label="Harm" name="severity" options={['NEAR_MISS', 'MINOR', 'MODERATE', 'SEVERE']} />
        <label>What happened<textarea name="description" rows={4} maxLength={4000} required /></label>
      </Form>
      {review && <><h2>Reports</h2>
        <List path={`${base}/incidents`} empty="None.">{(i, reload) => <div>
          <span className="tag">{pretty(i.category)}</span> <span className="tag">{pretty(i.severity)}</span> <span className="muted">{i.reportedBy} · {when(i.at)}</span>
          <p>{i.description}</p>
          {i.closedAt ? <p className="muted">Closed {when(i.closedAt)}: {i.review}</p>
            : <Action label="Close with findings" run={async () => { const reason = window.prompt('Findings and action taken'); if (reason) { await api('POST', `${base}/incidents/${i.id}/close`, { reason }); reload() } }} />}
        </div>}
        </List></>}
    </div>
  )
}
