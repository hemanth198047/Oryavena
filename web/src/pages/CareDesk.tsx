import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'

const METHODS = ['CASH', 'UPI', 'CARD', 'BANK']
const post = (path: string, body?: unknown) => api('POST', path, body)

function Pay({ path, reload, reference = true }: { path: string; reload: () => void; reference?: boolean }) {
  return <Form submit="Record payment received" onSubmit={async v => { await post(path, { method: v.method, reference: v.reference || null }); reload() }}>
    <Select label="Paid by" name="method" options={METHODS} />{reference && <Field label="Reference" name="reference" />}
  </Form>
}

function Enrolments({ org, admin }: { org: string; admin: boolean }) {
  const therapists = useLoad<Row[]>(`/therapy/${org}/therapists`)
  return <List path={`/therapy/${org}/enrolments`} empty="No enrolments.">{(e, reload) => <div>
    <strong>{e.patient}</strong> {e.package} <span className="tag">{pretty(e.status)}</span>
    <div className="muted">{e.therapist ?? 'No therapist'} · {e.credits} sessions left{e.expiresAt && ` · expires ${day(e.expiresAt)}`}</div>
    {e.status === 'REQUESTED' && <><p>{rupees(e.priceMinor)} due.</p><Pay path={`/enrolments/${e.id}/payment`} reload={reload} /></>}
    <Form submit="Assign therapist" onSubmit={async v => { await post(`/enrolments/${e.id}/therapist`, v); reload() }}>
      <Select label="Therapist" name="userId" required options={(therapists.data ?? []).filter(t => t.discipline === e.discipline).map(t => [t.userId, t.name] as [string, string])} />
    </Form>
    <ul>{e.sessions.map((s: Row) => <li key={s.id}>{when(s.startsAt)} · {pretty(s.mode)} · {pretty(s.status)}
      {s.status === 'BOOKED' && <Action danger label="Cancel" confirm="Cancel and return the session to the package?" run={async () => { await post(`/therapy-sessions/${s.id}/cancel`); reload() }} />}</li>)}</ul>
    {e.status === 'ACTIVE' && e.therapist && e.credits > 0 && <details><summary>Book a session</summary>
      <Form submit="Book" onSubmit={async v => { await post(`/enrolments/${e.id}/sessions`, { startsAt: new Date(v.startsAt).toISOString(), minutes: Number(v.minutes), mode: v.mode, address: v.address || null }); reload() }}>
        <Field label="Start" name="startsAt" type="datetime-local" required /><Field label="Minutes" name="minutes" type="number" min={15} max={240} defaultValue={45} required />
        <Select label="Where" name="mode" options={['CLINIC', 'HOME']} /><Field label="Address (home sessions)" name="address" />
      </Form></details>}
    {e.refunds.map((r: Row) => <div key={r.id}>Refund {rupees(r.amountMinor)} for {r.sessions} sessions: {r.reason} <span className="tag">{pretty(r.status)}</span>
      {admin && r.status === 'REQUESTED' && <Form submit="Approve: I have paid this refund" onSubmit={async v => { await post(`/package-refunds/${r.id}/decision`, { approve: true, reference: v.reference }); reload() }}>
        <Field label="Refund reference" name="reference" required />
      </Form>}
      {admin && r.status === 'REQUESTED' && <Action danger label="Reject" run={async () => { await post(`/package-refunds/${r.id}/decision`, { approve: false }); reload() }} />}
    </div>)}
  </div>}</List>
}

