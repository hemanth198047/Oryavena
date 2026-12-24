import { useState } from 'react'
import { api } from '../api'
import { Action, Field, Form, List, pretty, Problem, Row, Select, useLoad } from '../ui'
import { clock, MODE_NAMES, today } from './Booking'
import { rupees } from '../directory'

const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

function Queue({ list }: { list: Row }) {
  const [date, setDate] = useState(today())
  const [n, setN] = useState(0)
  const base = `/provider/affiliations/${list.id}`
  const refresh = () => setN(x => x + 1)
  return (
    <div className="card">
      <h2>Queue</h2>
      <Field label="Date" type="date" value={date} onChange={e => e.target.value && setDate(e.target.value)} />
      <List key={date} path={`${base}/queue?date=${date}`} empty="No appointments on this date." refreshKey={n}>{a => {
        const act = async (step: string) => { await api('POST', `/provider/appointments/${a.id}/${step}`); refresh() }
        return (
          <div>
            {a.token && <strong>Token {a.token} · </strong>}{a.walkIn ? 'Walk-in' : clock(a.startsAt)} · {a.patient} <span className="tag">{pretty(a.status)}</span>
            {a.mode !== 'IN_PERSON' && <span className="tag">{MODE_NAMES[a.mode]}</span>}
            {a.paymentStatus && <span className="tag">{pretty(a.paymentStatus)}</span>}
            {a.visitDetail && <div>{a.visitDetail}</div>}
            {a.meetingUrl && <div><a href={a.meetingUrl} target="_blank" rel="noreferrer">Open video call</a></div>}
            {a.reason && <div className="muted">{a.reason}</div>}
            <div className="row wrap">
              {a.status === 'BOOKED' && date === today() && <Action label="Arrived" run={() => act('check-in')} />}
              {a.status === 'BOOKED' && new Date(a.startsAt) < new Date() && <Action label="Did not come" confirm="Mark as no-show?" run={() => act('no-show')} />}
              {list.isDoctor && a.status === 'CHECKED_IN' && <Action label="Start" run={() => act('start')} />}
              {list.isDoctor && a.status === 'IN_CONSULTATION' && <Action label="Complete" run={() => act('complete')} />}
              {list.isDoctor && a.mode === 'VIDEO' && ['BOOKED', 'CHECKED_IN', 'IN_CONSULTATION'].includes(a.status) && <Action label="Set video link" run={async () => {
                const url = window.prompt('Paste the https link from your video service', a.meetingUrl ?? 'https://')
                if (!url) return
                await api('PUT', `/provider/appointments/${a.id}/meeting-link`, { url }); refresh()
              }} />}
              {a.mode === 'HOME_VISIT' && !a.onTheWay && ['BOOKED', 'CHECKED_IN'].includes(a.status) && <Action label="On the way" run={() => act('on-the-way')} />}
              {!a.paymentStatus && a.feeMinor > 0 && a.status !== 'CANCELLED' && (['CASH', 'UPI_AT_CLINIC', 'CARD_AT_CLINIC'] as const).map(method =>
                <Action key={method} label={`${{ CASH: 'Cash', UPI_AT_CLINIC: 'UPI', CARD_AT_CLINIC: 'Card' }[method]} received`}
                  confirm={`Record ${rupees(a.feeMinor)} received from ${a.patient}?`}
                  run={async () => { await api('POST', `/provider/appointments/${a.id}/payment-received`, { method }); refresh() }} />)}
              {(a.status === 'BOOKED' || a.status === 'CHECKED_IN') && <Action danger label="Cancel" run={async () => {
                const reason = window.prompt('Reason shown to the patient')
                if (!reason) return
                await api('POST', `/provider/appointments/${a.id}/cancellation`, { reason }); refresh()
              }} />}
            </div>
          </div>)
      }}
      </List>
      <button className="quiet" onClick={refresh}>Refresh</button>
      {date === today() && <>
        <h2>Walk-in</h2>
        <Form submit="Add to queue" done="Added." onSubmit={async (v, f) => { await api('POST', `${base}/walk-ins`, { name: v.name }); f.reset(); refresh() }}>
          <Field label="Patient name" name="name" required maxLength={120} />
        </Form>
      </>}
      <h2>Waiting list for this date</h2>
      <List key={`w${date}`} path={`${base}/waitlist?date=${date}`} empty="Nobody is waiting." refreshKey={n}>{w =>
        <>{w.patient} <span className="tag">{w.status === 'OFFERED' ? 'Time held' : 'Waiting'}</span></>}
      </List>
      <h2>Payments on this date and refunds due</h2>
      <List key={`p${date}`} path={`${base}/payments?date=${date}`} empty="None." refreshKey={n}>{p =>
        <div className="row">
          <div>{p.patient} · {rupees(p.amountMinor)} · {pretty(p.method)} · receipt {p.receiptNo} <span className="tag">{pretty(p.status)}</span></div>
          {p.status === 'REFUND_DUE' && <Action label="Money returned" confirm="Confirm you have returned the money?"
            run={async () => { await api('POST', `/provider/payments/${p.id}/refunded`); refresh() }} />}
        </div>}
      </List>
      <h2>Running late</h2>
      <Form submit="Tell patients" done="Saved." onSubmit={async v => { await api('PUT', `${base}/delay`, { day: date, minutes: Number(v.minutes) }) }}>
        <Field label="Minutes late on the selected date (0 to clear)" name="minutes" type="number" min={0} max={480} required />
      </Form>
    </div>
  )
}

