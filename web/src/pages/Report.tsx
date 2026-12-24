import { download } from '../api'
import { Action, pretty, Row, when } from '../ui'

/** One test with its report, as patients, doctors and the centre see it. */
export function Report({ item, fileBase }: { item: Row; fileBase?: string }) {
  const r = item.report
  return (
    <div>
      <strong>{item.name}</strong>
      {!r ? <span className="muted"> · report not ready</span> : <>
        {r.status === 'ENTERED' && <span className="tag">Not released</span>}
        {r.changeReason && <span className="tag">Corrected</span>}
        <div className="muted">{when(r.at)} · entered by {r.enteredBy}{r.releasedBy && ` · signed out by ${r.releasedBy}`}</div>
        {r.changeReason && <div>Correction: {r.changeReason}</div>}
        {r.values.length > 0 && <table>
          <thead><tr><th>Measure</th><th>Result</th><th>Usual range</th></tr></thead>
          <tbody>{r.values.map((v: Row) => <tr key={v.name}>
            <td>{v.name}</td>
            <td>{v.value} {v.unit} {v.flag && <span className="tag">{pretty(v.flag)}</span>}</td>
            <td>{v.refLow ?? ''}{(v.refLow != null || v.refHigh != null) && ' – '}{v.refHigh ?? ''}</td>
          </tr>)}</tbody>
        </table>}
        {r.narrative && <p style={{ whiteSpace: 'pre-wrap' }}>{r.narrative}</p>}
        {r.conclusion && <p><strong>Conclusion:</strong> {r.conclusion}</p>}
      </>}
      {fileBase && item.attachments?.map((a: Row, k: number) =>
        <Action key={a.id} label={`Download file ${k + 1}`} run={() => download(`${fileBase}/files/${a.id}`, `report-file-${k + 1}.${a.mime.split('/')[1]}`)} />)}
    </div>
  )
}
