import { Link, useParams } from 'react-router-dom'
import { api } from '../api'
import { useAuth } from '../auth'
import { directions, emergencyNote, labels, languageNames, rupees } from '../directory'
import Booking, { Reviews } from './Booking'
import { Action, day, Field, Form, pretty, Problem, Row, useLoad } from '../ui'

function SaveAndReport({ kind, id }: { kind: 'PRACTITIONER' | 'FACILITY'; id: string }) {
  const { me } = useAuth()
  if (!me) return <p className="muted"><Link to="/">Sign in</Link> to save this listing or report a problem.</p>
  return (
    <div className="card">
      <Action label="Save" run={async () => { await api('POST', '/me/saved-providers', { kind, providerId: id }); window.alert('Saved.') }} />
      <details><summary>Report incorrect or misleading information</summary>
        <Form submit="Send report" done="Sent for review." onSubmit={async (v, f) => { await api('POST', '/listing-reports', { kind, providerId: id, reason: v.reason }); f.reset() }}>
          <Field label="What is wrong? (no health details)" name="reason" required minLength={10} maxLength={1000} />
        </Form>
      </details>
    </div>
  )
}

export function Doctor() {
  const { id = '' } = useParams()
  const { data: d, error } = useLoad<Row>(`/public/doctors/${id}`)
  if (error) return <><Problem error={error} /><Link to="/find">Back to search</Link></>
  if (!d) return <p role="status">Loading…</p>
  return (
    <>
      <h1>{d.name}</h1>
      <div className="card">
        <p><span className="tag">Registration checked {day(d.verifiedAt)}</span> <span className="tag">{pretty(d.practiceSystem)}</span></p>
        <p>{d.registrationCouncil}, number {d.registrationNumber}{d.registrationValidUntil && ` · valid to ${day(d.registrationValidUntil)}`}</p>
        <p>{d.qualifications}</p>
        {['AYURVEDA', 'YOGA_NATUROPATHY', 'UNANI', 'SIDDHA', 'SOWA_RIGPA', 'HOMOEOPATHY'].includes(d.practiceSystem) &&
          <p className="muted">This practitioner works in {pretty(d.practiceSystem)}, a traditional or complementary system. The evidence for its treatments varies. It is not a replacement for emergency care or other treatment you need, and tell each clinician what you are taking.</p>}
        <ul>{d.specialties.map((s: Row) => <li key={s.code}><strong>{s.name}</strong>: {s.plainText}</li>)}</ul>
        <p>Speaks {languageNames(d.languages)}{d.practisingSince && ` · practising since ${d.practisingSince} (stated by the doctor)`}</p>
        {d.bio && <p>{d.bio} <span className="muted">(written by the doctor)</span></p>}
      </div>
      <div className="card"><h2>Where to find them</h2>
        {!d.locations.length && <p className="muted">No practice location listed.</p>}
        <ul className="list">{d.locations.map((l: Row) => <li key={l.facilityId}>
          <Link to={`/facilities/${l.facilityId}`}>{l.name}</Link>, {l.city}
          <div className="muted">{rupees(l.feeMinor)} · {labels(l.modes)}</div>
          <a href={`tel:${l.phone}`}>Call {l.phone}</a> · <a href={directions(l)} target="_blank" rel="noreferrer">Directions</a>
        </li>)}</ul>
      </div>
      <Booking doctorId={id} />
      <Reviews doctorId={id} />
      <SaveAndReport kind="PRACTITIONER" id={id} />
    </>
  )
}

export function Facility() {
  const { id = '' } = useParams()
  const { data: f, error } = useLoad<Row>(`/public/facilities/${id}`)
  if (error) return <><Problem error={error} /><Link to="/find">Back to search</Link></>
  if (!f) return <p role="status">Loading…</p>
  return (
    <>
      <h1>{f.name}</h1>
      <div className="card">
        <p><span className="tag">{pretty(f.type)}</span> <span className="tag">Listing checked {day(f.verifiedAt)}</span></p>
        <p>{f.address}, {f.city}<br />{f.openingHours ?? 'Opening hours not listed'}</p>
        {f.hasEmergency && <p className="error">{emergencyNote(f)}</p>}
        <p><a href={`tel:${f.phone}`}>Call {f.phone}</a> · <a href={directions(f)} target="_blank" rel="noreferrer">Directions</a></p>
        <p>Accessibility: {labels(f.accessibility) || 'not stated'}<br />Insurers listed by the facility: {f.insurers || 'none'} <span className="muted">(confirm before treatment)</span></p>
        <p className="muted">Details last updated {day(f.updatedAt)}.</p>
      </div>
      <div className="card"><h2>Services and fees</h2>
        {f.services.length ? <ul>{f.services.map((s: Row) => <li key={s.id}>{s.name}: {rupees(s.feeMinor)} <span className="muted">as of {day(s.updatedAt)}</span></li>)}</ul> : <p className="muted">None listed.</p>}
      </div>
      <div className="card"><h2>Doctors</h2>
        {f.doctors.length ? <ul>{f.doctors.map((d: Row) => <li key={d.id}><Link to={`/doctors/${d.id}`}>{d.name}</Link> · {rupees(d.feeMinor)}</li>)}</ul> : <p className="muted">None listed.</p>}
      </div>
      <SaveAndReport kind="FACILITY" id={id} />
    </>
  )
}
