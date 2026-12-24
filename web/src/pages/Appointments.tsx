import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { rupees } from '../directory'
import { canEdit, has, usePerson } from '../person'
import { Action, day, Field, Form, List, pretty, Row, Select, useLoad, when } from '../ui'
import { MODE_NAMES, SlotPicker } from './Booking'
import Waiting from './Waiting'

export default function Appointments() {
  const { person } = usePerson()
  const [n, setN] = useState(0)
  const [moving, setMoving] = useState('')
  const { data: options } = useLoad<Row>('/public/payments/options')
  if (!has(person, 'APPOINTMENTS')) return <p className="muted">Appointments are not shared with you.</p>
  const base = `/patients/${person.id}/appointments`
  const edit = canEdit(person, 'APPOINTMENTS')
  return (
    <>
      <h1>Appointments</h1>
      <p><Link to="/find">Find a doctor and book</Link></p>
      <Waiting base={`/patients/${person.id}`} edit={edit} onBooked={() => setN(x => x + 1)} />
      <div className="card">
        <List path={base} empty="No appointments yet." refreshKey={n}>{(a, again) => {
          const upcoming = a.status === 'BOOKED' && new Date(a.startsAt) > new Date()
          const act = async (step: string, body?: unknown) => { await api('POST', `${base}/${a.id}/${step}`, body); again() }
          return (
            <div>
              <strong><Link to={`/doctors/${a.doctorId}`}>{a.doctor}</Link></strong> <span className="tag">{pretty(a.status)}</span>
              <div>{when(a.startsAt)} · {a.facility} · {MODE_NAMES[a.mode]} · {rupees(a.feeMinor)}
                {a.paymentStatus && <span className="tag">{a.paymentStatus === 'PENDING' ? 'Payment not finished' : pretty(a.paymentStatus)}</span>}</div>
              {a.visitDetail && <div className="muted">{a.visitDetail}</div>}
              {a.meetingUrl ? <p><a href={a.meetingUrl} target="_blank" rel="noreferrer">Join the video call</a> <span className="muted">(opens a service outside Oryavena)</span></p>
                : a.mode === 'VIDEO' && upcoming && <div className="muted">The video link appears here 15 minutes before, once the doctor adds it.</div>}
              {a.onTheWayAt && a.status === 'BOOKED' && <p>The visit is on the way.</p>}
              {a.reason && <div className="muted">Reason: {a.reason}</div>}
              {a.cancelReason && <div className="muted">Cancelled by {a.cancelledBy === 'PROVIDER' ? 'the provider' : 'you or your family'}: {a.cancelReason}</div>}
              {a.status === 'CHECKED_IN' && <p>Token {a.token} · {a.ahead} ahead of you{a.delayMinutes > 0 && ` · running about ${a.delayMinutes} min late`} <Action label="Refresh" run={async () => again()} /></p>}
              {a.status !== 'CHECKED_IN' && upcoming && a.delayMinutes > 0 && <div>Running about {a.delayMinutes} min late</div>}
              {edit && <div className="row wrap">
                {a.status === 'BOOKED' && <Action label="I have arrived" run={() => act('check-in')} />}
                {upcoming && <button className="quiet" onClick={() => setMoving(moving === a.id ? '' : a.id)}>Change time</button>}
                {(upcoming || a.status === 'CHECKED_IN') && <Action danger label="Cancel" confirm="Cancel this appointment?" run={() => act('cancel', { reason: null })} />}
                {edit && options?.online && (upcoming || a.status === 'CHECKED_IN') && a.feeMinor > 0 && (!a.paymentStatus || a.paymentStatus === 'PENDING') &&
                  <Action label={options.sandbox ? 'Pay (test mode, no money moves)' : 'Pay online'} run={async () => {
                    const order = await api<Row>('POST', `${base}/${a.id}/payment`)
                    if (options.sandbox) {
                      const success = window.confirm('TEST MODE. No money moves.\nOK = simulate success, Cancel = simulate failure.')
                      await api('POST', `/patients/${person.id}/payments/${order.id}/sandbox`, { success })
                    }
                    again()
                  }} />}
                <a href={`tel:${a.phone}`}>Call clinic</a>
              </div>}
              {moving === a.id && <SlotPicker affiliationId={a.affiliationId} mode={a.mode} label="Move to" onPick={async startsAt => {
                await api('POST', `${base}/${a.id}/reschedule`, { startsAt, idempotencyKey: crypto.randomUUID() })
                setMoving(''); setN(x => x + 1)
              }} />}
              {a.status === 'COMPLETED' && !a.reviewed && person.relation !== 'DELEGATE' && <details><summary>Review this visit</summary>
                <Form submit="Send review" onSubmit={async v => { await act('review', { rating: Number(v.rating), comment: v.comment }) }}>
                  <Select label="Rating" name="rating" options={['5', '4', '3', '2', '1'].map(r => [r, `${r} out of 5`] as [string, string])} />
                  <Field label="Comment (shown without your name; leave out health details)" name="comment" maxLength={1000} />
                </Form>
              </details>}
              {a.reviewed && <div className="muted">Review sent.</div>}
            </div>)
        }}
        </List>
      </div>
      <details className="card"><summary>Receipts</summary>
        <List path={`/patients/${person.id}/payments`} empty="No payments recorded.">{p => <div className="printable">
          <strong>Receipt {p.receiptNo}</strong> <span className="tag">{pretty(p.status)}</span>
          <div>{rupees(p.amountMinor)} · {pretty(p.method)}{p.provider === 'sandbox' && ' · TEST, no money moved'} · {day(p.paidAt)}</div>
          <div className="muted">{p.doctor} at {p.facility}, visit {when(p.visitAt)}. This is not a tax invoice.</div>
        </div>}
        </List>
      </details>
    </>
  )
}
