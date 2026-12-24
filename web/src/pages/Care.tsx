import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { canEdit, usePerson } from '../person'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'

const ADVICE = 'Home and complementary care do not replace a doctor or emergency care. In an emergency call 112.'
const where = () => new Promise<{ lat: number; lng: number }>((ok, no) => {
  const fail = () => no(new Error('Allow location so we can check the provider visits your area.'))
  if (!navigator.geolocation) return fail()
  navigator.geolocation.getCurrentPosition(p => ok({ lat: p.coords.latitude, lng: p.coords.longitude }), fail)
})

function Therapy({ base, edit }: { base: string; edit: boolean }) {
  const [n, setN] = useState(0)
  const packages = useLoad<Row[]>('/care/packages')
  return (
    <>
      <List path={`${base}/therapy`} empty="No therapy packages yet." refreshKey={n}>{(e, reload) => <div>
        <strong>{e.package}</strong> <span className="tag">{pretty(e.status)}</span>
        <div className="muted">{e.provider} · {pretty(e.discipline)} · {e.therapist ?? 'therapist not assigned yet'} · {e.credits} sessions left{e.expiresAt && ` · use by ${day(e.expiresAt)}`}</div>
        {e.status === 'REQUESTED' && <p>Pay {rupees(e.priceMinor)} at the centre to start.</p>}
        {e.plans[0] && <div><h3>Plan</h3><p>Goals: {e.plans[0].goals}</p>{e.plans[0].precautions && <p><strong>Take care:</strong> {e.plans[0].precautions}</p>}<div className="muted">{e.plans[0].author}, {day(e.plans[0].at)}</div></div>}
        <ul>{e.sessions.map((s: Row) => <li key={s.id}>{when(s.startsAt)} · {pretty(s.mode)} · {pretty(s.status)}
          {s.notes.map((x: Row, k: number) => <div key={k} className="muted">{x.note}</div>)}
          {edit && s.status === 'BOOKED' && <Action danger label="Cancel" confirm={`Cancel this session? Inside ${e.cancelHours} hours of the start it is not returned to your package.`}
            run={async () => { const r = await api<Row>('POST', `${base}/therapy/${e.id}/sessions/${s.id}/cancel`); if (!r.creditReturned) window.alert('Cancelled late: the session was used.'); reload() }} />}
        </li>)}</ul>
        {e.scores.length > 0 && <p className="muted">Measures: {e.scores.map((s: Row) => `${s.measure} ${s.score} (${day(s.at)})`).join(' · ')}</p>}
        {e.exercises.filter((x: Row) => !x.stoppedAt).map((x: Row) => <div key={x.id} className="card">
          <strong>{x.title}</strong> · {x.perDay} times a day<p>{x.instructions}</p>
          {x.log[0] && <div className="muted">Last done {day(x.log[0].doneOn)}, pain {x.log[0].pain}/10</div>}
          {edit && <Form submit="Done today" done="Saved." onSubmit={async v => { await api('POST', `${base}/exercises/${x.id}/log`, { pain: Number(v.pain), note: v.note || null }); reload() }}>
            <Field label="Pain from 0 to 10" name="pain" type="number" min={0} max={10} required />
            <Field label="Note" name="note" maxLength={300} />
          </Form>}
        </div>)}
        {e.refunds.map((r: Row) => <div key={r.id} className="muted">Refund of {rupees(r.amountMinor)} for {r.sessions} sessions: {pretty(r.status)}</div>)}
        {edit && e.credits > 0 && <details><summary>Ask for a refund of unused sessions</summary>
          <Form submit="Ask" done="Sent to the centre." onSubmit={async v => { await api('POST', `${base}/therapy/${e.id}/refund-requests`, { sessions: Number(v.sessions), reason: v.reason }); reload() }}>
            <Field label="Sessions" name="sessions" type="number" min={1} max={e.credits} required />
            <Field label="Reason" name="reason" required maxLength={300} />
          </Form></details>}
      </div>}</List>
      {edit && <div className="card"><h2>Find a package</h2><p className="muted">{ADVICE}</p><Problem error={packages.error} />
        {packages.data && !packages.data.length && <p className="muted">None listed yet.</p>}
        <ul className="list">{packages.data?.map(p => <li key={p.id}>
          <strong>{p.name}</strong> <span className="tag">{pretty(p.discipline)}</span>
          <div className="muted">{p.provider}, {p.city} · {p.sessions} sessions in {p.validityDays} days · {rupees(p.priceMinor)} · free cancellation {p.cancelHours} h before</div>
          <Form submit="Ask to join" done="Requested." onSubmit={async v => { await api('POST', `${base}/therapy`, { packageId: p.id, referral: v.referral || null }); setN(n + 1) }}>
            <Field label="Referred by (optional)" name="referral" maxLength={500} />
          </Form>
        </li>)}</ul>
      </div>}
    </>
  )
}

