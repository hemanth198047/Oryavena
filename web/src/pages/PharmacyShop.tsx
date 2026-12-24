import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { canEdit, has, usePerson } from '../person'
import { Action, Field, Form, List, pretty, Problem, Row, useLoad, when } from '../ui'

export const Lines = ({ lines }: { lines: Row[] }) => <ul>{lines.map(l => <li key={l.productId}>
  {l.quantity} × {l.name} {l.strength} ({l.form}) at {rupees(l.unitPriceMinor)}
  {l.substitute && <div className="error">Different from what was prescribed: {l.note}. Check with your doctor if unsure.</div>}
  {!l.substitute && l.note && <div className="muted">{l.note}</div>}
</li>)}</ul>

const newKey = () => crypto.randomUUID()

/** Send one prescription to one pharmacy. */
export function OrderPrescription({ rxId, done }: { rxId: string; done: () => void }) {
  const { person } = usePerson()
  const base = `/patients/${person.id}`
  const { data, error } = useLoad<Row[]>(`${base}/prescriptions/${rxId}/pharmacies`)
  const [delivery, setDelivery] = useState(false)
  const [address, setAddress] = useState('')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  if (!data.length) return <p className="muted">No pharmacy is listed yet.</p>
  return (
    <div className="card">
      <label className="check"><input type="checkbox" checked={delivery} onChange={e => setDelivery(e.target.checked)} />Deliver to me (pay the pharmacy)</label>
      {delivery && <Field label="Delivery address" value={address} maxLength={500} onChange={e => setAddress(e.target.value)} />}
      <p className="muted">The pharmacy will see this prescription and your name, not your visit notes.</p>
      <ul className="list">{data.map(p => <li key={p.id}>
        {p.name}, {p.city} <span className="muted">{p.matched} of {p.items} appear in stock</span>
        <Action label="Send" confirm={`Send this prescription to ${p.name}?`} run={async () => {
          await api('POST', `${base}/pharmacy-orders`, { facilityId: p.id, prescriptionId: rxId, delivery, address: delivery ? address : null, idempotencyKey: newKey() })
          done()
        }} />
      </li>)}</ul>
    </div>
  )
}

export default function PharmacyShop() {
  const { person } = usePerson()
  const [found, setFound] = useState<Row[]>()
  const [n, setN] = useState(0)
  if (!has(person, 'HEALTH')) return <p className="muted">Pharmacy orders are not shared with you.</p>
  const base = `/patients/${person.id}/pharmacy-orders`
  const edit = canEdit(person, 'HEALTH')
  return (
    <>
      <h1>Pharmacy</h1>
      <p className="muted">To order prescribed medicines, open the prescription under Visits. Payment is made to the pharmacy.</p>
      <div className="card">
        <h2>My orders</h2>
        <List path={base} empty="No orders yet." refreshKey={n}>{(o, again) => {
          const act = async (step: string) => { await api('POST', `${base}/${o.id}/${step}`); again() }
          return (
            <div>
              <strong>{o.facility}</strong> <span className="tag">{pretty(o.status)}</span>
              <div className="muted">{when(o.createdAt)} · {o.prescription ? 'Prescription' : 'Over the counter'} · {o.delivery ? 'Delivery' : 'Collect'}{o.totalMinor != null && ` · ${rupees(o.totalMinor)}`}</div>
              <Lines lines={o.lines} />
              {o.reason && <div className="muted">{o.reason}</div>}
              {o.handoverCode && <p>Delivery code <strong>{o.handoverCode}</strong>. Give it only when you receive the medicines.</p>}
              <div className="row wrap">
                {edit && o.status === 'QUOTED' && <Action label="Accept price" confirm="Accept these items and price?" run={() => act('confirm')} />}
                {edit && ['REQUESTED', 'QUOTED', 'CONFIRMED', 'READY'].includes(o.status) && <Action danger label="Cancel order" confirm="Cancel this order?" run={() => act('cancel')} />}
                <a href={`tel:${o.phone}`}>Call pharmacy</a>
              </div>
            </div>)
        }}
        </List>
      </div>
      <div className="card">
        <h2>Find a medicine</h2>
        <Form submit="Search" onSubmit={async v => setFound(await api<Row[]>('POST', '/public/search/medicines', { q: v.q }))}>
          <Field label="Medicine or ingredient name" name="q" required minLength={3} maxLength={100} />
        </Form>
        {found?.length === 0 && <p className="muted">No listed pharmacy shows it in stock.</p>}
        <ul className="list">{found?.map(p => <li key={p.productId}>
          <strong>{p.name}</strong> {p.strength} · {p.genericName} · {rupees(p.priceMinor)}
          <div className="muted">{p.facility}, {p.city} · <a href={`tel:${p.phone}`}>{p.phone}</a></div>
          {p.category === 'OTC' ? edit && <Action label="Order one to collect" confirm={`Ask ${p.facility} for 1 × ${p.name}?`} run={async () => {
            await api('POST', base, { facilityId: p.facilityId, delivery: false, idempotencyKey: newKey(), items: [{ productId: p.productId, quantity: 1 }] })
            setN(x => x + 1)
          }} /> : <span className="tag">Needs a prescription</span>}
        </li>)}</ul>
      </div>
    </>
  )
}
