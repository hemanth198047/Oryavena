import { useCallback, useEffect, useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Action, Field, Form, pretty, Row, Select, when } from '../ui'

/** Deliberately static: no login, network, location or AI needed to see these numbers. */
const CONTACTS = [
  ['112', 'National emergency number (police, fire, medical)'],
  ['108', 'Emergency ambulance (available in many states)'],
  ['14416', 'Tele-MANAS mental health helpline'],
]

type Spot = { lat: number; lng: number }
const locate = () => new Promise<Spot>((resolve, reject) => {
  const fail = () => reject(new Error('Your location is not available. Call 108 and tell them where you are.'))
  if (!navigator.geolocation) return fail()
  navigator.geolocation.getCurrentPosition(p => resolve({ lat: p.coords.latitude, lng: p.coords.longitude }), fail, { enableHighAccuracy: true, timeout: 10000 })
})
const remember = (token: string) => { try { token ? localStorage.setItem('oryavena-ambulance', token) : localStorage.removeItem('oryavena-ambulance') } catch { /* private mode */ } }
const remembered = () => { try { return localStorage.getItem('oryavena-ambulance') ?? '' } catch { return '' } }

function Nearby() {
  const [found, setFound] = useState<Row[]>()
  return (
    <div className="card">
      <h2>Emergency departments near you</h2>
      <Action label="Use my location" run={async () => setFound(await api<Row[]>('POST', '/public/emergency-nearby', await locate()))} />
      <Form submit="Search this city" onSubmit={async v => setFound(await api<Row[]>('POST', '/public/emergency-nearby', { city: v.city }))}>
        <Field label="Or type a city" name="city" required />
      </Form>
      {found && !found.length && <p>None listed here. Call 112 or 108.</p>}
      <ul className="list">{found?.map(f => <li key={f.id}>
        <strong>{f.name}</strong>{f.km != null && ` · ${f.km.toFixed(1)} km`}<div>{f.address}, {f.city}</div>
        <div className="row wrap"><a href={`tel:${f.phone}`}>Call {f.phone}</a><a href={`https://www.google.com/maps/dir/?api=1&destination=${f.lat},${f.lng}`} target="_blank" rel="noreferrer">Directions</a></div>
        <div className="muted">The hospital says it has an emergency department ({when(f.confirmedAt)}). Call ahead to check.</div>
      </li>)}</ul>
    </div>
  )
}

function Tracking({ token, clear }: { token: string; clear: () => void }) {
  const [s, setS] = useState<Row>()
  const [failed, setFailed] = useState(false)
  const load = useCallback(() => api<Row>('POST', '/public/ambulance/status', { token }).then(r => { setS(r); setFailed(false) }, () => setFailed(true)), [token])
  useEffect(() => { load(); const t = setInterval(load, 10_000); return () => clearInterval(t) }, [load])
  const over = s && ['COMPLETED', 'CANCELLED', 'UNFULFILLED'].includes(s.status)
  const stale = s?.locationAt && Date.now() - new Date(s.locationAt).getTime() > 120_000
  return (
    <div className="card" role="status">
      <h2>Your ambulance request</h2>
      {failed && <p className="error">Cannot check the status now. Call 108.</p>}
      {s?.status === 'REQUESTED' && <p className="error"><strong>Not confirmed yet.</strong> No ambulance is coming until an operator accepts. If it is urgent, call 108 now.</p>}
      {s?.status === 'UNFULFILLED' && <p className="error"><strong>No ambulance is coming through Oryavena. Call 108 or 112 now.</strong></p>}
      {s && !['REQUESTED', 'UNFULFILLED'].includes(s.status) && <p><strong>{pretty(s.status)}</strong>{s.operator && ` · ${s.operator} · vehicle ${s.registration}`}</p>}
      {s?.vehiclePhone && !over && <p><a href={`tel:${s.vehiclePhone}`}>Call the ambulance: {s.vehiclePhone}</a></p>}
      {s && ['ACCEPTED', 'EN_ROUTE'].includes(s.status) && <p>Operator's estimate when accepting: {s.etaMinutes} minutes.
        {s.kmAway != null ? ` About ${s.kmAway.toFixed(1)} km away in a straight line, updated ${when(s.locationAt)}${stale ? ' (old: it may have moved)' : ''}.` : ' No live location yet.'}</p>}
      {s?.destination && <p>Going to {s.destination}.</p>}
      {s?.chargeMinor != null && <p>Charge recorded by the operator: ₹{(s.chargeMinor / 100).toLocaleString('en-IN')}. Pay the operator directly.</p>}
      {s && ['REQUESTED', 'ACCEPTED', 'EN_ROUTE', 'ARRIVED'].includes(s.status) &&
        <Action danger label="Cancel request" confirm="Cancel the ambulance request?" run={async () => { await api('POST', '/public/ambulance/cancel', { token }); load() }} />}
      {over && <button className="quiet" onClick={clear}>Close</button>}
    </div>
  )
}

