import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'
import Chart, { useChart } from './Chart'
import Incoming from './Incoming'
import { Housekeeping, Incidents, Rota, Supplies, Theatre, Visitors } from './Operations'

const CATEGORIES = ['GENERAL', 'SEMI_PRIVATE', 'PRIVATE', 'HDU', 'ICU']

export function Bill({ bill }: { bill: Row }) {
  return (
    <ul>
      {bill.bedDays.map((l: Row) => <li key={l.ward + l.rate}>{l.ward}: {l.days} day(s) × {rupees(l.rate)}</li>)}
      {bill.entries.map((e: Row, k: number) => <li key={k}>{day(e.at)} · {pretty(e.kind)}: {e.description} · {rupees(e.amountMinor)}</li>)}
      <li><strong>Total {rupees(bill.totalMinor)} · deposits {rupees(bill.depositsMinor)} · {bill.balanceMinor < 0 ? `refund due ${rupees(-bill.balanceMinor)}` : `to pay ${rupees(bill.balanceMinor)}`}</strong></li>
    </ul>
  )
}

function Billing({ base, id }: { base: string; id: string }) {
  const { data, error, reload } = useLoad<Row>(`${base}/admissions/${id}/bill`)
  return (
    <>
      <Problem error={error} />
      {data && <Bill bill={data} />}
      <Form submit="Add to bill" onSubmit={async (v, f) => { await api('POST', `${base}/admissions/${id}/ledger`, { kind: v.kind, description: v.description, amount: Math.round(Number(v.amount) * 100) }); f.reset(); reload() }}>
        <Select label="Entry" name="kind" options={[['CHARGE', 'Charge'], ['DEPOSIT', 'Deposit received'], ['ADJUSTMENT', 'Adjustment (may be negative)']]} />
        <Field label="Description" name="description" maxLength={200} required />
        <Field label="Amount (₹)" name="amount" type="number" step="0.01" required />
      </Form>
    </>
  )
}

