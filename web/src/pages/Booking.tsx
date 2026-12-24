import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { useAuth } from '../auth'
import { rupees } from '../directory'
import { Action, Field, Problem, Row, Select, useLoad, when } from '../ui'

export const today = (plus = 0) => new Date(Date.now() + plus * 864e5).toLocaleDateString('en-CA', { timeZone: 'Asia/Kolkata' })
export const clock = (s: string) => new Date(s).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit', timeZone: 'Asia/Kolkata' })

/** Pick a date, then a free time. Used to book and to move a booking. */
export function SlotPicker({ affiliationId, onPick, label, onWait }: {
  affiliationId: string; label: string; onPick: (startsAt: string) => Promise<unknown>; onWait?: (day: string) => Promise<unknown>
}) {
  const [date, setDate] = useState(today())
  const { data, error, reload } = useLoad<Row[]>(`/public/affiliations/${affiliationId}/slots?date=${date}`)
  return (
    <div>
      <Field label="Date (India time)" type="date" min={today()} max={today(30)} value={date} onChange={e => e.target.value && setDate(e.target.value)} />
      <Problem error={error} />
      {!data && !error && <p role="status">Loading…</p>}
      {data?.length === 0 && <p className="muted">No free times on this date.</p>}
      <div className="row wrap">{data?.map(s => <Action key={s.startsAt} label={clock(s.startsAt)} confirm={`${label} ${when(s.startsAt)}?`}
        run={async () => { try { await onPick(s.startsAt) } finally { reload() } }} />)}</div>
      {onWait && data?.length === 0 && <Action key={date} label="Tell me if a time opens on this date" run={() => onWait(date)} />}
    </div>
  )
}

function ForWhom({ affiliationId }: { affiliationId: string }) {
  const people = useLoad<Row[]>('/patients')
  const [patient, setPatient] = useState('')
  const [reason, setReason] = useState('')
  const [done, setDone] = useState('')
  const allowed = people.data?.filter(p => p.canWrite && p.scopes.split(',').includes('APPOINTMENTS'))
  if (people.error) return <Problem error={people.error} />
  if (!allowed) return <p role="status">Loading…</p>
  const who = patient || (allowed.find(p => p.relation === 'SELF') ?? allowed[0])?.id
  return (
    <>
      <Select label="Who is the visit for?" value={who} onChange={e => setPatient(e.target.value)}
        options={allowed.map(p => [p.id, p.fullName] as [string, string])} />
      <Field label="Reason for visit (optional, seen by the doctor)" value={reason} maxLength={300} onChange={e => setReason(e.target.value)} />
      {done && <div className="success" role="status">{done} <Link to="/appointments">My appointments</Link></div>}
      <SlotPicker affiliationId={affiliationId} label="Book"
        onPick={async startsAt => {
          await api('POST', `/patients/${who}/appointments`, { affiliationId, startsAt, reason: reason || null, idempotencyKey: crypto.randomUUID() })
          setDone('Booked. Pay at the clinic.')
        }}
        onWait={async day => {
          await api('POST', `/patients/${who}/waitlist`, { affiliationId, day })
          setDone('We will notify you if a time opens. It is not held for you.')
        }} />
    </>
  )
}

export default function Booking({ doctorId }: { doctorId: string }) {
  const { me } = useAuth()
  const { data: places, error } = useLoad<Row[]>(`/public/doctors/${doctorId}/booking-places`)
  const [chosen, setChosen] = useState('')
  if (error) return <Problem error={error} />
  if (!places) return null
  if (!places.length) return <div className="card"><h2>Book a visit</h2><p className="muted">In-person booking is not offered here. Call the clinic.</p></div>
  const place = chosen || places[0].affiliationId
  return (
    <div className="card">
      <h2>Book a visit</h2>
      {!me ? <p><Link to="/">Sign in</Link> to book. For an emergency call 112; do not wait for an appointment.</p> : <>
        <Select label="Clinic" value={place} onChange={e => setChosen(e.target.value)}
          options={places.map(p => [p.affiliationId, `${p.name}, ${p.city} · ${rupees(p.feeMinor)}`] as [string, string])} />
        <ForWhom key={place} affiliationId={place} />
      </>}
    </div>
  )
}

export function Reviews({ doctorId }: { doctorId: string }) {
  const { data } = useLoad<Row>(`/public/doctors/${doctorId}/reviews`)
  if (!data) return null
  return (
    <div className="card">
      <h2>Reviews from completed visits</h2>
      {data.average ? <p><strong>{data.average} out of 5</strong> from {data.count} reviews</p>
        : <p className="muted">{data.count ? `${data.count} review(s). An average is shown from three.` : 'No reviews yet.'}</p>}
      <ul className="list">{data.reviews.map((r: Row) => <li key={r.id}>{r.rating}/5 <span className="muted">{r.month}</span><div>{r.comment}</div></li>)}</ul>
      <p className="muted">Reviews are checked before they appear and never change search order.</p>
    </div>
  )
}