function Home({ base, edit }: { base: string; edit: boolean }) {
  const [found, setFound] = useState<Row[]>()
  const [at, setAt] = useState<{ lat: number; lng: number }>()
  const [n, setN] = useState(0)
  return (
    <>
      <List path={`${base}/home-visits`} empty="No home visits yet." refreshKey={n}>{(v, reload) => <div>
        <strong>{v.service}</strong> <span className="tag">{pretty(v.status)}</span>
        <div className="muted">{v.provider} · {when(v.wantedAt)} · {rupees(v.feeMinor)}{v.paidAt && ' paid'}{v.worker && ` · ${v.worker}`}</div>
        {v.code && v.status === 'ASSIGNED' && <p className="success">Give this code to the worker only when they are at your door: <code>{v.code}</code></p>}
        {v.declineReason && <p>{v.declineReason}</p>}
        {edit && ['REQUESTED', 'ASSIGNED'].includes(v.status) && <Action danger label="Cancel" confirm="Cancel this visit?" run={async () => { await api('POST', `${base}/home-visits/${v.id}/cancel`); reload() }} />}
      </div>}</List>
      {edit && <div className="card"><h2>Ask for a home visit</h2><p className="muted">{ADVICE} Nursing procedures are not offered here.</p>
        <Action label="Find services near me" run={async () => { const p = await where(); setAt(p); setFound(await api<Row[]>('GET', `/care/home-services?lat=${p.lat.toFixed(2)}&lng=${p.lng.toFixed(2)}`)) }} />
        {found && !found.length && <p>No provider visits this area.</p>}
        {!!found?.length && <Form submit="Request visit" done="Requested. The provider will confirm." onSubmit={async (v, f) => {
          await api('POST', `${base}/home-visits`, { serviceId: v.serviceId, address: v.address, ...at, wantedAt: new Date(v.wantedAt).toISOString(), note: v.note || null, consent: 'consent' in v })
          f.reset(); setN(n + 1)
        }}>
          <Select label="Service" name="serviceId" options={found.map(s => [s.id, `${s.name}, ${s.provider} (${rupees(s.feeMinor)})`] as [string, string])} />
          <Field label="Full address" name="address" required maxLength={500} />
          <Field label="When" name="wantedAt" type="datetime-local" required />
          <Field label="Anything the worker should know" name="note" maxLength={500} />
          <label className="check"><input type="checkbox" name="consent" required />The person receiving care agrees to this visit</label>
        </Form>}
      </div>}
    </>
  )
}