/** Only for signed-in people. Nothing above waits for this. */
function Mine({ people, who, setWho }: { people: Row[]; who: string; setWho: (id: string) => void }) {
  const [contacts, setContacts] = useState<Row[]>([])
  useEffect(() => {
    setContacts([])
    if (who) api<Row[]>('GET', `/patients/${who}/emergency-contacts`).then(setContacts, () => {})
  }, [who])
  return (
    <>
      <Select label="Who needs help?" value={who} onChange={e => setWho(e.target.value)}
        options={[['', 'Someone else'], ...people.map(p => [p.id, p.fullName] as [string, string])]} />
      {contacts.length > 0 && <>
        <p>Tell their emergency contacts. This opens your phone's messaging app; you press send.</p>
        <Action label="Add my location and text" run={async () => {
          const at = await locate().catch(() => null)
          const text = encodeURIComponent(`I need help. ${at ? `I am here: https://maps.google.com/?q=${at.lat},${at.lng}` : 'Please call me.'}`)
          window.location.href = `sms:${contacts.map(c => c.phone).join(',')}?body=${text}`
        }} />
        <ul>{contacts.map(c => <li key={c.id}><a href={`tel:${c.phone}`}>Call {c.name}</a> ({c.relation})</li>)}</ul>
      </>}
    </>
  )
}

export default function Emergency() {
  const { me } = useAuth()
  const [token, setToken] = useState(remembered)
  const [people, setPeople] = useState<Row[]>([])
  const [who, setWho] = useState('')
  useEffect(() => { if (me) api<Row[]>('GET', '/patients').then(setPeople, () => {}); else { setPeople([]); setWho('') } }, [me])
  const keep = (t: string) => { remember(t); setToken(t) }
  return (
    <>
      <h1>Emergency help in India</h1>
      <p><strong>If someone's life may be in danger, call 112 now.</strong> Do not wait for this app.</p>
      {CONTACTS.map(([n, label]) => (
        <div className="card row" key={n}>
          <div><a className="number" href={`tel:${n}`}>{n}</a><div>{label}</div></div>
          <a className="sos" href={`tel:${n}`}>Call {n}</a>
        </div>
      ))}
      <p className="muted">Pressing call opens your phone's dialler. Oryavena does not place the call for you.</p>

      {token && <Tracking token={token} clear={() => keep('')} />}
      {!token && <details className="card"><summary>Ask a listed private ambulance operator</summary>
        <p><strong>This is a request, not a booking.</strong> It is confirmed only if an operator accepts. Charges are set by the operator.</p>
        {me && <Mine people={people} who={who} setWho={setWho} />}
        <Form submit="Send request with my location" onSubmit={async v => {
          const at = await locate()
          const body = { ...at, phone: v.phone, landmark: v.landmark || null, type: v.type, note: v.note || null, shareProfile: 'share' in v }
          const r = await api<{ token: string }>('POST', who ? `/patients/${who}/ambulance-requests` : '/public/ambulance/requests', body)
          keep(r.token)
        }}>
          <Field label="Phone number the crew can call" name="phone" type="tel" required />
          <Field label="Landmark, floor, gate" name="landmark" maxLength={300} />
          <Select label="Type" name="type" options={[['BASIC', 'Basic life support'], ['ADVANCED', 'Advanced life support (very unwell)'], ['PATIENT_TRANSPORT', 'Patient transport (not an emergency)'], ['NEONATAL', 'Newborn']]} />
          <Field label="What happened (optional)" name="note" maxLength={500} />
          {who && <label className="check"><input type="checkbox" name="share" defaultChecked />Share blood group, allergies, conditions, medicines and contacts with the crew for this trip</label>}
        </Form>
      </details>}
      <Nearby />
    </>
  )
}
