import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'

const mapLink = (r: Row) => <a href={`https://www.google.com/maps/search/?api=1&query=${r.lat},${r.lng}`} target="_blank" rel="noreferrer">Map</a>

/** Shares position while the page is open; phones stop this in the background. */
function Share({ trip }: { trip: string }) {
  const [on, setOn] = useState(false)
  const [note, setNote] = useState('')
  const last = useRef(0)
  useEffect(() => {
    if (!on) return
    const watch = navigator.geolocation.watchPosition(p => {
      if (Date.now() - last.current < 15_000) return
      last.current = Date.now()
      api('POST', `/trips/${trip}/location`, { lat: p.coords.latitude, lng: p.coords.longitude }).then(() => setNote(`Sent ${new Date().toLocaleTimeString()}`), () => setNote('Not sent'))
    }, () => setNote('Location is not available'), { enableHighAccuracy: true })
    return () => navigator.geolocation.clearWatch(watch)
  }, [on, trip])
  return <label className="check"><input type="checkbox" checked={on} onChange={e => setOn(e.target.checked)} />Share location {note && <span className="muted">{note}</span>}</label>
}

function Work({ org, dispatcher }: { org: string; dispatcher: boolean }) {
  const base = `/dispatch/${org}`
  const [offers, setOffers] = useState<Row[]>([])
  const [trips, setTrips] = useState<Row[]>()
  const [error, setError] = useState<unknown>()
  const vehicles = useLoad<Row[]>(dispatcher ? `${base}/vehicles` : '/dispatch/operators')
  const hospitals = useRef<Row[]>([])
  const [destinations, setDestinations] = useState<Row[]>([])
  const reload = useCallback(() => {
    if (dispatcher) api<Row[]>('GET', `${base}/offers`).then(setOffers, setError)
    api<Row[]>('GET', `${base}/trips`).then(setTrips, setError)
  }, [base, dispatcher])
  useEffect(() => { reload(); const t = setInterval(reload, 10_000); return () => clearInterval(t) }, [reload])
  useEffect(() => {
    const t = trips?.find(x => x.status === 'ARRIVED' && x.lat != null)
    if (t) api<Row[]>('POST', '/public/emergency-nearby', { lat: t.lat, lng: t.lng }).then(r => { hospitals.current = r; setDestinations(r) }, setError)
  }, [trips])
  const act = async (path: string, body?: unknown) => { await api('POST', path, body); reload(); vehicles.reload() }
  return (
    <>
      <Problem error={error} />
      {dispatcher && <div className="card" role="status">
        <h2>Waiting for your answer</h2>
        {!offers.length && <p className="muted">No requests. This list refreshes every 10 seconds; keep it open.</p>}
        <ul className="list">{offers.map(o => <li key={o.id}>
          <strong>{pretty(o.type)}</strong> {o.possibleDuplicate && <span className="tag">Same number has another request</span>}
          <div>{o.landmark} · near {mapLink(o)}</div>{o.note && <div>{o.note}</div>}
          <div className="muted">asked {when(o.createdAt)} · answer by {new Date(o.expiresAt).toLocaleTimeString('en-IN')}</div>
          <Form submit="Accept" onSubmit={v => act(`${base}/offers/${o.id}/accept`, { vehicleId: v.vehicleId, etaMinutes: Number(v.eta) })}>
            <Select label="Vehicle" name="vehicleId" required options={(vehicles.data ?? []).filter(v => v.available).map(v => [v.id, `${v.registration} (${pretty(v.type)})`] as [string, string])} />
            <Field label="Minutes to reach (your estimate)" name="eta" type="number" min={1} max={240} required />
          </Form>
          <Action label="Cannot take it" run={() => act(`${base}/offers/${o.id}/decline`)} />
        </li>)}</ul>
      </div>}
      <div className="card">
        <h2>Trips</h2>
        {trips && !trips.length && <p className="muted">None.</p>}
        <ul className="list">{trips?.map(t => {
          const active = !['COMPLETED', 'CANCELLED', 'UNFULFILLED'].includes(t.status)
          const step = (status: string, extra: object = {}) => act(`/trips/${t.id}/status`, { status, ...extra })
          return (
            <li key={t.id}>
              <strong>{t.registration}</strong> <span className="tag">{pretty(t.status)}</span> <span className="muted">{when(t.createdAt)}{t.destination && ` · to ${t.destination}`}{t.chargeMinor != null && ` · ${rupees(t.chargeMinor)}`}</span>
              {active && <>
                <div><a href={`tel:${t.phone}`}>{t.phone}</a> · {t.landmark} · {mapLink(t)}</div>
                {t.note && <div>{t.note}</div>}
                {t.profile && <div className="card"><strong>{t.profile.fullName}</strong>{t.profile.dateOfBirth && `, born ${day(t.profile.dateOfBirth)}`}{t.profile.bloodGroup && `, blood ${t.profile.bloodGroup}`}
                  <ul>{t.profile.entries.map((e: Row, k: number) => <li key={k}>{pretty(e.type)}: {e.title}</li>)}</ul>
                  {t.profile.contacts.map((c: Row) => <div key={c.phone}>{c.name} ({c.relation}) <a href={`tel:${c.phone}`}>{c.phone}</a></div>)}
                  <p className="muted">Reported by the patient or family, not verified.</p></div>}
                <Share trip={t.id} />
                <div className="row wrap">
                  {t.status === 'ACCEPTED' && <Action label="On the way" run={() => step('EN_ROUTE')} />}
                  {t.status === 'EN_ROUTE' && <Action label="Arrived" run={() => step('ARRIVED')} />}
                  {t.status === 'TRANSPORTING' && <Action label="Trip complete" run={async () => {
                    const charge = window.prompt('Charge in rupees (leave empty if none)')
                    if (charge !== null) await step('COMPLETED', { charge: charge ? Math.round(Number(charge) * 100) : null })
                  }} />}
                  {t.status === 'ARRIVED' && <Action label="Not transporting" run={async () => { const note = window.prompt('Why was the patient not taken?'); if (note) await step('COMPLETED', { note }) }} />}
                  {['ACCEPTED', 'EN_ROUTE'].includes(t.status) && <Action danger label="We cannot complete this" run={async () => { const text = window.prompt('What happened?'); if (text) await act(`/trips/${t.id}/release`, { text }) }} />}
                </div>
                {t.status === 'ARRIVED' && <Form submit="Leave for hospital" onSubmit={v => step('TRANSPORTING', { destinationId: v.destinationId })}>
                  <Select label="Emergency department" name="destinationId" required options={destinations.map(h => [h.id, `${h.name} (${h.km?.toFixed(1)} km)`] as [string, string])} />
                </Form>}
                <Form submit="Add handover note" onSubmit={async (v, f) => { await act(`/trips/${t.id}/notes`, { text: v.text }); f.reset() }}>
                  <Field label="Condition and what was done" name="text" maxLength={1000} required />
                </Form>
              </>}
              {t.receivedAt && <div className="muted">Hospital acknowledged {when(t.receivedAt)}</div>}
              <ul>{t.notes.map((n: Row, k: number) => <li key={k}>{when(n.at)}: {n.note}</li>)}</ul>
            </li>)
        })}</ul>
      </div>
    </>
  )
}

