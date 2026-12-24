import { Link } from 'react-router-dom'
import { day, pretty, Row } from '../ui'

const TEXT: [string, string][] = [['complaint', 'Complaint'], ['findings', 'Findings'], ['assessment', 'Assessment'], ['plan', 'Plan'], ['advice', 'Advice']]

export function NoteView({ v }: { v: Row }) {
  const vitals = [v.bpSystolic && v.bpDiastolic && `BP ${v.bpSystolic}/${v.bpDiastolic}`, v.pulse && `Pulse ${v.pulse}`,
    v.temperatureC && `Temp ${v.temperatureC} °C`, v.spo2 && `SpO2 ${v.spo2}%`, v.weightKg && `Weight ${v.weightKg} kg`].filter(Boolean)
  return (
    <>
      {TEXT.map(([k, label]) => v[k] && <p key={k}><strong>{label}:</strong> {v[k]}</p>)}
      {vitals.length > 0 && <p>{vitals.join(' · ')}</p>}
      {v.followUpOn && <p><strong>Follow up by</strong> {day(v.followUpOn)}</p>}
      {v.changeReason && <p className="muted">Amended: {v.changeReason}</p>}
    </>
  )
}

export function Medicines({ items }: { items: Row[] }) {
  return <ul>{items.map((i, n) => <li key={n}><strong>{i.medicine}</strong> {i.strength}: {i.dose}, {i.frequency}, {i.duration}{i.instructions && `. ${i.instructions}`}</li>)}</ul>
}

export function Referrals({ list }: { list: Row[] }) {
  return <ul>{list.map(r => <li key={r.id}>
    Referral to {r.doctorId ? <Link to={`/doctors/${r.doctorId}`}>{r.doctor}</Link> : r.specialty} <span className="tag">{pretty(r.urgency)}</span>
    <div className="muted">{r.reason}</div>
    {r.urgency === 'URGENT' && <div className="error">Urgent: contact the provider today. In an emergency call 112.</div>}
  </li>)}</ul>
}
