import { api } from '../api'
import { Field, Form, List, pretty, Select } from '../ui'

export default function ReviewModeration() {
  return (
    <div className="card">
      <h2>Reviews waiting</h2>
      <List path="/platform/reviews" empty="Nothing to moderate.">{(r, again) => <div>
        <strong>{r.doctor}</strong> · {r.rating}/5 <span className="tag">{pretty(r.status)}</span>
        <div>{r.comment ?? <span className="muted">No comment</span>}</div>
        {r.disputeReason && <div className="muted">Doctor disputes: {r.disputeReason}</div>}
        <Form submit="Decide" onSubmit={async v => { await api('POST', `/platform/reviews/${r.id}`, v); again() }}>
          <Select label="Decision" name="status" options={[['PUBLISHED', 'Publish'], ['HIDDEN', 'Hide']]} />
          <Field label="Reason" name="reason" required maxLength={500} />
        </Form>
      </div>}
      </List>
    </div>
  )
}
