import { Link } from 'react-router-dom'
import { has, usePerson } from '../person'
import { Problem, pretty, Row, useLoad, when } from '../ui'

export default function Home() {
  const { person } = usePerson()
  const { data, error } = useLoad<Row>(`/patients/${person.id}/dashboard`)
  return (
    <>
      <h1>{person.relation === 'SELF' ? `Hello, ${person.fullName}` : person.fullName}</h1>
      <Problem error={error} />
      {data?.nextActions.length > 0 && <div className="card"><h2>Next actions</h2><ul>{data!.nextActions.map((a: string) => <li key={a}>{a}</li>)}</ul></div>}
      {data?.upcoming?.length > 0 && <div className="card"><h2>Upcoming appointments</h2>
        <ul>{data!.upcoming.map((a: Row) => <li key={a.id}>{when(a.startsAt)} · {a.doctor}, {a.facility}</li>)}</ul>
        <Link to="/appointments">Manage appointments</Link>
      </div>}
      {data?.active && <div className="grid">
        {(['ALLERGY', 'MEDICATION', 'CONDITION'] as const).map(type => {
          const rows = data.active.filter((e: Row) => e.type === type)
          return (
            <div className="card" key={type}>
              <h2>{{ ALLERGY: 'Allergies', MEDICATION: 'Current medicines', CONDITION: 'Conditions' }[type]}</h2>
              {rows.length ? <ul>{rows.map((e: Row) => <li key={e.id}>{e.title}{e.severity && ` (${pretty(e.severity).toLowerCase()})`}</li>)}</ul>
                : <p className="muted">Nothing recorded. This does not mean there is none.</p>}
            </div>)
        })}
      </div>}
      <p><Link to="/timeline">View timeline</Link>{has(person, 'HEALTH') && <> · <Link to="/records">Update health record</Link></>}</p>
    </>
  )
}
