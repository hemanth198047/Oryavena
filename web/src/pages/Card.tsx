import { useEffect, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { api } from '../api'
import { day, Problem, pretty, Row } from '../ui'

/** Public view of a shared emergency card. The token stays in the URL fragment, which browsers do not send. */
export default function Card() {
  const token = useLocation().hash.slice(1)
  const [card, setCard] = useState<Row>()
  const [error, setError] = useState<unknown>()
  useEffect(() => { api<Row>('POST', '/public/emergency-card', { token }).then(setCard, setError) }, [token])
  if (error) return <Problem error={error} />
  if (!card) return <p role="status">Loading… In an emergency call 112 now.</p>
  return (
    <div className="card">
      <h1>Emergency information: {card.fullName}</h1>
      <p>Date of birth: {day(card.dateOfBirth) || 'not recorded'} · Blood group: <strong>{card.bloodGroup ?? 'not recorded'}</strong></p>
      <h2>Recorded health information</h2>
      {card.entries.length ? <ul>{card.entries.map((e: Row, i: number) => <li key={i}><strong>{pretty(e.type)}:</strong> {e.title} {e.severity && `(${pretty(e.severity)})`} {e.details}</li>)}</ul> : <p>Nothing recorded.</p>}
      <h2>Contacts</h2>
      <ul>{card.contacts.map((c: Row) => <li key={c.phone}>{c.name} ({c.relation}): <a href={`tel:${c.phone}`}>{c.phone}</a></li>)}</ul>
      <p className="muted">{card.source}</p>
    </div>
  )
}
