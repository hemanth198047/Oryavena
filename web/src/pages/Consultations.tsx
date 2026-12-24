import { FormEvent, useState } from 'react'
import { api, ApiError } from '../api'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'
import { Medicines, NoteView, Referrals } from './VisitParts'

const NUMBERS: [string, string, number, number, string?][] = [['bpSystolic', 'BP upper', 40, 300], ['bpDiastolic', 'BP lower', 20, 200],
  ['pulse', 'Pulse', 20, 300], ['temperatureC', 'Temperature °C', 25, 45, '0.1'], ['spo2', 'SpO2 %', 40, 100], ['weightKg', 'Weight kg', 0.2, 500, '0.01']]

function Area({ label, name, value }: { label: string; name: string; value?: string }) {
  return <label>{label}<textarea name={name} defaultValue={value ?? ''} rows={3} maxLength={name === 'findings' || name === 'plan' ? 4000 : 2000} /></label>
}

/** The server warns (no allergy check, or a name match); the doctor decides and confirms. */
function Prescribe({ encounterId, done }: { encounterId: string; done: () => void }) {
  const empty = () => ({ medicine: '', strength: '', dose: '', frequency: '', duration: '', instructions: '' })
  const [items, setItems] = useState([empty()])
  const [key, setKey] = useState(() => crypto.randomUUID())
  const [error, setError] = useState<unknown>()
  async function issue(e: FormEvent, acknowledgeWarnings = false) {
    e.preventDefault()
    setError(undefined)
    try {
      await api('POST', `/clinician/encounters/${encounterId}/prescriptions`, { items, acknowledgeWarnings, idempotencyKey: key })
      setItems([empty()]); setKey(crypto.randomUUID()); done()
    } catch (err) {
      const code = (err as ApiError).code
      if (!acknowledgeWarnings && (code === 'ALLERGY_MATCH' || code === 'NO_ALLERGY_CHECK')) {
        if (window.confirm(`${(err as ApiError).message}\n\nIssue anyway?`)) return issue(e, true)
      } else setError(err)
    }
  }
  return (
    <form onSubmit={e => { if (window.confirm('Issue this prescription? It cannot be edited afterwards.')) issue(e); else e.preventDefault() }}>
      {items.map((item, n) => <fieldset key={n}><legend>Medicine {n + 1}</legend>
        {(Object.keys(item) as (keyof typeof item)[]).map(k => <Field key={k} label={pretty(k.toUpperCase())} value={item[k]}
          required={!['strength', 'instructions'].includes(k)} onChange={e => setItems(items.map((x, i) => i === n ? { ...x, [k]: e.target.value } : x))} />)}
        {items.length > 1 && <button type="button" className="quiet" onClick={() => setItems(items.filter((_, i) => i !== n))}>Remove</button>}
      </fieldset>)}
      <button type="button" className="quiet" onClick={() => setItems([...items, empty()])}>Add another medicine</button>
      <p className="muted">The allergy check only compares names with what the patient shared. It does not check interactions or doses.</p>
      <Problem error={error} />
      <button>Issue prescription</button>
    </form>
  )
}