function Equipment({ base, edit }: { base: string; edit: boolean }) {
  const [n, setN] = useState(0)
  const items = useLoad<Row[]>('/care/equipment')
  return (
    <>
      <List path={`${base}/equipment-orders`} empty="No equipment orders." refreshKey={n}>{(o, reload) => <div>
        <strong>{o.item}</strong> <span className="tag">{pretty(o.status)}</span>
        <div className="muted">{o.provider} · {o.kind === 'RENTAL' ? `${day(o.fromDate)} to ${day(o.toDate)}` : 'Purchase'}{o.serial && ` · serial ${o.serial}`}</div>
        <div>{rupees(o.chargeMinor)} + delivery {rupees(o.deliveryMinor)}{o.depositMinor > 0 && ` + deposit ${rupees(o.depositMinor)}`}{o.paidAt ? ' · payment recorded' : ' · pay the supplier'}</div>
        {o.refundMinor != null && <div>Damage {rupees(o.damageMinor)} · deposit to return {rupees(o.refundMinor)}{o.refundedAt ? ' (refunded)' : ' (not yet refunded)'} · {o.note}</div>}
        {edit && o.kind === 'RENTAL' && ['REQUESTED', 'CONFIRMED', 'DELIVERED'].includes(o.status) && <details><summary>Keep it longer</summary>
          <Form submit="Extend" done="Extended. Pay the supplier for the extra days." onSubmit={async v => { await api('POST', `${base}/equipment-orders/${o.id}/extend`, { to: v.to }); reload() }}>
            <Field label="New return date" name="to" type="date" required />
          </Form></details>}
        {edit && !o.paidAt && ['REQUESTED', 'CONFIRMED'].includes(o.status) && <Action danger label="Cancel" confirm="Cancel this order?" run={async () => { await api('POST', `${base}/equipment-orders/${o.id}/cancel`); reload() }} />}
      </div>}</List>
      {edit && <div className="card"><h2>Rent or buy</h2><Problem error={items.error} />
        {items.data && !items.data.length && <p className="muted">Nothing listed yet.</p>}
        <ul className="list">{items.data?.map(m => <li key={m.id}>
          <strong>{m.name}</strong> <span className="tag">{pretty(m.category)}</span> {m.regulated && <span className="tag">Supplier checks before supply</span>}
          <div className="muted">{m.provider}, {m.city} · {m.dailyRentMinor != null && `${rupees(m.dailyRentMinor)} a day`}{m.salePriceMinor != null && ` · buy ${rupees(m.salePriceMinor)}`}{m.depositMinor > 0 && ` · rental deposit ${rupees(m.depositMinor)}`} · {m.free} showing free at {when(m.checkedAt)}</div>
          <details><summary>Order</summary><Form submit="Send order" done="Sent. The supplier will confirm." onSubmit={async v => {
            await api('POST', `${base}/equipment-orders`, { modelId: m.id, kind: v.kind, from: v.from || null, to: v.to || null, address: v.address }); setN(n + 1)
          }}>
            <Select label="Rent or buy" name="kind" options={[...(m.dailyRentMinor != null ? ['RENTAL'] : []), ...(m.salePriceMinor != null ? ['PURCHASE'] : [])]} />
            {m.dailyRentMinor != null && <><Field label="Rent from" name="from" type="date" /><Field label="Return on" name="to" type="date" /></>}
            <Field label="Delivery address" name="address" required maxLength={500} />
          </Form></details>
        </li>)}</ul>
      </div>}
    </>
  )
}

export default function Care() {
  const { person } = usePerson()
  const base = `/patients/${person.id}`
  const [tab, setTab] = useState('Therapy')
  const edit = canEdit(person, 'APPOINTMENTS')
  return (
    <>
      <h1>Therapy, home care and equipment</h1>
      <div className="row wrap">{['Therapy', 'Home visits', 'Equipment'].map(t => <button key={t} className={t === tab ? '' : 'quiet'} onClick={() => setTab(t)}>{t}</button>)}</div>
      {tab === 'Therapy' && <Therapy base={base} edit={edit} />}
      {tab === 'Home visits' && <Home base={base} edit={edit} />}
      {tab === 'Equipment' && <Equipment base={base} edit={edit} />}
    </>
  )
}