function Packages({ org, branches }: { org: string; branches: [string, string][] }) {
  const [n, setN] = useState(0)
  return <>
    <List path={`/therapy/${org}/packages`} empty="No packages." refreshKey={n}>{(p, reload) => <div>
      <strong>{p.name}</strong> {pretty(p.discipline)} · {p.sessions} sessions · {rupees(p.priceMinor)} · {p.branch} {!p.active && <span className="tag">Withdrawn</span>}
      {p.active && <Action label="Withdraw" run={async () => { await post(`/therapy/${org}/packages/${p.id}/withdraw`); reload() }} />}
    </div>}</List>
    <Form submit="Add package" onSubmit={async (v, f) => {
      await post(`/therapy/${org}/packages`, { ...v, sessions: Number(v.sessions), validityDays: Number(v.validityDays), price: Math.round(Number(v.price) * 100), cancelHours: Number(v.cancelHours) }); f.reset(); setN(n + 1)
    }}>
      <Select label="Branch" name="branchId" options={branches} />
      <Field label="Name" name="name" required />
      <Select label="Discipline" name="discipline" options={['PHYSIOTHERAPY', 'OCCUPATIONAL', 'SPEECH', 'MENTAL_HEALTH', 'NUTRITION', 'YOGA_NATUROPATHY', 'AYURVEDA']} />
      <Field label="Sessions" name="sessions" type="number" min={1} max={100} required />
      <Field label="Valid for days" name="validityDays" type="number" min={1} max={730} required />
      <Field label="Price in rupees" name="price" type="number" min={0} required />
      <Field label="Free cancellation, hours before" name="cancelHours" type="number" min={0} max={168} defaultValue={24} required />
    </Form>
  </>
}

function Visits({ org }: { org: string }) {
  const workers = useLoad<Row[]>(`/therapy/${org}/therapists`)
  return <List path={`/home-care/${org}/visits`} empty="No visit requests.">{(v, reload) => <div>
    <strong>{v.patient}</strong> {v.service} <span className="tag">{pretty(v.status)}</span>
    <div className="muted">{when(v.wantedAt)} · {v.worker ?? 'not assigned'} · {rupees(v.feeMinor)}{v.paidAt && ' paid'}{v.checkedInAt && ` · in ${when(v.checkedInAt)}`}{v.checkedOutAt && ` · out ${when(v.checkedOutAt)}`}</div>
    {['REQUESTED', 'ASSIGNED'].includes(v.status) && <>
      <Form submit="Assign" onSubmit={async f => { await post(`/home-visits/${v.id}/assign`, f); reload() }}>
        <Select label="Worker" name="userId" required options={(workers.data ?? []).filter(w => w.discipline === v.kind).map(w => [w.userId, w.name] as [string, string])} />
      </Form>
      <Action danger label="Decline" run={async () => { const text = window.prompt('Reason shown to the patient'); if (text) { await post(`/home-visits/${v.id}/decline`, { text }); reload() } }} />
    </>}
    {v.status === 'COMPLETED' && !v.paidAt && <Pay path={`/home-visits/${v.id}/payment`} reload={reload} reference={false} />}
    {v.incidents.map((i: Row) => <div key={i.id} className={i.urgent && !i.resolution ? 'error' : ''}>{i.urgent && 'URGENT · '}{i.detail} ({when(i.at)}) {i.resolution ? `→ ${i.resolution}`
      : <Action label="Resolve" run={async () => { const text = window.prompt('What was done'); if (text) { await post(`/visit-incidents/${i.id}/resolve`, { text }); reload() } }} />}</div>)}
  </div>}</List>
}

function Services({ org, branches }: { org: string; branches: [string, string][] }) {
  const [n, setN] = useState(0)
  return <>
    <List path={`/home-care/${org}/services`} empty="No home services." refreshKey={n}>{s => <div><strong>{s.name}</strong> {pretty(s.kind)} · {rupees(s.feeMinor)} · within {s.radiusKm} km</div>}</List>
    <Form submit="Add service" onSubmit={async (v, f) => {
      await post(`/home-care/${org}/services`, { ...v, fee: Math.round(Number(v.fee) * 100), baseLat: Number(v.baseLat), baseLng: Number(v.baseLng), radiusKm: Number(v.radiusKm) }); f.reset(); setN(n + 1)
    }}>
      <Select label="Branch" name="branchId" options={branches} />
      <Select label="Kind" name="kind" options={['PHYSIOTHERAPY', 'OCCUPATIONAL', 'SPEECH', 'ELDER_COMPANION']} />
      <Field label="Name" name="name" required /><Field label="Fee in rupees" name="fee" type="number" min={0} required />
      <Field label="Base latitude" name="baseLat" type="number" step="any" required /><Field label="Base longitude" name="baseLng" type="number" step="any" required />
      <Field label="Visit radius (km)" name="radiusKm" type="number" min={1} max={100} required />
    </Form>
  </>
}