function Encounter({ id, back }: { id: string; back: () => void }) {
  const { data: e, error, reload } = useLoad<Row>(`/clinician/encounters/${id}`)
  const specialties = useLoad<Row[]>('/public/specialties')
  const hospitals = useLoad<Row[]>('/clinician/hospitals')
  if (error) return <><Problem error={error} /><button className="quiet" onClick={back}>Back</button></>
  if (!e || !specialties.data) return <p role="status">Loading…</p>
  const v = e.versions[0]
  const signed = e.signedVersion != null
  const base = `/clinician/encounters/${id}`
  return (
    <>
      <button className="quiet" onClick={back}>Back to visits</button>
      <h2>{e.patient} · {when(e.visitAt)}</h2>
      {e.reason && <p>Reason given: {e.reason}</p>}
      <p><span className="tag">{v.status === 'SIGNED' ? 'Signed' : signed ? 'Unsigned amendment' : 'Draft'}</span></p>
      <div className="card" key={v.version}>
        <Form submit="Save note" done="Saved." onSubmit={async (f, form) => {
          const body: Record<string, unknown> = { ...f, version: v.version, confidential: new FormData(form).has('confidential'), followUpOn: f.followUpOn || null }
          NUMBERS.forEach(([k]) => { body[k] = f[k] ? Number(f[k]) : null })
          await api('PUT', base, body); reload()
        }}>
          <Area label="Complaint" name="complaint" value={v.complaint} />
          <Area label="Findings" name="findings" value={v.findings} />
          <div className="grid">{NUMBERS.map(([k, label, min, max, step]) =>
            <Field key={k} label={label} name={k} type="number" min={min} max={max} step={step} defaultValue={v[k] ?? ''} />)}</div>
          <Area label="Assessment" name="assessment" value={v.assessment} />
          <Area label="Plan" name="plan" value={v.plan} />
          <Area label="Advice to the patient" name="advice" value={v.advice} />
          <Field label="Follow up by" name="followUpOn" type="date" defaultValue={v.followUpOn ?? ''} />
          {signed && <Field label="Why are you amending the signed note?" name="changeReason" required maxLength={500} />}
          <label className="check"><input type="checkbox" name="confidential" defaultChecked={e.confidential} />Sensitive: hide from caregivers and other doctors</label>
        </Form>
        {v.status === 'DRAFT' && <Action label="Sign the saved note" confirm="Sign? The patient will be able to read it. Unsaved edits are not included."
          run={async () => { await api('POST', `${base}/sign`, { version: v.version }); reload() }} />}
      </div>
      {signed && <div className="card">
        <h2>Prescriptions</h2>
        {e.prescriptions.map((p: Row) => <div key={p.id}>{day(p.issuedAt)} <span className="tag">{pretty(p.status)}</span>
          <Medicines items={p.items} />
          {p.status === 'ISSUED' && <Action danger label="Cancel prescription" run={async () => {
            const reason = window.prompt('Reason for cancelling')
            if (!reason) return
            await api('POST', `/clinician/prescriptions/${p.id}/cancel`, { reason }); reload()
          }} />}
        </div>)}
        {e.canPrescribe ? <Prescribe encounterId={id} done={reload} /> : <p className="muted">Prescribing is not enabled for your profession.</p>}
      </div>}
      <div className="card">
        <h2>Tests</h2>
        <Form submit="Ask for tests" done="Sent to the patient." onSubmit={async (f, form) => { await api('POST', `${base}/test-requests`, { tests: f.tests, notes: f.notes || null }); form.reset() }}>
          <Field label="Tests wanted" name="tests" maxLength={1000} required />
          <Field label="Note for the laboratory" name="notes" maxLength={1000} />
        </Form>
      </div>
      {!!hospitals.data?.length && <details className="card"><summary>Ask for hospital admission</summary>
        <Form submit="Send request" done="Sent to the hospital." onSubmit={async v => { await api('POST', `${base}/admission-request`, { ...v, expectedDays: Number(v.expectedDays) }) }}>
          <Select label="Hospital" name="facilityId" options={hospitals.data.map(h => [h.id, `${h.name}, ${h.city}`] as [string, string])} />
          <Select label="Priority" name="priority" options={['ROUTINE', 'URGENT', 'EMERGENCY']} />
          <Select label="Ward type" name="category" options={['GENERAL', 'SEMI_PRIVATE', 'PRIVATE', 'HDU', 'ICU']} />
          <Field label="Expected days" name="expectedDays" type="number" min={1} max={365} defaultValue={1} required />
          <Field label="Reason for admission" name="reason" maxLength={1000} required />
        </Form>
      </details>}
      <div className="card">
        <h2>Referrals</h2>
        <Referrals list={e.referrals} />
        <Form submit="Add referral" done="Added." onSubmit={async (f, form) => { await api('POST', `${base}/referrals`, f); form.reset(); reload() }}>
          <Select label="Specialty" name="specialty" options={specialties.data.map(s => [s.code, s.name] as [string, string])} />
          <Select label="Urgency" name="urgency" options={['ROUTINE', 'SOON', 'URGENT']} />
          <Field label="Reason" name="reason" required maxLength={1000} />
        </Form>
      </div>
      <details><summary>Note history ({e.versions.length})</summary>
        {e.versions.map((h: Row) => <div key={h.version} className="card"><strong>Version {h.version}</strong> {pretty(h.status)} · {when(h.at)}<NoteView v={h} /></div>)}
      </details>
    </>
  )
}

