import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { canEdit, usePerson } from '../person'
import { Action, day, Field, Form, List, pretty, Row, when } from '../ui'
import { Report } from './Report'

function Trend({ patient }: { patient: string }) {
  const [name, setName] = useState('')
  return (
    <div className="card">
      <h2>Follow one measure</h2>
      <Form submit="Show" onSubmit={async v => setName(v.name.trim())}>
        <Field label="Measure, exactly as on your report" name="name" required />
      </Form>
      {name && <List key={name} path={`/patients/${patient}/result-trend?name=${encodeURIComponent(name)}`} empty="No released results with that name.">{v =>
        <>{day(v.at)} · <strong>{v.value} {v.unit}</strong> {v.flag && <span className="tag">{pretty(v.flag)}</span>} <span className="muted">{v.facility}</span></>}
      </List>}
      <p className="muted">Laboratories can use different methods and ranges. Ask your doctor what a change means.</p>
    </div>
  )
}

export default function Tests() {
  const { person } = usePerson()
  const edit = canEdit(person, 'HEALTH')
  const base = `/patients/${person.id}`
  const [found, setFound] = useState<Row[]>()
  const [chosen, setChosen] = useState<Row[]>([])
  const [requestId, setRequestId] = useState('')
  const [home, setHome] = useState(false)
  const [key, setKey] = useState(() => crypto.randomUUID())
  const [n, setN] = useState(0)
  const centre = chosen[0]
  return (
    <>
      <h1>Tests and reports</h1>
      <div className="card">
        <h2>Asked for by your doctor</h2>
        <List path={`${base}/test-requests`} empty="Nothing requested.">{q => <div>
          <strong>{q.tests}</strong> {q.booked && <span className="tag">Booked</span>}
          <div className="muted">{q.doctor} · {day(q.createdAt)}{q.notes && ` · ${q.notes}`}</div>
          {edit && !q.booked && <button className="quiet" onClick={() => setRequestId(q.id)}>{requestId === q.id ? 'Booking below will be for this' : 'Book for this request'}</button>}
        </div>}
        </List>
      </div>
      {edit && <div className="card">
        <h2>Book tests</h2>
        <Form submit="Search" onSubmit={async v => setFound(await api<Row[]>('POST', '/public/search/tests', { q: v.q }))}>
          <Field label="Test name" name="q" minLength={2} required />
        </Form>
        {found && !found.length && <p className="muted">No centre lists that test yet.</p>}
        <ul className="list">{found?.map(t => <li key={t.testId}>
          <strong>{t.name}</strong> · {t.facility}, {t.city} · {rupees(t.priceMinor)} · report in about {t.turnaroundHours} hours
          {t.preparation && <div className="muted">Preparation: {t.preparation}</div>}
          <button className="quiet" disabled={chosen.some(c => c.testId === t.testId) || (!!centre && centre.facilityId !== t.facilityId)}
            onClick={() => setChosen([...chosen, t])}>Add</button>
        </li>)}</ul>
        {centre && <Form submit="Send booking" done="Sent. The centre will confirm." onSubmit={async v => {
          await api('POST', `${base}/lab-orders`, { facilityId: centre.facilityId, testIds: chosen.map(c => c.testId), requestId: requestId || null, homeCollection: home, address: v.address || null, idempotencyKey: key })
          setKey(crypto.randomUUID()); setChosen([]); setRequestId(''); setHome(false); setN(x => x + 1)
        }}>
          <p>{centre.facility}: {chosen.map(c => c.name).join(', ')} · <strong>{rupees(chosen.reduce((s, c) => s + c.priceMinor, 0))}</strong>, paid at the centre</p>
          <button type="button" className="quiet" onClick={() => setChosen([])}>Clear</button>
          <label className="check"><input type="checkbox" checked={home} onChange={e => setHome(e.target.checked)} />Ask for sample collection at home</label>
          {home && <Field label="Address" name="address" minLength={8} maxLength={500} required />}
        </Form>}
      </div>}
      <div className="card">
        <h2>Your bookings and reports</h2>
        <List path={`${base}/lab-orders`} empty="No tests yet." refreshKey={n}>{(o, reload) => <div>
          <strong>{o.facility}</strong> <span className="tag">{pretty(o.status)}</span>
          <div className="muted">{when(o.createdAt)} · {rupees(o.totalMinor)} · {o.phone}{o.accessionNo && ` · sample ${o.accessionNo}`}{o.scheduledFor && ` · expected ${when(o.scheduledFor)}`}</div>
          {o.reason && <div>{o.reason}</div>}
          {o.items.map((i: Row) => <div key={i.id}>
            <Report item={i} fileBase={`${base}/lab-orders/${o.id}`} />
            {!i.report && i.preparation && <div className="muted">Preparation: {i.preparation}</div>}
          </div>)}
          {edit && ['REQUESTED', 'ACCEPTED'].includes(o.status) &&
            <Action danger label="Cancel booking" confirm="Cancel this booking?" run={async () => { await api('POST', `${base}/lab-orders/${o.id}/cancel`); reload() }} />}
        </div>}
        </List>
        <p className="muted">A report is not a diagnosis. Discuss it with your doctor.</p>
      </div>
      <Trend patient={person.id} />
    </>
  )
}
