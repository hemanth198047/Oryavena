import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { useAuth } from '../auth'
import { ACCESS, directions, emergencyNote, FACILITY_TYPES, labels, languageNames, LANGUAGES, MODES, rupees } from '../directory'
import { Field, Form, List, pretty, Problem, Row, Select, useLoad } from '../ui'

type Place = { lat: number; lng: number }
const any = (label: string, options: (string | [string, string])[]): [string, string][] =>
  [['', label], ...options.map(o => (Array.isArray(o) ? o : [o, pretty(o)]) as [string, string])]
const filled = (v: Record<string, string>) => Object.fromEntries(Object.entries(v).filter(([, x]) => x !== ''))

function Location({ place, set }: { place?: Place; set: (p?: Place) => void }) {
  const [message, setMessage] = useState('')
  if (place) return <p>Using your approximate location. <button type="button" className="quiet" onClick={() => set(undefined)}>Stop using it</button></p>
  return (
    <p>
      <button type="button" className="quiet" onClick={() => {
        if (!navigator.geolocation) return setMessage('Location is not available. Type a city instead.')
        navigator.geolocation.getCurrentPosition(
          // Rounded to about 100 m: enough to sort by distance.
          p => set({ lat: Math.round(p.coords.latitude * 1000) / 1000, lng: Math.round(p.coords.longitude * 1000) / 1000 }),
          () => setMessage('Location was not shared. Type a city instead.'))
      }}>Use my location</button> <span className="muted">{message}</span>
    </p>
  )
}

function Doctors({ specialties }: { specialties: Row[] }) {
  const [place, setPlace] = useState<Place>()
  const [results, setResults] = useState<Row[]>()
  const [compare, setCompare] = useState<Row[]>([])
  const [chosen, setChosen] = useState('')
  const info = specialties.find(s => s.code === chosen)
  return (
    <>
      <div className="card">
        <Location place={place} set={setPlace} />
        <Form submit="Search doctors" onSubmit={async v => {
          setCompare([])
          setResults(await api<Row[]>('POST', '/public/search/doctors', { ...filled(v), ...place, maxFee: v.maxFee ? Number(v.maxFee) : null, radiusKm: place && v.radiusKm ? Number(v.radiusKm) : null }))
        }}>
          <Field label="Doctor, clinic or everyday words (for example, kidney)" name="q" />
          <Select label="Specialty" name="specialty" value={chosen} onChange={e => setChosen(e.target.value)} options={any('Any specialty', specialties.map(s => [s.code, `${s.name}: ${s.plainText}`] as [string, string]))} />
          {info && <p className="muted">{info.plainText} If unsure, start with a general physician.</p>}
          <Field label="City" name="city" />
          {place && <Field label="Within km" name="radiusKm" type="number" min={1} max={500} />}
          <Select label="Language" name="language" options={any('Any language', LANGUAGES)} />
          <Select label="Consultation type" name="mode" options={any('Any type', MODES)} />
          <Field label="Highest fee (₹)" name="maxFee" type="number" min={0} />
          <Select label="Order by" name="sort" options={any(place ? 'Distance' : 'Name', [['NAME', 'Name'], ['FEE', 'Lowest fee'], ...(place ? [['DISTANCE', 'Distance'] as [string, string]] : [])])} />
        </Form>
      </div>
      {compare.length > 1 && <div className="card"><h2>Compare</h2><div className="scroll"><table>
        <thead><tr><th scope="col">Detail</th>{compare.map(d => <th scope="col" key={d.id}>{d.name}</th>)}</tr></thead>
        <tbody>{([['Specialty', (d: Row) => d.specialties], ['Qualifications', (d: Row) => d.qualifications], ['Listed fee', (d: Row) => rupees(d.feeMinor)], ['Practising since', (d: Row) => d.practisingSince ?? 'Not stated'], ['Languages', (d: Row) => languageNames(d.languages)], ['Where', (d: Row) => d.facilityName ?? 'No location listed'], ['Types', (d: Row) => labels(d.modes)]] as const).map(([label, get]) =>
          <tr key={label}><th scope="row">{label}</th>{compare.map(d => <td key={d.id}>{get(d)}</td>)}</tr>)}</tbody>
      </table></div></div>}
      {results && <div className="card" aria-live="polite">
        <h2>{results.length ? `${results.length} found` : 'No matches'}</h2>
        {!results.length && <p>Try fewer filters or another city. A general physician can guide you to the right specialist.</p>}
        <ul className="list">{results.map(d => <li key={d.id}>
          <div className="row">
            <div><Link to={`/doctors/${d.id}`}><strong>{d.name}</strong></Link> · {d.specialties}
              <div className="muted">{d.qualifications} · {d.facilityName ? `${d.facilityName}, ${d.city} · ${rupees(d.feeMinor)}` : 'No practice location listed'}</div>
              <div className="muted">Shown because: {d.why.join(' · ')}</div></div>
            <label className="check"><input type="checkbox" checked={compare.some(c => c.id === d.id)} disabled={compare.length >= 3 && !compare.some(c => c.id === d.id)}
              onChange={e => setCompare(e.target.checked ? [...compare, d] : compare.filter(c => c.id !== d.id))} />Compare</label>
          </div></li>)}</ul>
        <p className="muted">Ordered only by your choice above. No paid placements. Order does not indicate clinical quality.</p>
      </div>}
    </>
  )
}

