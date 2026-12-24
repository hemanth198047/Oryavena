import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { canEdit, usePerson } from '../person'
import { Action, day, List, pretty, Row, when } from '../ui'
import { Bill } from './Hospital'

export function Summary({ s }: { s: Row }) {
  const part = (title: string, text?: string) => text && <><h3>{title}</h3><p style={{ whiteSpace: 'pre-wrap' }}>{text}</p></>
  return (
    <div>
      <div className="muted">{s.signed ? 'Signed' : 'Draft'} by {s.author} · {when(s.at)}{s.changeReason && ` · corrected: ${s.changeReason}`}</div>
      {s.outcome !== 'ROUTINE' && <p><strong>{pretty(s.outcome)}</strong>{s.outcomeNote && `: ${s.outcomeNote}`}</p>}
      {part('Diagnosis', s.diagnosis)}
      {part('What happened in hospital', s.course)}
      {(s.medicines.length > 0 || s.noMedicines) && <><h3>Medicines</h3>
        {s.noMedicines ? <p>No medicines.</p> : <ul>{s.medicines.map((m: Row, k: number) =>
          <li key={k}><strong>{pretty(m.action)}</strong> {m.medicine}{m.directions && `: ${m.directions}`}{m.reason && ` (${m.reason})`}</li>)}</ul>}</>}
      {part('Instructions', s.instructions)}
      {part('Get help if', s.warningSigns)}
      {part('Referrals, therapy and equipment', s.referrals)}
      {s.followUpOn && <p>Follow up on {day(s.followUpOn)}.</p>}
      {s.pendingOwner && <p>Results still awaited: {s.pendingOwner} will follow up by {day(s.pendingDue)}.</p>}
    </div>
  )
}

export default function Stays() {
  const { person } = usePerson()
  const base = `/patients/${person.id}`
  const [code, setCode] = useState('')
  return (
    <>
      <h1>Hospital stays</h1>
      {canEdit(person, 'PROFILE') && <div className="card">
        <h2>Register at a hospital desk</h2>
        <p>Show this code to the desk. It works once, for 15 minutes, and lets the hospital register you with your name, date of birth and sex.</p>
        <Action label="Make a code" run={async () => setCode((await api<{ code: string }>('POST', `${base}/registration-code`)).code)} />
        {code && <p className="success"><code>{code}</code></p>}
      </div>}
      <div className="card">
        <List path={`${base}/admissions`} empty="No hospital stays.">{(a, reload) => <div>
          <strong>{a.facility}</strong> <span className="tag">{pretty(a.status)}</span>
          <div className="muted">{a.doctor} · {a.localNo} · {a.phone} · {a.admittedAt ? `admitted ${when(a.admittedAt)}` : `asked ${day(a.createdAt)}`}{a.dischargedAt && ` · left ${when(a.dischargedAt)}`}{a.bed && ` · ${a.bed.ward} bed ${a.bed.label}`}</div>
          {a.reason && <div>{a.reason}</div>}
          {a.estimateMinor != null && <div>Estimate {rupees(a.estimateMinor)}{a.estimateNote && ` · ${a.estimateNote}`}. The final bill can differ.</div>}
          {a.summary && <details><summary>Discharge summary</summary><Summary s={a.summary} /><button className="quiet" onClick={() => window.print()}>Print</button></details>}
          {a.bill && <details><summary>Bill</summary><Bill bill={a.bill} /></details>}
          {canEdit(person, 'HEALTH') && ['REQUESTED', 'APPROVED'].includes(a.status) &&
            <Action danger label="Cancel" confirm="Cancel this admission?" run={async () => { await api('POST', `${base}/admissions/${a.id}/cancel`); reload() }} />}
        </div>}
        </List>
      </div>
    </>
  )
}
