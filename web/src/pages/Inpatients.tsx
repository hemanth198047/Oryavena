import { useState } from 'react'
import { api } from '../api'
import { day, Field, Form, List, pretty, Row, Select, when } from '../ui'
import { Summary } from './Stays'
import Chart, { useChart } from './Chart'

type Medicine = { action: string; medicine: string; directions: string; reason: string }

function Editor({ a, done }: { a: Row; done: () => void }) {
  const s: Row = a.summary ?? {}
  const after = a.status === 'DISCHARGED'
  const [medicines, setMedicines] = useState<Medicine[]>((s.medicines ?? []).map((m: Row) => ({ action: m.action, medicine: m.medicine, directions: m.directions ?? '', reason: m.reason ?? '' })))
  const set = (n: number, change: Partial<Medicine>) => setMedicines(medicines.map((m, i) => i === n ? { ...m, ...change } : m))
  const area = (label: string, name: string, rows = 2) => <label>{label}<textarea name={name} rows={rows} defaultValue={s[name] ?? ''} /></label>
  return (
    <Form submit="Save" done="Saved." onSubmit={async (v, f) => {
      const sign = after || (f.elements.namedItem('sign') as HTMLInputElement).checked
      await api('POST', `/clinician/admissions/${a.id}/summary`, {
        ...v, followUpOn: v.followUpOn || null, pendingDue: v.pendingDue || null, noMedicines: 'noMedicines' in v, confidential: 'confidential' in v,
        medicines: medicines.filter(m => m.medicine.trim()), sign, changeReason: v.changeReason || null,
      }); done()
    }}>
      <Select label="How they leave" name="outcome" defaultValue={s.outcome ?? 'ROUTINE'} options={[['ROUTINE', 'Discharged'], ['AGAINST_ADVICE', 'Leaving against advice'], ['TRANSFER', 'Transferred'], ['DIED', 'Died']]} />
      <Field label="Transfer destination, or risks explained" name="outcomeNote" defaultValue={s.outcomeNote ?? ''} />
      {area('Diagnosis', 'diagnosis')}
      {area('Hospital course', 'course', 4)}
      {medicines.map((m, n) => <fieldset key={n}><legend>Medicine {n + 1}</legend>
        <Select label="Decision" value={m.action} onChange={e => set(n, { action: e.target.value })} options={['START', 'CONTINUE', 'CHANGE', 'STOP']} />
        <Field label="Medicine" value={m.medicine} maxLength={200} onChange={e => set(n, { medicine: e.target.value })} />
        <Field label="How to take it" value={m.directions} maxLength={300} onChange={e => set(n, { directions: e.target.value })} />
        <Field label="Why" value={m.reason} maxLength={300} onChange={e => set(n, { reason: e.target.value })} />
        <button type="button" className="quiet" onClick={() => setMedicines(medicines.filter((_, i) => i !== n))}>Remove</button>
      </fieldset>)}
      <button type="button" className="quiet" onClick={() => setMedicines([...medicines, { action: 'CONTINUE', medicine: '', directions: '', reason: '' }])}>Add medicine</button>
      <label className="check"><input type="checkbox" name="noMedicines" defaultChecked={s.noMedicines} />No medicines to reconcile</label>
      {area('Instructions for the patient', 'instructions', 3)}
      {area('Warning signs: get help if', 'warningSigns')}
      {area('Referrals, therapy and equipment', 'referrals')}
      <Field label="Follow up on" name="followUpOn" type="date" defaultValue={s.followUpOn ?? ''} />
      {a.pendingTests.length > 0 && <p>Results awaited: {a.pendingTests.join(', ')}</p>}
      <Field label="Who follows up awaited results" name="pendingOwner" defaultValue={s.pendingOwner ?? ''} />
      <Field label="By when" name="pendingDue" type="date" defaultValue={s.pendingDue ?? ''} />
      <label className="check"><input type="checkbox" name="confidential" defaultChecked={a.confidential} />Sensitive stay: hide from guardians of an adolescent</label>
      {after ? <Field label="Why is it being corrected?" name="changeReason" required /> : <label className="check"><input type="checkbox" name="sign" />Sign: ready for discharge</label>}
      <p className="muted">You are responsible for what you sign. Saving without signing withdraws an earlier signature.</p>
    </Form>
  )
}

export default function Inpatients() {
  const { chart, openChart, closeChart } = useChart()
  if (chart) return <Chart id={chart} back={closeChart} />
  return (
    <>
      <h1>Your inpatients</h1>
      <div className="card">
        <List path="/clinician/admissions" empty="No admissions under your name.">{(a, reload) => <div>
          <strong>{a.patient}</strong> <span className="tag">{pretty(a.status)}</span> {a.bed && <span className="tag">{a.bed.ward} {a.bed.label}</span>}
          <div className="muted">{a.facility} · {a.dateOfBirth && `born ${day(a.dateOfBirth)} · `}{a.admittedAt ? `admitted ${when(a.admittedAt)}` : pretty(a.priority)}</div>
          {a.reason && <div>{a.reason}</div>}
          {a.status !== 'REQUESTED' && <button className="quiet" onClick={() => openChart(a.id)}>Open chart</button>}
          {a.summary && <details><summary>Summary ({a.summary.signed ? 'signed' : 'draft'})</summary><Summary s={a.summary} /></details>}
          {['ADMITTED', 'DISCHARGED'].includes(a.status) && <details><summary>{a.status === 'DISCHARGED' ? 'Correct the summary' : 'Write the discharge summary'}</summary>
            <Editor key={a.summary?.version ?? 0} a={a} done={reload} />
          </details>}
        </div>}
        </List>
      </div>
    </>
  )
}