function Orders({ org, admin }: { org: string; admin: boolean }) {
  const models = useLoad<Row[]>(`/equipment/${org}/models`)
  return <List path={`/equipment/${org}/orders`} empty="No orders.">{(o, reload) => {
    const act = async (step: string, body?: unknown) => { await post(`/equipment-orders/${o.id}/${step}`, body); reload(); models.reload() }
    const free = models.data?.find(m => m.id === o.modelId)?.units.filter((u: Row) => u.condition === 'AVAILABLE') ?? []
    return <div>
      <strong>{o.item}</strong> {o.patient} <span className="tag">{pretty(o.status)}</span> {o.overdue && <span className="tag">Overdue</span>}
      <div className="muted">{pretty(o.kind)}{o.kind === 'RENTAL' && ` ${day(o.fromDate)} to ${day(o.toDate)}`} · {rupees(o.chargeMinor)} + delivery {rupees(o.deliveryMinor)} + deposit {rupees(o.depositMinor)}{o.serial && ` · ${o.serial}`}</div>
      {o.address && <div>{o.address}</div>}
      {o.status === 'REQUESTED' && <Form submit="Confirm with this unit" onSubmit={v => act('confirm', { unitId: v.unitId, checkNote: v.checkNote || null })}>
        <Select label="Unit" name="unitId" required options={free.map((u: Row) => [u.id, u.serial] as [string, string])} />
        {o.regulated && <Field label="Regulated device: what was checked" name="checkNote" required />}
      </Form>}
      {['CONFIRMED', 'DELIVERED'].includes(o.status) && !o.paidAt && <Pay path={`/equipment-orders/${o.id}/payment`} reload={reload} />}
      {o.status === 'CONFIRMED' && o.paidAt && <Action label="Delivered" run={() => act('delivered')} />}
      {o.status === 'DELIVERED' && o.kind === 'RENTAL' && <Action label="Returned" run={() => act('returned')} />}
      {o.status === 'RETURNED' && o.damageMinor == null && <Form submit="Record inspection" onSubmit={v => act('inspection', { damage: Math.round(Number(v.damage) * 100), note: v.note })}>
        <Field label="Damage charge in rupees" name="damage" type="number" min={0} defaultValue={0} required /><Field label="Condition found" name="note" required />
      </Form>}
      {o.status === 'RETURNED' && o.refundMinor > 0 && (admin ? <Form submit="I have refunded the deposit" onSubmit={v => act('deposit-refund', v)}>
        <Field label={`Reference for ${rupees(o.refundMinor)}`} name="reference" required />
      </Form> : <p>Deposit of {rupees(o.refundMinor)} awaits an administrator.</p>)}
      {['REQUESTED', 'CONFIRMED'].includes(o.status) && !o.paidAt && <Action danger label="Decline" run={async () => { const text = window.prompt('Reason'); if (text) await act('decline', { text }) }} />}
    </div>
  }}</List>
}

