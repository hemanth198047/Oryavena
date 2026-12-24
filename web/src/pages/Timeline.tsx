import { usePerson } from '../person'
import { day, List, pretty } from '../ui'

export default function Timeline() {
  const { person } = usePerson()
  return (
    <>
      <h1>Care timeline</h1>
      <div className="card">
        <List path={`/patients/${person.id}/timeline`} empty="Nothing on the timeline yet.">{t =>
          <><div className="muted">{day(t.date)}</div><strong>{t.title}</strong> <span className="tag">{pretty(t.kind)}</span></>}
        </List>
      </div>
    </>
  )
}
