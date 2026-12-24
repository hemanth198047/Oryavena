import { List, pretty, when } from '../ui'

export default function History() {
  return (
    <>
      <h1>Access history</h1>
      <p className="muted">Recent actions by you or concerning you, newest first (last 50).</p>
      <div className="card">
        <List path="/me/access-history" empty="Nothing recorded yet.">{a =>
          <div className="row">
            <div>{pretty(a.action)}<div className="muted">{a.actorName ?? 'System'} · {when(a.at)}</div></div>
            {a.outcome === 'DENIED' && <span className="tag">Blocked</span>}
          </div>}
        </List>
      </div>
    </>
  )
}