function Items({ org, admin, branches }: { org: string; admin: boolean; branches: [string, string][] }) {
  const [n, setN] = useState(0)
  return <>
    <List path={`/equipment/${org}/models`} empty="No items." refreshKey={n}>{(m, reload) => <div>
      <strong>{m.name}</strong> {pretty(m.category)} {m.dailyRentMinor != null && ` · ${rupees(m.dailyRentMinor)} a day`}{m.salePriceMinor != null && ` · sale ${rupees(m.salePriceMinor)}`}
      <ul>{m.units.map((u: Row) => <li key={u.id}>{u.serial} <span className="tag">{u.out ? 'With patient' : pretty(u.condition)}</span>
        {!u.out && u.condition !== 'SOLD' && <Form submit="Update" onSubmit={async v => { await post(`/equipment-units/${u.id}/condition`, v); reload() }}>
          <Select label="Condition" name="condition" options={['AVAILABLE', 'CLEANING', 'MAINTENANCE', 'RETIRED']} defaultValue={u.condition} /><Field label="What was done" name="note" required />
        </Form>}</li>)}</ul>
      {admin && <Form submit="Add unit" onSubmit={async (v, f) => { await post(`/equipment-models/${m.id}/units`, v); f.reset(); reload() }}><Field label="Serial number" name="serial" required /></Form>}
    </div>}</List>
    {admin && <details><summary>Add an item</summary><Form submit="Add item" onSubmit={async (v, f) => {
      const money = (x: string) => (x ? Math.round(Number(x) * 100) : null)
      await post(`/equipment/${org}/models`, { branchId: v.branchId, name: v.name, category: v.category, description: v.description || null, dailyRent: money(v.dailyRent), salePrice: money(v.salePrice),
        deposit: money(v.deposit) ?? 0, deliveryFee: money(v.deliveryFee) ?? 0, regulated: 'regulated' in v }); f.reset(); setN(n + 1)
    }}>
      <Select label="Branch" name="branchId" options={branches} /><Field label="Name" name="name" required />
      <Select label="Category" name="category" options={['WHEELCHAIR', 'HOSPITAL_BED', 'WALKING_AID', 'BP_MONITOR', 'GLUCOSE_MONITOR', 'REHABILITATION', 'OTHER']} />
      <Field label="Description" name="description" /><Field label="Rent per day (rupees)" name="dailyRent" type="number" min={1} /><Field label="Sale price (rupees)" name="salePrice" type="number" min={1} />
      <Field label="Deposit (rupees)" name="deposit" type="number" min={0} /><Field label="Delivery fee (rupees)" name="deliveryFee" type="number" min={0} />
      <label className="check"><input type="checkbox" name="regulated" />Regulated medical device</label>
    </Form></details>}
  </>
}

function Desk({ org }: { org: Row }) {
  const admin = /ORG_ADMIN|BRANCH_ADMIN/.test(org.roles)
  const branches = useLoad<Row[]>(`/organizations/${org.id}/branches`)
  const options = (branches.data ?? []).map(b => [b.id, b.name] as [string, string])
  const therapy = ['THERAPY', 'CLINIC', 'HOSPITAL'].includes(org.type)
  const tabs = [...(therapy ? ['Enrolments', ...(admin ? ['Packages'] : [])] : []), ...(org.type === 'HOMECARE' || therapy ? ['Home visits', ...(admin ? ['Home services'] : [])] : []),
    ...(['HOMECARE', 'PHARMACY', 'HOSPITAL'].includes(org.type) ? ['Equipment orders', 'Equipment items'] : [])]
  const [tab, setTab] = useState(tabs[0])
  return <>
    <Problem error={branches.error} />
    <div className="row wrap">{tabs.map(t => <button key={t} className={t === tab ? '' : 'quiet'} onClick={() => setTab(t)}>{t}</button>)}</div>
    <div className="card">
      {tab === 'Enrolments' && <Enrolments org={org.id} admin={admin} />}
      {tab === 'Packages' && <Packages org={org.id} branches={options} />}
      {tab === 'Home visits' && <Visits org={org.id} />}
      {tab === 'Home services' && <Services org={org.id} branches={options} />}
      {tab === 'Equipment orders' && <Orders org={org.id} admin={admin} />}
      {tab === 'Equipment items' && <Items org={org.id} admin={admin} branches={options} />}
    </div>
  </>
}

export default function CareDesk() {
  const { data, error } = useLoad<Row[]>('/organizations')
  const [chosen, setChosen] = useState('')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const mine = data.filter(o => o.status === 'ACTIVE' && /ORG_ADMIN|BRANCH_ADMIN|RECEPTIONIST/.test(o.roles) && ['THERAPY', 'HOMECARE', 'CLINIC', 'HOSPITAL', 'PHARMACY'].includes(o.type))
  const org = mine.find(o => o.id === chosen) ?? mine[0]
  if (!org) return <><h1>Care desk</h1><p className="muted">For staff of an approved therapy, home care or equipment provider.</p></>
  return <>
    <h1>Care desk</h1>
    <Select label="Organization" value={org.id} onChange={e => setChosen(e.target.value)} options={mine.map(o => [o.id, o.name] as [string, string])} />
    <Desk key={org.id} org={org} />
  </>
}