function SharedRecord({ patientId, back }: { patientId: string; back: () => void }) {
  const { data: r, error } = useLoad<Row>(`/clinician/patients/${patientId}/record`)
  return (
    <>
      <button className="quiet" onClick={back}>Back to visits</button>
      <Problem error={error} />
      {r && <>
        <h2>{r.name}</h2>
        <p>{r.dateOfBirth && `Born ${day(r.dateOfBirth)}`} {r.sex && pretty(r.sex)} {r.bloodGroup}</p>
        <div className="card"><h2>Health entries shared by the patient</h2>
          {!r.entries.length && <p className="muted">Nothing shared. This does not mean there is none.</p>}
          <ul>{r.entries.map((e: Row) => <li key={e.id}>{pretty(e.type)}: {e.title} <span className="tag">{pretty(e.status)}</span>
            <span className="muted"> {pretty(e.source)}</span></li>)}</ul>
        </div>
        <div className="card"><h2>Signed visit records</h2>
          {!r.visits.length && <p className="muted">None.</p>}
          {r.visits.map((v: Row) => <article key={v.id}><h3>{v.doctor} · {when(v.visitAt)}</h3><NoteView v={v} />
            {v.prescriptions.map((p: Row) => <div key={p.id}><span className="tag">{pretty(p.status)}</span><Medicines items={p.items} /></div>)}</article>)}
        </div>
      </>}
    </>
  )
}

export default function Consultations() {
  const [open, setOpen] = useState<{ encounter?: string; patient?: string }>({})
  const back = () => setOpen({})
  return (
    <>
      <h1>Consultations</h1>
      {open.encounter ? <Encounter id={open.encounter} back={back} />
        : open.patient ? <SharedRecord patientId={open.patient} back={back} />
          : <div className="card">
            <List path="/clinician/visits" empty="No visits in the last 30 days or coming week.">{(a, again) =>
              <div>
                <strong>{a.patient}</strong> · {when(a.startsAt)} · {a.facility} <span className="tag">{pretty(a.status)}</span>
                <div className="row wrap">
                  {a.encounterId ? <button className="quiet" onClick={() => setOpen({ encounter: a.encounterId })}>{a.signed ? 'Signed note' : 'Continue note'}</button>
                    : ['CHECKED_IN', 'IN_CONSULTATION', 'COMPLETED'].includes(a.status) && <Action label="Start note" run={async () => {
                      const r = await api<{ id: string }>('POST', `/clinician/appointments/${a.id}/encounter`); setOpen({ encounter: r.id })
                    }} />}
                  {a.consent === 'GRANTED' ? <button className="quiet" onClick={() => setOpen({ patient: a.patientId })}>Shared record</button>
                    : a.consent === 'REQUESTED' ? <span className="muted">Waiting for the patient</span>
                      : <Action label="Ask to see record" run={async () => { await api('POST', `/clinician/patients/${a.patientId}/consent-request`, { purpose: 'To treat you safely' }); again() }} />}
                </div>
              </div>}
            </List>
          </div>}
    </>
  )
}
