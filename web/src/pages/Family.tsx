import { useState } from 'react'
import { api } from '../api'
import { usePerson } from '../person'
import { Action, Field, Form, List, pretty, Select, when } from '../ui'

const SCOPES = [['PROFILE', 'Personal details'], ['HEALTH', 'Health record'], ['DOCUMENTS', 'Documents'], ['INSURANCE', 'Insurance'], ['EMERGENCY', 'Emergency contacts'], ['APPOINTMENTS', 'Appointments (view and book)']]

export default function Family() {
  const { person, reloadPeople } = usePerson()
  const [n, setN] = useState(0)
  const [token, setToken] = useState('')
  const [card, setCard] = useState('')
  const base = `/patients/${person.id}`
  const manage = person.relation !== 'DELEGATE'
  return (
    <>
      <h1>Family and sharing</h1>
      {manage && <div className="card" key={person.id}>
        <h2>Who can see {person.fullName}'s records</h2>
        <List path={`${base}/delegations`} empty="Not shared with anyone." refreshKey={n}>{(d, again) =>
          <div className="row">
            <div>{d.name ?? d.contact} <span className="tag">{pretty(d.status)}</span>
              <div className="muted">{d.scopes.split(',').map(pretty).join(', ')} · {d.canWrite ? 'can edit' : 'view only'} · until {when(d.expiresAt)} · {d.purpose}</div></div>
            {(d.status === 'ACTIVE' || d.status === 'INVITED') && <Action danger label="Revoke" confirm="Stop sharing now?" run={async () => { await api('POST', `${base}/delegations/${d.id}/revoke`); again() }} />}
          </div>}
        </List>
        <h2>Invite a caregiver</h2>
        <Form submit="Create invitation" onSubmit={async (v, f) => {
          const scopes = new FormData(f).getAll('scopes')
          const r = await api<{ token: string }>('POST', `${base}/delegations`, { contact: v.contact, scopes, canWrite: 'canWrite' in v, purpose: v.purpose, days: Number(v.days) })
          setToken(r.token); setN(n + 1)
        }}>
          <Field label="Their email or mobile" name="contact" required />
          <fieldset><legend>What they may see (private items are never shared)</legend>
            {SCOPES.map(([v, l]) => <label className="check" key={v}><input type="checkbox" name="scopes" value={v} />{l}</label>)}
          </fieldset>
          <label className="check"><input type="checkbox" name="canWrite" />They may also add and edit</label>
          <Field label="Purpose" name="purpose" required placeholder="For example, help with appointments" />
          <Field label="For how many days" name="days" type="number" min={1} max={365} defaultValue={90} required />
        </Form>
        {token && <p className="success">Give them this code privately. It works once, for 7 days:<br /><code>{token}</code></p>}
      </div>}
      {manage && <div className="card">
        <h2>Emergency card link</h2>
        <p className="muted">Anyone with the link can see name, date of birth, blood group, allergies, current medicines, conditions and emergency contacts. Private items are left out.</p>
        <List path={`${base}/emergency-cards`} empty="No active links." refreshKey={n}>{(c, again) =>
          <div className="row"><div>Expires {when(c.expiresAt)}</div>
            <Action danger label="Withdraw" run={async () => { await api('DELETE', `${base}/emergency-cards/${c.id}`); setCard(''); again() }} /></div>}
        </List>
        <Form submit="Create link" onSubmit={async v => {
          const r = await api<{ token: string }>('POST', `${base}/emergency-cards`, { hours: Number(v.hours) })
          setCard(`${location.origin}/card#${r.token}`); setN(n + 1)
        }}>
          <Select label="Valid for" name="hours" options={[['24', '1 day'], ['168', '7 days'], ['720', '30 days']]} />
        </Form>
        {card && <p className="success">Copy it now; it is shown only once:<br /><code>{card}</code></p>}
      </div>}
      <div className="card">
        <h2>Add a child</h2>
        <Form submit="Add child" done="Added. Use the selector at the top to switch." onSubmit={async (v, f) => {
          await api('POST', '/patients', { ...v, attested: 'attested' in v }); f.reset(); await reloadPeople()
        }}>
          <Field label="Child's full name" name="fullName" required />
          <Field label="Date of birth" name="dateOfBirth" type="date" required />
          <Select label="I am their" name="relation" options={['PARENT', 'LEGAL_GUARDIAN']} />
          <label className="check"><input type="checkbox" name="attested" required />I confirm I am legally responsible for this child</label>
        </Form>
      </div>
      <div className="card">
        <h2>I was invited to help someone</h2>
        <Form submit="Accept" done="Accepted." onSubmit={async (v, f) => { await api('POST', '/delegations/accept', v); f.reset(); await reloadPeople() }}>
          <Field label="Invitation code" name="token" required />
        </Form>
      </div>
    </>
  )
}
