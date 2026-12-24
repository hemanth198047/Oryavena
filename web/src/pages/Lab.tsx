import { useState } from 'react'
import { api, download } from '../api'
import { rupees } from '../directory'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'
import { Report } from './Report'

function ResultEntry({ base, item, done }: { base: string; item: Row; done: () => void }) {
  const r = item.report
  const released = r?.status === 'RELEASED'
  return (
    <details><summary>{released ? 'Amend report' : r ? 'Change result' : 'Enter result'}</summary>
      <Form submit="Save for signing" done="Saved. A different signatory must release it." onSubmit={async v => {
        await api('POST', `${base}/items/${item.id}/result`, {
          values: item.parameters.map((p: Row) => ({ position: p.position, value: v[`v${p.position}`] })),
          narrative: v.narrative || null, conclusion: v.conclusion || null, changeReason: v.changeReason || null,
        }); done()
      }}>
        {item.parameters.map((p: Row) => <Field key={p.position} label={`${p.name}${p.unit ? ` (${p.unit})` : ''}`} name={`v${p.position}`}
          defaultValue={r?.values.find((x: Row) => x.name === p.name)?.value} required />)}
        <label>Report text<textarea name="narrative" rows={4} maxLength={8000} defaultValue={r?.narrative ?? ''} required={!item.parameters.length} /></label>
        <Field label="Conclusion" name="conclusion" maxLength={2000} defaultValue={r?.conclusion ?? ''} />
        {released && <Field label="Why is it being amended?" name="changeReason" maxLength={500} required />}
      </Form>
      {!released && <Form submit="Attach file" done="Attached." onSubmit={async (_, f) => {
        await api('POST', `${base}/items/${item.id}/attachment`, new FormData(f)); f.reset(); done()
      }}>
        <Field label="Scan or report file (PDF, PNG or JPEG)" type="file" name="file" accept=".pdf,.png,.jpg,.jpeg" required />
      </Form>}
    </details>
  )
}

