import { api } from '../api'
import { Action, List, pretty, Row, when } from '../ui'

export default function Incoming({ base }: { base: string }) {
  return (
    <div className="card">
      <h2>Ambulances coming to you</h2>
      <List path={`${base}/incoming`} empty="None. Open this tab again to refresh.">{(r, reload) => <div>
        <strong>{r.registration}</strong> <span className="tag">{pretty(r.status)}</span> <a href={`tel:${r.vehiclePhone}`}>{r.vehiclePhone}</a>
        {r.note && <div>Reported: {r.note}</div>}
        <ul>{r.notes.map((n: Row, k: number) => <li key={k}>{when(n.at)}: {n.note}</li>)}</ul>
        {r.receivedAt ? <span className="muted">Acknowledged {when(r.receivedAt)}</span>
          : <Action label="We have received this handover" run={async () => { await api('POST', `${base}/incoming/${r.id}/received`); reload() }} />}
      </div>}
      </List>
    </div>
  )
}