function Hours({ id }: { id: string }) {
  const [n, setN] = useState(0)
  const base = `/provider/affiliations/${id}/rules`
  return (
    <div className="card">
      <h2>Bookable hours (India time)</h2>
      <List path={base} empty="No hours set, so patients cannot book." refreshKey={n}>{(r, again) =>
        <div className="row">
          <div>{DAYS[r.dayOfWeek - 1]} {r.start.slice(0, 5)} to {r.end.slice(0, 5)} · {r.slotMinutes} min each</div>
          <Action danger label="Remove" confirm="Stop new bookings in these hours? Existing bookings stay." run={async () => { await api('DELETE', `${base}/${r.id}`); again() }} />
        </div>}
      </List>
      <Form submit="Add hours" done="Added." onSubmit={async v => {
        await api('POST', base, { dayOfWeek: Number(v.dayOfWeek), start: v.start, end: v.end, slotMinutes: Number(v.slotMinutes) })
        setN(n + 1)
      }}>
        <Select label="Day" name="dayOfWeek" options={DAYS.map((d, i) => [String(i + 1), d] as [string, string])} />
        <Field label="From" name="start" type="time" required />
        <Field label="To" name="end" type="time" required />
        <Field label="Minutes per patient" name="slotMinutes" type="number" min={5} max={180} defaultValue={15} required />
      </Form>
    </div>
  )
}

function Leave() {
  const [n, setN] = useState(0)
  return (
    <div className="card">
      <h2>My leave (all clinics)</h2>
      <List path="/provider/leave" empty="No upcoming leave." refreshKey={n}>{(l, again) =>
        <div className="row"><div>{l.from} to {l.to}</div>
          <Action danger label="Remove" run={async () => { await api('DELETE', `/provider/leave/${l.id}`); again() }} /></div>}
      </List>
      <Form submit="Add leave" done="Saved." onSubmit={async (v, f) => {
        await api('POST', '/provider/leave', { from: v.from, to: v.to, cancelBookings: 'cancel' in v }); f.reset(); setN(n + 1)
      }}>
        <Field label="First day" name="from" type="date" min={today()} required />
        <Field label="Last day" name="to" type="date" min={today()} required />
        <label className="check"><input type="checkbox" name="cancel" />Cancel bookings in this period and notify those patients</label>
      </Form>
    </div>
  )
}

export default function Worklist() {
  const { data, error } = useLoad<Row[]>('/provider/worklists')
  const [chosen, setChosen] = useState('')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const list = data.find(l => l.id === chosen) ?? data[0]
  return (
    <>
      <h1>Clinic desk</h1>
      {!list ? <p className="muted">Nothing to manage. Doctors appear here once linked to a facility; front-desk staff need the receptionist or administrator role.</p> : <>
        <Select label="Doctor and clinic" value={list.id} onChange={e => setChosen(e.target.value)}
          options={data.map(l => [l.id, `${l.doctor} at ${l.facility}`] as [string, string])} />
        <Queue key={`q${list.id}`} list={list} />
        <Hours key={`h${list.id}`} id={list.id} />
        {data.some(l => l.isDoctor) && <Leave />}
      </>}
    </>
  )
}