function AdmissionList({ base, can }: { base: string; can: Row }) {
  const [n, setN] = useState(0)
  const refresh = () => setN(x => x + 1)
  const board = useLoad<Row[]>(can.desk ? `${base}/board` : '/hospital/facilities')
  const doctors = useLoad<Row[]>(can.desk ? `${base}/doctors` : '/hospital/facilities')
  const nurses = useLoad<Row[]>(can.desk ? `${base}/nurses` : '/hospital/facilities')
  const free: [string, string][] = can.desk ? (board.data ?? []).flatMap(w => (w.beds ?? []).filter((b: Row) => b.state === 'AVAILABLE')
    .map((b: Row) => [b.id, `${w.name} ${b.label} (${pretty(w.category)}, ${rupees(w.dailyRateMinor)}/day)`] as [string, string])) : []
  const changed = () => { refresh(); board.reload() }
  return (
    <>
      {can.desk && <details className="card"><summary>Register a patient or open an admission</summary>
        <Form submit="Register" onSubmit={async (v, f) => {
          const r = await api<Row>('POST', `${base}/registrations`, { code: v.code }); f.reset()
          window.alert(`${r.name} registered. Hospital number ${r.localNo}`)
        }}>
          <Field label="Code shown in the patient's app (Hospital stays)" name="code" required />
        </Form>
        <Form submit="Open admission" done="Opened." onSubmit={async (v, f) => { await api('POST', `${base}/admissions`, { ...v, expectedDays: Number(v.expectedDays) }); f.reset(); refresh() }}>
          <Field label="Hospital number" name="localNo" required />
          <Select label="Attending doctor" name="affiliationId" required options={[['', 'Choose'], ...(doctors.data ?? []).map(d => [d.affiliationId, d.name] as [string, string])]} />
          <Select label="Priority" name="priority" options={['ROUTINE', 'URGENT', 'EMERGENCY']} />
          <Select label="Ward type" name="category" options={CATEGORIES} />
          <Field label="Expected days" name="expectedDays" type="number" min={1} max={365} defaultValue={1} required />
        </Form>
      </details>}
      <div className="card">
        <h2>Admissions</h2>
        <button className="quiet" onClick={changed}>Refresh</button>
        <List path={`${base}/admissions`} empty="None." refreshKey={n}>{a => {
          const act = async (step: string, body: unknown = {}) => { await api('POST', `${base}/admissions/${a.id}/${step}`, body); changed() }
          const open = ['REQUESTED', 'APPROVED', 'ADMITTED'].includes(a.status)
          return (
            <div>
              <strong>{a.patient}</strong> {a.localNo} <span className="tag">{pretty(a.status)}</span> {a.priority !== 'ROUTINE' && <span className="tag">{pretty(a.priority)}</span>}
              <div className="muted">{a.doctor} · {pretty(a.category)} · {a.expectedDays} day(s) · {when(a.admittedAt ?? a.createdAt)}
                {a.estimateMinor != null && ` · estimate ${rupees(a.estimateMinor)}`}{a.bed && ` · ${a.bed.ward} ${a.bed.label}${a.bed.kind === 'RESERVED' ? ` held until ${when(a.bed.reservedUntil)}` : ''}`}</div>
              {can.desk && <>
                {a.status === 'REQUESTED' && <Form submit="Accept with estimate" onSubmit={v => act('approve', { estimate: Math.round(Number(v.estimate) * 100), note: v.note || null })}>
                  <Field label="Estimated cost (₹)" name="estimate" type="number" step="0.01" min={0} required />
                  <Field label="What it covers" name="note" maxLength={500} />
                </Form>}
                {open && <Form submit={a.status === 'ADMITTED' ? 'Move patient' : 'Use this bed'} onSubmit={async (v, f) => {
                  const step = a.status === 'ADMITTED' ? 'transfer' : (f.elements.namedItem('hold') as HTMLInputElement | null)?.checked ? 'reserve' : 'admit'
                  await act(step, { bedId: v.bedId })
                }}>
                  <Select label="Free bed" name="bedId" required options={[['', 'Choose'], ...free]} />
                  {a.status === 'APPROVED' && <label className="check"><input type="checkbox" name="hold" />Only hold it for now</label>}
                </Form>}
                {a.status === 'ADMITTED' && <Form submit="Assign nurse" done="Assigned." onSubmit={v => api('POST', `${base}/admissions/${a.id}/care-team`, { userId: v.userId })}>
                  <Select label="Nurse" name="userId" required options={[['', 'Choose'], ...(nurses.data ?? []).map(x => [x.userId, x.name] as [string, string])]} />
                </Form>}
                <div className="row wrap">
                  {a.status === 'ADMITTED' && (a.summarySigned
                    ? <Action label="Discharge" confirm={`Discharge ${a.patient} now?`} run={() => act('discharge')} />
                    : <span className="muted">Waiting for the doctor to sign the discharge summary.</span>)}
                  {['REQUESTED', 'APPROVED'].includes(a.status) && <Action danger label="Decline" run={async () => {
                    const reason = window.prompt('Reason shown to the patient'); if (reason) await act('decline', { reason })
                  }} />}
                </div>
              </>}
              {can.billing && ['APPROVED', 'ADMITTED', 'DISCHARGED'].includes(a.status) && <details><summary>Bill</summary><Billing base={base} id={a.id} /></details>}
            </div>)
        }}
        </List>
      </div>
    </>
  )
}

function Board({ base }: { base: string }) {
  const { data, error, reload } = useLoad<Row[]>(`${base}/board`)
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  return (
    <>
      {!data.length && <p className="muted">No wards yet.</p>}
      {data.map(w => <div className="card" key={w.id}>
        <h2>{w.name}</h2>
        <p className="muted">{pretty(w.category)}{w.department && ` · ${w.department}`} · {w.beds.filter((b: Row) => b.state === 'AVAILABLE').length} of {w.beds.length} free</p>
        <ul className="list">{w.beds.map((b: Row) => <li key={b.id}>
          <strong>{b.label}</strong> <span className="tag">{pretty(b.state)}</span> {b.patient && `${b.patient} ${b.localNo}`}
          {['AVAILABLE', 'CLEANING', 'OUT_OF_SERVICE'].includes(b.state) && <span className="row wrap">
            {['AVAILABLE', 'CLEANING', 'OUT_OF_SERVICE'].filter(s => s !== b.state).map(s =>
              <Action key={s} label={`Mark ${pretty(s).toLowerCase()}`} run={async () => { await api('PUT', `${base}/beds/${b.id}/state`, { state: s }); reload() }} />)}
          </span>}
        </li>)}</ul>
      </div>)}
    </>
  )
}

