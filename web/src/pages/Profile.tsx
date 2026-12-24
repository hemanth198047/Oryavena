import { api } from '../api'
import { canEdit, has, usePerson } from '../person'
import { Action, day, Field, Form, List, Row, Select, useLoad } from '../ui'
import { useState } from 'react'

export default function Profile() {
  const { person, reloadPeople } = usePerson()
  const base = `/patients/${person.id}`
  const profile = useLoad<Row>(`${base}/profile`)
  const [n, setN] = useState(0)
  const p = profile.data
  return (
    <>
      <h1>Profile, contacts and insurance</h1>
      {has(person, 'PROFILE') && p && <div className="card" key={p.id}>
        <h2>Personal details</h2>
        <Form submit="Save" done="Saved." onSubmit={async v => {
          await api('PUT', `${base}/profile`, { ...v, dateOfBirth: v.dateOfBirth || null, sex: v.sex || null, bloodGroup: v.bloodGroup || null })
          await reloadPeople()
        }}>
          <Field label="Full name" name="fullName" defaultValue={p.fullName} required />
          <Field label="Date of birth" name="dateOfBirth" type="date" defaultValue={p.dateOfBirth ?? ''} />
          <Select label="Sex" name="sex" defaultValue={p.sex ?? ''} options={[['', 'Not stated'], ['FEMALE', 'Female'], ['MALE', 'Male'], ['INTERSEX', 'Intersex'], ['UNDISCLOSED', 'Prefer not to say']]} />
          <Select label="Blood group" name="bloodGroup" defaultValue={p.bloodGroup ?? ''} options={[['', 'Not known'], ...['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'].map(g => [g, g] as [string, string])]} />
        </Form>
      </div>}
      {has(person, 'EMERGENCY') && <div className="card">
        <h2>Emergency contacts</h2>
        <List path={`${base}/emergency-contacts`} empty="No contacts yet." refreshKey={n}>{(c, again) =>
          <div className="row">
            <div>{c.name} ({c.relation})<div><a href={`tel:${c.phone}`}>{c.phone}</a></div></div>
            {canEdit(person, 'EMERGENCY') && <Action danger label="Remove" run={async () => { await api('DELETE', `${base}/emergency-contacts/${c.id}`); again() }} />}
          </div>}
        </List>
        {canEdit(person, 'EMERGENCY') && <Form submit="Add contact" onSubmit={async (v, f) => { await api('POST', `${base}/emergency-contacts`, { ...v, priority: Number(v.priority) }); f.reset(); setN(n + 1) }}>
          <Field label="Name" name="name" required />
          <Field label="Relation" name="relation" required />
          <Field label="Mobile" name="phone" type="tel" required />
          <Field label="Call order" name="priority" type="number" min={1} max={9} defaultValue={1} />
        </Form>}
      </div>}
      {has(person, 'INSURANCE') && <div className="card">
        <h2>Insurance</h2>
        <p className="muted">Details you enter. Coverage is not checked with the insurer.</p>
        <List path={`${base}/insurance`} empty="No policies yet." refreshKey={n}>{(i, again) =>
          <div className="row">
            <div>{i.insurer} {i.planName}<div className="muted">Policy ending {i.policyLast4}{i.validTo && ` · valid to ${day(i.validTo)}`}</div></div>
            {canEdit(person, 'INSURANCE') && <Action danger label="Remove" run={async () => { await api('DELETE', `${base}/insurance/${i.id}`); again() }} />}
          </div>}
        </List>
        {canEdit(person, 'INSURANCE') && <Form submit="Add policy" onSubmit={async (v, f) => {
          await api('POST', `${base}/insurance`, { ...v, validFrom: v.validFrom || null, validTo: v.validTo || null }); f.reset(); setN(n + 1)
        }}>
          <Field label="Insurer" name="insurer" required />
          <Field label="Policy number" name="policyNumber" required minLength={4} />
          <Field label="Plan name" name="planName" />
          <Field label="TPA" name="tpa" />
          <Field label="Valid from" name="validFrom" type="date" />
          <Field label="Valid to" name="validTo" type="date" />
        </Form>}
      </div>}
    </>
  )
}
