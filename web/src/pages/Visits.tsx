import { useState } from 'react'
import { api } from '../api'
import { canEdit, has, usePerson } from '../person'
import { Action, day, List, pretty, Select, when } from '../ui'
import { OrderPrescription } from './PharmacyShop'
import { Medicines, NoteView, Referrals } from './VisitParts'

const PERIODS: [string, string][] = [['7', '7 days'], ['30', '30 days'], ['90', '3 months'], ['365', '1 year']]

function Sharing({ base }: { base: string }) {
  const [days, setDays] = useState('30')
  return (
    <div className="card">
      <h2>Doctors and my health record</h2>
      <p className="muted">A doctor you share with can see your health entries and visit records, except items marked private. Documents are not included. You can stop at any time.</p>
      <Select label="Share for" value={days} onChange={e => setDays(e.target.value)} options={PERIODS} />
      <List path={`${base}/consents`} empty="Book with a doctor to be able to share with them.">{(c, again) => {
        const post = async (path: string, body?: unknown) => { await api('POST', `${base}/consents${path}`, body); again() }
        return (
          <div className="row">
            <div>{c.doctor} {c.status === 'GRANTED' ? <span className="tag">Can see until {day(c.expiresAt)}</span>
              : c.status === 'REQUESTED' ? <><span className="tag">Asked to see</span><div className="muted">{c.purpose}</div></> : <span className="muted">Cannot see</span>}</div>
            <div className="row">
              {c.status === 'REQUESTED' && <>
                <Action label="Allow" run={() => post(`/${c.consentId}/decision`, { grant: true, days: Number(days) })} />
                <Action label="Decline" run={() => post(`/${c.consentId}/decision`, { grant: false, days: 1 })} /></>}
              {c.status === 'GRANTED' && <Action danger label="Stop sharing" run={() => post(`/${c.consentId}/revoke`)} />}
              {!c.status && <Action label="Share" confirm={`Let ${c.doctor} see the health record?`} run={() => post('', { doctorId: c.doctorId, days: Number(days) })} />}
            </div>
          </div>)
      }}
      </List>
    </div>
  )
}

export default function Visits() {
  const { person } = usePerson()
  const [ordering, setOrdering] = useState('')
  const base = `/patients/${person.id}`
  if (!has(person, 'HEALTH')) return <p className="muted">Visit records are not shared with you.</p>
  return (
    <>
      <h1>Visits and prescriptions</h1>
      <div className="card">
        <List path={`${base}/visits`} empty="No signed visit records yet.">{(v, again) =>
          <article>
            <h2>{v.doctor} · {when(v.visitAt)}</h2>
            <NoteView v={v} />
            {v.prescriptions.map((p: any) => <div key={p.id} className="printable">
              <h3>Prescription · {day(p.issuedAt)} <span className="tag">{pretty(p.status)}</span></h3>
              <p>{v.doctor} for {person.fullName}</p>
              {p.status === 'CANCELLED' && <div className="error">Cancelled: {p.cancelReason}. Do not use.</div>}
              <Medicines items={p.items} />
              <p className="muted">Check at {window.location.origin}/verify with code <code>{p.code}</code></p>
              {p.status === 'ISSUED' && <div className="row wrap">
                <button className="quiet" onClick={() => window.print()}>Print</button>
                {canEdit(person, 'HEALTH') && p.dispenseStatus !== 'FULL' && <button className="quiet" onClick={() => setOrdering(ordering === p.id ? '' : p.id)}>Order from a pharmacy</button>}
                {canEdit(person, 'HEALTH') && <Action label="Add to my current medicines" run={async () => {
                  const r = await api<{ added: number }>('POST', `${base}/prescriptions/${p.id}/add-medicines`)
                  window.alert(r.added ? `${r.added} added.` : 'Already on your list.'); again()
                }} />}
              </div>}
              {p.dispenseStatus !== 'NONE' && <p className="muted">{p.dispenseStatus === 'FULL' ? 'Dispensed.' : 'Partly dispensed.'}</p>}
              {ordering === p.id && <OrderPrescription rxId={p.id} done={() => { setOrdering(''); window.alert('Sent. Follow it under Pharmacy.') }} />}
            </div>)}
            <Referrals list={v.referrals} />
          </article>}
        </List>
      </div>
      {person.relation !== 'DELEGATE' && <Sharing key={person.id} base={base} />}
    </>
  )
}