function Setup({ base }: { base: string }) {
  const departments = useLoad<Row[]>(`${base}/departments`)
  const wards = useLoad<Row[]>(`${base}/board`)
  return (
    <div className="card">
      <h2>Departments</h2>
      <p>{departments.data?.map(d => d.name).join(', ') || 'None yet.'}</p>
      <Form submit="Add department" onSubmit={async (v, f) => { await api('POST', `${base}/departments`, v); f.reset(); departments.reload() }}>
        <Field label="Department name" name="name" required />
      </Form>
      <h2>Wards</h2>
      <Form submit="Add ward" done="Added." onSubmit={async (v, f) => {
        await api('POST', `${base}/wards`, { name: v.name, category: v.category, departmentId: v.departmentId || null, dailyRate: Math.round(Number(v.rate) * 100) }); f.reset(); wards.reload()
      }}>
        <Field label="Ward name" name="name" required />
        <Select label="Type" name="category" options={CATEGORIES} />
        <Select label="Department" name="departmentId" options={[['', 'None'], ...(departments.data ?? []).map(d => [d.id, d.name] as [string, string])]} />
        <Field label="Charge per day (₹)" name="rate" type="number" step="0.01" min={0} required />
      </Form>
      <h2>Beds</h2>
      <Form submit="Add bed" done="Added." onSubmit={async (v, f) => { await api('POST', `${base}/wards/${v.wardId}/beds`, { label: v.label }); (f.elements.namedItem('label') as HTMLInputElement).value = ''; wards.reload() }}>
        <Select label="Ward" name="wardId" required options={[['', 'Choose'], ...(wards.data ?? []).map(w => [w.id, `${w.name} (${w.beds.length} beds)`] as [string, string])]} />
        <Field label="Bed label" name="label" required />
      </Form>
    </div>
  )
}

function MyPatients({ base }: { base: string }) {
  const { chart, openChart, closeChart } = useChart()
  if (chart) return <Chart id={chart} back={closeChart} />
  return (
    <div className="card">
      <h2>Patients assigned to you</h2>
      <List path={`${base}/my-patients`} empty="None.">{p => <div>
        <strong>{p.patient}</strong> {p.bed && <span className="tag">{p.bed.ward} {p.bed.label}</span>}
        <div className="muted">{p.dateOfBirth && `born ${day(p.dateOfBirth)} · `}{p.doctor}</div>
        {p.reason && <div>Admitted for: {p.reason}</div>}
        <div>Allergies recorded: {p.allergies.join(', ') || 'none recorded (ask)'}</div>
        <button className="quiet" onClick={() => openChart(p.id)}>Open chart</button>
      </div>}
      </List>
    </div>
  )
}

export default function Hospital() {
  const { data, error } = useLoad<Row[]>('/hospital/facilities')
  const [chosen, setChosen] = useState('')
  const [tab, setTab] = useState('Admissions')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const f = data.find(x => x.id === chosen) ?? data[0]
  if (!f) return <><h1>Hospital</h1><p className="muted">Nothing to manage. A verified hospital listing and a staff role in it are needed.</p></>
  const base = `/hospital/${f.id}`
  const tabs = [...(f.desk || f.billing ? ['Admissions'] : []), ...(f.nurse ? ['My patients'] : []),
    ...(f.desk ? ['Incoming', 'Bed board', 'Theatre', 'Shifts', 'Visitors', 'Supplies', 'Housekeeping'] : []), 'Incidents', ...(f.setup ? ['Setup'] : [])]
  const view = tabs.includes(tab) ? tab : tabs[0]
  return (
    <>
      <h1>Hospital</h1>
      <Select label="Hospital" value={f.id} onChange={e => setChosen(e.target.value)} options={data.map(x => [x.id, `${x.name}, ${x.city}`] as [string, string])} />
      <div className="row wrap">{tabs.map(t => <button key={t} className={view === t ? '' : 'quiet'} onClick={() => setTab(t)}>{t}</button>)}</div>
      <div key={f.id + view}>
        {view === 'Admissions' && <AdmissionList base={base} can={f} />}
        {view === 'My patients' && <MyPatients base={base} />}
        {view === 'Incoming' && <Incoming base={base} />}
        {view === 'Bed board' && <Board base={base} />}
        {view === 'Theatre' && <Theatre base={base} setup={f.setup} />}
        {view === 'Shifts' && <Rota base={base} setup={f.setup} />}
        {view === 'Visitors' && <Visitors base={base} />}
        {view === 'Supplies' && <Supplies base={base} setup={f.setup} />}
        {view === 'Housekeeping' && <Housekeeping base={base} />}
        {view === 'Incidents' && <Incidents base={base} review={f.setup} />}
        {view === 'Setup' && <Setup base={base} />}
      </div>
    </>
  )
}