function Places() {
  const [place, setPlace] = useState<Place>()
  const [results, setResults] = useState<Row[]>()
  return (
    <>
      <div className="card">
        <Location place={place} set={setPlace} />
        <Form submit="Search places" onSubmit={async v => setResults(await api<Row[]>('POST', '/public/search/facilities',
          { ...filled(v), ...place, emergencyOnly: 'emergencyOnly' in v, radiusKm: place && v.radiusKm ? Number(v.radiusKm) : null }))}>
          <Field label="Name or service (for example, ECG)" name="q" />
          <Select label="Type" name="type" options={any('Any type', FACILITY_TYPES)} />
          <Field label="City" name="city" />
          {place && <Field label="Within km" name="radiusKm" type="number" min={1} max={500} />}
          <Select label="Accessibility" name="accessibility" options={any('No requirement', ACCESS)} />
          <Field label="Insurer" name="insurer" />
          <label className="check"><input type="checkbox" name="emergencyOnly" />Has an emergency department</label>
        </Form>
      </div>
      {results && <div className="card" aria-live="polite">
        <h2>{results.length ? `${results.length} found` : 'No matches'}</h2>
        <ul className="list">{results.map(f => <li key={f.id}>
          <Link to={`/facilities/${f.id}`}><strong>{f.name}</strong></Link> <span className="tag">{pretty(f.type)}</span>
          <div className="muted">{f.address}, {f.city}{f.distanceKm != null && ` · ${f.distanceKm.toFixed(1)} km in a straight line`}</div>
          {f.hasEmergency && <div>{emergencyNote(f)}</div>}
          <div><a href={`tel:${f.phone}`}>Call {f.phone}</a> · <a href={directions(f)} target="_blank" rel="noreferrer">Directions</a></div>
        </li>)}</ul>
      </div>}
    </>
  )
}

export default function FindCare() {
  const { me } = useAuth()
  const [tab, setTab] = useState<'doctors' | 'places'>('doctors')
  const specialties = useLoad<Row[]>('/public/specialties')
  return (
    <>
      <h1>Find care</h1>
      <p className="muted">In an emergency, do not search: <Link to="/emergency">call for help</Link>.</p>
      <p><button className={tab === 'doctors' ? '' : 'quiet'} onClick={() => setTab('doctors')}>Doctors</button>{' '}
        <button className={tab === 'places' ? '' : 'quiet'} onClick={() => setTab('places')}>Hospitals and clinics</button></p>
      <Problem error={specialties.error} />
      {tab === 'doctors' ? <Doctors specialties={specialties.data ?? []} /> : <Places />}
      <details className="card"><summary>What do the specialties mean?</summary>
        <ul>{specialties.data?.map(s => <li key={s.code}><strong>{s.name}</strong>: {s.plainText}</li>)}</ul>
        <p className="muted">These descriptions are general and are awaiting clinical review.</p>
      </details>
      {me && <div className="card"><h2>Saved</h2>
        <List path="/me/saved-providers" empty="Nothing saved yet.">{s =>
          s.available ? <Link to={`/${s.kind === 'PRACTITIONER' ? 'doctors' : 'facilities'}/${s.id}`}>{s.name}</Link> : <span className="muted">A saved listing is no longer available.</span>}
        </List></div>}
    </>
  )
}