function Orders({ base, canSign }: { base: string; canSign: boolean }) {
  const [n, setN] = useState(0)
  const refresh = () => setN(x => x + 1)
  return (
    <>
      {canSign && <div className="card">
        <h2>Critical results awaiting action</h2>
        <List path={`${base}/alerts`} empty="None." refreshKey={n}>{a => <div>
          <strong>{a.patient}</strong> · {a.test} · {a.accessionNo} <span className="muted">{when(a.createdAt)}</span>
          {a.escalated && <span className="tag">Overdue</span>}
          <Action label="Record action taken" run={async () => {
            const reason = window.prompt('Who did you tell, and when?')
            if (reason) { await api('POST', `${base}/alerts/${a.id}/acknowledge`, { reason }); refresh() }
          }} />
        </div>}
        </List>
      </div>}
      <div className="card">
        <h2>Bookings</h2>
        <button className="quiet" onClick={refresh}>Refresh</button>
        <List path={`${base}/orders`} empty="No bookings." refreshKey={n}>{o => {
          const act = async (step: string, body?: unknown) => { await api('POST', `${base}/orders/${o.id}/${step}`, body); refresh() }
          const why = async (step: string, question: string) => { const reason = window.prompt(question); if (reason) await act(step, { reason }) }
          return (
            <div>
              <strong>{o.patient}</strong> <span className="tag">{pretty(o.status)}</span> {o.homeCollection && <span className="tag">Home collection</span>}
              <div className="muted">{o.sex && `${pretty(o.sex)} · `}{o.dateOfBirth && `born ${day(o.dateOfBirth)} · `}{when(o.createdAt)}{o.accessionNo && ` · ${o.accessionNo}`}{o.doctor && ` · asked by ${o.doctor}`}</div>
              {o.doctorNotes && <div>Doctor's note: {o.doctorNotes}</div>}
              {o.address && <div>Collect at: {o.address}</div>}
              {o.reason && <div>{o.reason}</div>}
              {o.items.map((i: Row) => <div key={i.id}>
                <Report item={i} />
                {i.attachments?.map((a: Row, k: number) => <Action key={a.id} label={`File ${k + 1}`} run={() => download(`${base}/orders/${o.id}/files/${a.id}`, `file-${k + 1}.${a.mime.split('/')[1]}`)} />)}
                {['SAMPLE_COLLECTED', 'COMPLETED'].includes(o.status) && <>
                  <ResultEntry key={i.report?.version ?? 0} base={base} item={i} done={refresh} />
                  {canSign && i.report?.status === 'ENTERED' && <Action label="Check done: release report" confirm={`Release ${i.name} for ${o.patient}? The patient and doctor will see it.`}
                    run={async () => { await api('POST', `${base}/items/${i.id}/release`, { version: i.report.version }); refresh() }} />}
                </>}
              </div>)}
              <div className="row wrap">
                {o.status === 'REQUESTED' && <Action label="Accept" run={() => act('accept', {})} />}
                {o.status === 'ACCEPTED' && <Action label="Sample taken / scan done" run={() => act('collect')} />}
                {o.status === 'SAMPLE_COLLECTED' && <Action label="Sample unusable" run={() => why('reject-sample', 'What is wrong with the sample?')} />}
                {['REQUESTED', 'ACCEPTED'].includes(o.status) && <Action danger label="Reject booking" run={() => why('reject', 'Reason shown to the patient')} />}
              </div>
            </div>)
        }}
        </List>
      </div>
    </>
  )
}

/** One line per measure: name, unit, low, high, critical low, critical high. */
function parameters(text: string) {
  return text.split('\n').filter(l => l.trim()).map(line => {
    const [name, unit, ...limits] = line.split(',').map(s => s.trim())
    const [refLow, refHigh, criticalLow, criticalHigh] = [0, 1, 2, 3].map(i => {
      if (!limits[i]) return null
      if (Number.isNaN(Number(limits[i]))) throw new Error(`"${limits[i]}" in the ${name} line is not a number.`)
      return Number(limits[i])
    })
    return { name, unit: unit || null, refLow, refHigh, criticalLow, criticalHigh }
  })
}

function Catalogue({ base }: { base: string }) {
  const tests = useLoad<Row[]>(`${base}/tests`)
  return (
    <div className="card">
      <h2>Tests you offer</h2>
      <Problem error={tests.error} />
      <ul className="list">{tests.data?.map(t => <li key={t.id}>
        <strong>{t.name}</strong> · {pretty(t.kind)} · {rupees(t.priceMinor)} {!t.active && <span className="tag">Hidden</span>}
        <div className="muted">{t.parameters.map((p: Row) => p.name).join(', ') || 'Written report'}</div>
        <Action label={t.active ? 'Hide' : 'Offer again'} run={async () => { await api('PUT', `${base}/tests/${t.id}`, { price: t.priceMinor, active: !t.active }); tests.reload() }} />
      </li>)}</ul>
      <h2>Add a test</h2>
      <Form submit="Add test" done="Added." onSubmit={async (v, f) => {
        await api('POST', `${base}/tests`, { name: v.name, kind: v.kind, specimen: v.specimen || null, preparation: v.preparation || null, price: Math.round(Number(v.price) * 100), turnaroundHours: Number(v.turnaroundHours), parameters: parameters(v.parameters) })
        f.reset(); tests.reload()
      }}>
        <Field label="Name" name="name" required />
        <Select label="Type" name="kind" options={[['LAB', 'Laboratory'], ['IMAGING', 'Imaging']]} />
        <Field label="Specimen (blood, urine…)" name="specimen" />
        <Field label="How to prepare" name="preparation" maxLength={500} />
        <Field label="Price (₹)" name="price" type="number" step="0.01" min={0} required />
        <Field label="Report ready within (hours)" name="turnaroundHours" type="number" min={1} max={2000} required />
        <label>Measures, one per line: name, unit, low, high, critical low, critical high. Leave empty for a written report.
          <textarea name="parameters" rows={4} /></label>
      </Form>
      <p className="muted">Ranges are yours. Have your signatory approve them before use; they are not checked here and do not vary by age or sex.</p>
    </div>
  )
}

export default function Lab() {
  const { data, error } = useLoad<Row[]>('/diagnostics/centres')
  const [chosen, setChosen] = useState('')
  const [tab, setTab] = useState<'orders' | 'tests'>('orders')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const id = chosen || data[0]?.id
  return (
    <>
      <h1>Laboratory and imaging</h1>
      {!id ? <p className="muted">Nothing to manage. A verified laboratory or radiology listing and a staff role in it are needed.</p> : <>
        <Select label="Centre" value={id} onChange={e => setChosen(e.target.value)} options={data.map(c => [c.id, `${c.name}, ${c.city}`] as [string, string])} />
        <div className="row wrap">
          <button className={tab === 'orders' ? '' : 'quiet'} onClick={() => setTab('orders')}>Bookings</button>
          <button className={tab === 'tests' ? '' : 'quiet'} onClick={() => setTab('tests')}>Test list</button>
        </div>
        {tab === 'orders' ? <Orders key={id} base={`/diagnostics/${id}`} canSign={data.find(c => c.id === id)!.canSign} /> : <Catalogue key={id} base={`/diagnostics/${id}`} />}
      </>}
    </>
  )
}