function Fleet({ org, fleet }: { org: string; fleet: boolean }) {
  const base = `/dispatch/${org}`
  const crew = useLoad<Row[]>(`${base}/crew`)
  const [n, setN] = useState(0)
  return (
    <div className="card">
      <h2>Vehicles</h2>
      <List path={`${base}/vehicles`} empty="No vehicles." refreshKey={n}>{(v, reload) => <div>
        <strong>{v.registration}</strong> {pretty(v.type)} <span className="tag">{pretty(v.status)}</span> {v.status === 'VERIFIED' && <span className="tag">{v.available ? 'Available' : 'Not available'}</span>}
        <div className="muted">Papers valid until {day(v.documentsValidUntil)} · crew: {v.crew.join(', ') || 'none'} {v.reason && `· ${v.reason}`}</div>
        {v.status === 'VERIFIED' && <Action label={v.available ? 'Go off duty' : 'Go available'} run={async () => { await api('PUT', `${base}/vehicles/${v.id}/availability`, { available: !v.available }); reload() }} />}
        {fleet && <Form submit="Add crew member (needs a new check)" onSubmit={async f => { await api('POST', `${base}/vehicles/${v.id}/crew`, { userId: f.userId }); reload() }}>
          <Select label="Crew" name="userId" required options={[['', 'Choose'], ...(crew.data ?? []).map(c => [c.userId, c.name] as [string, string])]} />
        </Form>}
      </div>}
      </List>
      {fleet && <details><summary>Register a vehicle</summary>
        <Form submit="Register" done="Sent for checking." onSubmit={async (v, f) => { await api('POST', `${base}/vehicles`, { ...v, baseLat: Number(v.baseLat), baseLng: Number(v.baseLng) }); f.reset(); setN(n + 1) }}>
          <Field label="Registration number" name="registration" required />
          <Select label="Type" name="type" options={['BASIC', 'ADVANCED', 'PATIENT_TRANSPORT', 'NEONATAL']} />
          <Field label="Base latitude" name="baseLat" type="number" step="any" required />
          <Field label="Base longitude" name="baseLng" type="number" step="any" required />
          <Field label="Vehicle phone" name="phone" type="tel" required />
          <Field label="Papers (fitness, insurance, permit) valid until" name="documentsValidUntil" type="date" required />
          <Field label="Crew names, qualifications and licence numbers" name="crewLicences" maxLength={500} required />
        </Form>
      </details>}
    </div>
  )
}

export default function Dispatch() {
  const { data, error } = useLoad<Row[]>('/dispatch/operators')
  const [chosen, setChosen] = useState('')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const o = data.find(x => x.id === chosen) ?? data[0]
  if (!o) return <><h1>Ambulance dispatch</h1><p className="muted">For staff of an approved ambulance organization.</p></>
  return (
    <>
      <h1>Ambulance dispatch</h1>
      <Select label="Operator" value={o.id} onChange={e => setChosen(e.target.value)} options={data.map(x => [x.id, x.name] as [string, string])} />
      <Work key={o.id} org={o.id} dispatcher={o.dispatcher} />
      {o.dispatcher && <Fleet key={'fleet' + o.id} org={o.id} fleet={o.fleet} />}
    </>
  )
}

export function VehicleChecks() {
  return (
    <div className="card">
      <h2>Ambulance checks</h2>
      <List path="/platform/ambulances" empty="No vehicles.">{(v, reload) => {
        const decide = async (decision: string) => { const reason = window.prompt('What was checked, or why (recorded)'); if (reason) { await api('POST', `/platform/ambulances/${v.id}/decision`, { decision, reason }); reload() } }
        return (
          <div>
            <strong>{v.registration}</strong> {v.operator} · {pretty(v.type)} <span className="tag">{pretty(v.status)}</span>
            <div className="muted">Valid until {day(v.documentsValidUntil)} · {v.crewLicences} · crew accounts: {v.crew ?? 'none'}</div>
            {v.status !== 'VERIFIED' && <Action label="Verify" run={() => decide('VERIFIED')} />}
            {v.status !== 'SUSPENDED' && <Action danger label="Suspend" run={() => decide('SUSPENDED')} />}
          </div>)
      }}
      </List>
    </div>
  )
}
