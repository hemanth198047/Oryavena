import { useState } from 'react'
import { api } from '../api'
import { canEdit, usePerson } from '../person'
import { day, Field, Form, List, pretty, Row, Select, useLoad, when } from '../ui'

const TYPES = ['ALLERGY', 'ADVERSE_REACTION', 'CONDITION', 'MEDICATION', 'SURGERY', 'VACCINATION', 'FAMILY_HISTORY', 'PREGNANCY', 'ACCESSIBILITY']
const SEVERITY: [string, string][] = [['', 'Not stated'], ['MILD', 'Mild'], ['MODERATE', 'Moderate'], ['SEVERE', 'Severe']]
const clean = (v: Record<string, string>) => ({ ...v, eventDate: v.eventDate || null, severity: v.severity || null })

function Versions({ url }: { url: string }) {
  const { data } = useLoad<Row[]>(url)
  return <ul>{data?.map(v => <li key={v.version} className="muted">Version {v.version}: {v.title}, {pretty(v.status).toLowerCase()} · {v.author}, {when(v.createdAt)} {v.reason && `· ${v.reason}`}</li>)}</ul>
}

function Entry({ e, base, edit, again }: { e: Row; base: string; edit: boolean; again: () => void }) {
  const [mode, setMode] = useState<'' | 'edit' | 'history'>('')
  return (
    <>
      <div className="row">
        <div>
          <strong>{e.title}</strong> <span className="tag">{pretty(e.type)}</span> {e.status !== 'ACTIVE' && <span className="tag">{pretty(e.status)}</span>} {e.confidential && <span className="tag">Private</span>}
          <div className="muted">{[e.details, e.severity && pretty(e.severity), day(e.eventDate), 'Self-reported'].filter(Boolean).join(' · ')}</div>
        </div>
        <div>
          {edit && <button className="quiet" onClick={() => setMode(mode === 'edit' ? '' : 'edit')}>Amend</button>}
          {e.version > 1 && <button className="quiet" onClick={() => setMode(mode === 'history' ? '' : 'history')}>History</button>}
        </div>
      </div>
      {mode === 'history' && <Versions url={`${base}/${e.id}/versions`} />}
      {mode === 'edit' && <Form submit="Save new version" onSubmit={async v => { await api('PUT', `${base}/${e.id}`, { ...clean(v), version: e.version }); setMode(''); again() }}>
        <Field label="Name" name="title" defaultValue={e.title} required />
        <Field label="Details" name="details" defaultValue={e.details ?? ''} />
        <Field label="Date" name="eventDate" type="date" defaultValue={e.eventDate ?? ''} />
        <Select label="Severity" name="severity" options={SEVERITY} defaultValue={e.severity ?? ''} />
        <Select label="Status" name="status" options={['ACTIVE', 'RESOLVED', 'ENTERED_IN_ERROR']} defaultValue={e.status} />
        <Field label="Reason for change" name="reason" required />
      </Form>}
    </>
  )
}

export default function Records() {
  const { person } = usePerson()
  const [n, setN] = useState(0)
  const base = `/patients/${person.id}/entries`
  const edit = canEdit(person, 'HEALTH')
  return (
    <>
      <h1>Health record</h1>
      <p className="muted">Recorded by you or your family. A clinician has not verified it.</p>
      <div className="card">
        <List path={base} empty="Nothing recorded yet." refreshKey={n}>{(e, again) => <Entry e={e} base={base} edit={edit} again={again} />}</List>
      </div>
      {edit && <div className="card">
        <h2>Add an entry</h2>
        <Form submit="Add" done="Added." onSubmit={async (v, f) => { await api('POST', base, { ...clean(v), confidential: 'confidential' in v }); f.reset(); setN(n + 1) }}>
          <Select label="Type" name="type" options={TYPES} />
          <Field label="Name (for example, the medicine or condition)" name="title" required maxLength={200} />
          <Field label="Details" name="details" maxLength={2000} />
          <Field label="Date (if known)" name="eventDate" type="date" />
          <Select label="Severity" name="severity" options={SEVERITY} />
          {person.relation !== 'DELEGATE' && <label className="check"><input type="checkbox" name="confidential" />Keep private from caregivers I share with</label>}
        </Form>
      </div>}
    </>
  )
}
