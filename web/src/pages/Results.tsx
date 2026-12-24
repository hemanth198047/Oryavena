import { api } from '../api'
import { Action, day, List, Row } from '../ui'
import { Report } from './Report'

export default function Results() {
  return (
    <>
      <h1>Results for tests you asked for</h1>
      <div className="card">
        <List path="/clinician/results" empty="No released reports.">{(o, reload) => <div>
          <strong>{o.patient}</strong> · {o.facility} <span className="muted">booked {day(o.createdAt)}</span>
          {o.alertId && <div className="error" role="alert"><strong>Critical result, not yet acknowledged.</strong>
            <Action label="Acknowledge" run={async () => {
              const reason = window.prompt('What did you do about it?')
              if (reason) { await api('POST', `/clinician/alerts/${o.alertId}/acknowledge`, { reason }); reload() }
            }} /></div>}
          {o.items.map((i: Row) => <Report key={i.id} item={i} />)}
        </div>}
        </List>
      </div>
    </>
  )
}
