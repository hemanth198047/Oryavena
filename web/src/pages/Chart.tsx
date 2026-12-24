import { useState } from 'react'
import { api } from '../api'
import { Action, day, Field, Form, pretty, Problem, Row, Select, useLoad, when } from '../ui'

const MEASURES: [string, string, string][] = [['bp_systolic', 'bpSystolic', 'BP upper'], ['bp_diastolic', 'bpDiastolic', 'BP lower'], ['pulse', 'pulse', 'Pulse'],
  ['temperature_c', 'temperatureC', 'Temperature °C'], ['respiratory_rate', 'respiratoryRate', 'Breathing rate'], ['spo2', 'spo2', 'SpO2 %']]

export default function Chart({ id, back }: { id: string; back: () => void }) {
  const base = `/chart/${id}`
  const { data: c, error, reload } = useLoad<Row>(base)
  if (error) return <><Problem error={error} /><button className="quiet" onClick={back}>Back</button></>
  if (!c) return <p role="status">Loading…</p>
  const open = c.status === 'ADMITTED'
  const send = async (path: string, body: unknown = {}, method = 'POST') => { await api(method, base + path, body); reload() }
  const ask = async (question: string, run: (text: string) => Promise<unknown>) => { const t = window.prompt(question); if (t) await run(t) }
  const add = (path: string, build: (v: Record<string, string>) => unknown, method = 'POST') => async (v: Record<string, string>, f: HTMLFormElement) => { await send(path, build(v), method); f.reset() }

  return (
    <>
      <button className="quiet" onClick={back}>Back</button>
      <button className="quiet" onClick={reload}>Refresh</button>
      <h2>{c.patient}</h2>
      <p>{c.dateOfBirth && `Born ${day(c.dateOfBirth)} · `}{pretty(c.status)}{c.reason && ` · ${c.reason}`}</p>
      <p className="error"><strong>Allergies recorded:</strong> {c.allergies.join(', ') || 'none recorded. Ask before giving anything.'}</p>

      <div className="card">
        <h2>Asked of the doctor</h2>
        <ul className="list">{c.escalations.map((e: Row) => <li key={e.id}>
          <strong>{e.reason}</strong> <span className="muted">{e.by} · {when(e.at)}</span>
          {e.acknowledgedAt ? <div>Answer: {e.response} ({when(e.acknowledgedAt)})</div> : <span className="tag">Not yet answered</span>}
          {open && !c.nurse && !e.acknowledgedAt && <Action label="Answer" run={() => ask('Your answer', text => send(`/escalations/${e.id}/acknowledge`, { text }))} />}
        </li>)}</ul>
        {open && c.nurse && <Form submit="Ask the doctor to review now" done="Sent. If urgent, telephone or call the emergency team." onSubmit={add('/escalations', v => ({ text: v.text }))}>
          <Field label="What worries you" name="text" maxLength={500} required />
        </Form>}
      </div>

      <div className="card">
        <h2>Observations</h2>
        <p className="muted">{c.limits.length ? `Limits set by the doctor: ${c.limits.map((l: Row) => `${pretty(l.measure)} ${l.low ?? ''}–${l.high ?? ''}`).join(' · ')}` : 'The doctor has set no limits, so nothing is flagged.'}</p>
        {c.vitals.length > 0 && <table>
          <thead><tr><th>When</th><th>BP</th><th>Pulse</th><th>Temp</th><th>Breathing</th><th>SpO2</th><th>By</th></tr></thead>
          <tbody>{c.vitals.map((v: Row, k: number) => <tr key={k}>
            <td>{when(v.at)}</td><td>{v.bp_systolic ?? '–'}/{v.bp_diastolic ?? '–'}</td><td>{v.pulse}</td><td>{v.temperature_c}</td><td>{v.respiratory_rate}</td><td>{v.spo2}</td><td>{v.by}{v.note && `: ${v.note}`}</td>
          </tr>)}</tbody>
        </table>}
        {open && <details><summary>Record observations</summary>
          <Form submit="Record" onSubmit={add('/vitals', v => ({ ...Object.fromEntries(MEASURES.map(m => [m[1], v[m[1]] ? Number(v[m[1]]) : null])), note: v.note || null }))}>
            {MEASURES.map(m => <Field key={m[1]} label={m[2]} name={m[1]} type="number" step={m[1] === 'temperatureC' ? '0.1' : '1'} />)}
            <Field label="Note" name="note" maxLength={500} />
          </Form>
        </details>}
        {open && !c.nurse && <details><summary>Set a limit</summary>
          <Form submit="Set limit" done="Set." onSubmit={add('/limits', v => ({ measure: v.measure, low: v.low ? Number(v.low) : null, high: v.high ? Number(v.high) : null }), 'PUT')}>
            <Select label="Measure" name="measure" options={MEASURES.map(m => [m[0], m[2]] as [string, string])} />
            <Field label="Tell me if below" name="low" type="number" step="0.1" />
            <Field label="Tell me if above" name="high" type="number" step="0.1" />
          </Form>
        </details>}
      </div>

      <div className="card">
        <h2>Medicines on the ward</h2>
        <p className="muted">A record only. It does not check doses or interactions and does not replace the five checks at the bedside.</p>
        <ul className="list">{c.medicines.map((m: Row) => <li key={m.id}>
          <strong>{m.medicine}</strong> {m.dose} · {m.route} · {m.asNeeded ? 'as needed' : m.times.split(',').map((t: string) => t.slice(0, 5)).join(', ')}
          {m.instructions && <div>{m.instructions}</div>}
          {m.stoppedAt && <div><span className="tag">Stopped</span> {m.stopReason}</div>}
          {!m.stoppedAt && c.nurse && open && <div>
            {m.dueToday.map((d: Row) => <div key={d.dueAt} className="row wrap">
              Due {when(d.dueAt)} {d.overdue && <span className="tag">Overdue</span>}
              <Action label="Given" confirm={`Record ${m.medicine} ${m.dose} as given to ${c.patient}?`} run={() => send(`/medicines/${m.id}/doses`, { dueAt: d.dueAt, status: 'GIVEN' })} />
              {['HELD', 'REFUSED'].map(s => <Action key={s} label={pretty(s)} run={() => ask('Reason', note => send(`/medicines/${m.id}/doses`, { dueAt: d.dueAt, status: s, note }))} />)}
            </div>)}
            {m.asNeeded && <Action label="Record a dose given" run={() => ask('Why was it needed?', note => send(`/medicines/${m.id}/doses`, { status: 'GIVEN', note }))} />}
          </div>}
          {!m.stoppedAt && !c.nurse && open && <Action danger label="Stop" run={() => ask('Why is it stopped?', text => send(`/medicines/${m.id}/stop`, { text }))} />}
          {m.history.length > 0 && <details><summary>Given or withheld</summary><ul>{m.history.map((h: Row, k: number) =>
            <li key={k}>{pretty(h.status)} {when(h.at)} by {h.by}{h.dueAt && ` (due ${when(h.dueAt)})`}{h.note && `: ${h.note}`}</li>)}</ul></details>}
        </li>)}</ul>
        {open && !c.nurse && <details><summary>Order a medicine</summary>
          <Form submit="Order" onSubmit={add('/medicines', v => ({ medicine: v.medicine, dose: v.dose, route: v.route, instructions: v.instructions || null, asNeeded: 'asNeeded' in v, times: v.times.split(',').map(t => t.trim()).filter(Boolean) }))}>
            <Field label="Medicine and strength" name="medicine" required />
            <Field label="Dose" name="dose" required />
            <Field label="Route" name="route" required />
            <Field label="Times of day, 24-hour, like 08:00, 20:00" name="times" />
            <label className="check"><input type="checkbox" name="asNeeded" />Only as needed</label>
            <Field label="Instructions" name="instructions" />
          </Form>
        </details>}
      </div>

      <div className="card">
        <h2>Care tasks</h2>
        <ul className="list">{c.tasks.map((t: Row) => <li key={t.id}>
          {t.title} <span className="muted">due {when(t.dueAt)}</span> <span className="tag">{t.overdue ? 'Overdue' : pretty(t.status)}</span> {t.note}
          {open && t.status === 'OPEN' && <span className="row wrap">
            <Action label="Done" run={() => send(`/tasks/${t.id}`, { status: 'DONE' })} />
            <Action label="Not done" run={() => ask('Why not?', note => send(`/tasks/${t.id}`, { status: 'SKIPPED', note }))} />
          </span>}
        </li>)}</ul>
        {open && <Form submit="Add task" onSubmit={add('/tasks', v => ({ title: v.title, dueAt: new Date(v.dueAt).toISOString() }))}>
          <Field label="Task" name="title" maxLength={200} required />
          <Field label="Due" name="dueAt" type="datetime-local" required />
        </Form>}
      </div>

      <div className="card">
        <h2>Notes</h2>
        <ul className="list">{c.notes.map((n: Row) => <li key={n.id}>
          <span className="tag">{pretty(n.kind)}</span> <span className="muted">{n.by} · {when(n.at)}</span><p style={{ whiteSpace: 'pre-wrap' }}>{n.body}</p></li>)}</ul>
        {open && <Form submit="Add note" onSubmit={add('/notes', v => ({ kind: v.kind, body: v.body }))}>
          <Select label="Type" name="kind" options={[c.nurse ? 'NURSING' : 'PROGRESS', 'DIET', 'RECOVERY']} />
          <label>Note (cannot be edited later)<textarea name="body" rows={3} maxLength={4000} required /></label>
        </Form>}
      </div>

      <div className="card">
        <h2>Handover</h2>
        <ul className="list">{c.handovers.map((h: Row) => <li key={h.id}>
          <div className="muted">{h.from} · {when(h.at)}</div>
          <div><strong>Now:</strong> {h.situation}</div>{h.background && <div><strong>Background:</strong> {h.background}</div>}
          {h.assessment && <div><strong>Assessment:</strong> {h.assessment}</div>}<div><strong>To do:</strong> {h.recommendation}</div>
          {h.acknowledgedBy ? <span className="muted">Received by {h.acknowledgedBy}</span>
            : open && c.nurse && !h.mine && <Action label="I have received this" run={() => send(`/handovers/${h.id}/acknowledge`)} />}
        </li>)}</ul>
        {open && c.nurse && <details><summary>Write a handover</summary>
          <Form submit="Hand over" onSubmit={add('/handovers', v => v)}>
            <Field label="Situation now" name="situation" required />
            <Field label="Background" name="background" />
            <Field label="Your assessment" name="assessment" />
            <Field label="What needs doing" name="recommendation" required />
          </Form>
        </details>}
      </div>

      {c.procedures.length > 0 && <div className="card">
        <h2>Procedures</h2>
        <ul className="list">{c.procedures.map((p: Row) => {
          const path = `/procedures/${p.id}`
          const team = p.isSurgeon || p.isAnaesthetist
          return (
            <li key={p.id}>
              <strong>{p.name}</strong> <span className="tag">{pretty(p.status)}</span>
              <div className="muted">{when(p.startsAt)} · {p.theatre} · surgeon {p.surgeon}{p.anaesthetist && ` · anaesthetist ${p.anaesthetist}`}</div>
              <div>Consent: {p.consentBy ? `${p.consentBy} (${p.consentRelation})` : 'not recorded'}</div>
              {p.emergencyReason && <div className="error">Started as an emergency: {p.emergencyReason}</div>}
              {p.status === 'SCHEDULED' && <>
                {team && <details><summary>Record consent</summary>
                  <p className="muted">This notes that consent was taken. Keep the signed form in the patient's file.</p>
                  <Form submit="Record consent" onSubmit={add(`${path}/consent`, v => v)}>
                    <Field label="Given by" name="givenBy" required />
                    <Field label="Relationship to patient" name="relation" required />
                  </Form>
                </details>}
                {open && <Form submit="Save checklist" done="Saved." onSubmit={v => send(`${path}/checklist`, Object.fromEntries(['identity', 'site', 'fasting', 'allergies'].map(k => [k, k in v])))}>
                  {[['identity', 'Identity confirmed'], ['site', 'Procedure and site confirmed'], ['fasting', 'Fasting confirmed'], ['allergies', 'Allergies checked']].map(([k, l]) =>
                    <label className="check" key={k}><input type="checkbox" name={k} defaultChecked={p[k]} />{l}</label>)}
                </Form>}
                {open && team && <Action label="Start procedure" run={async () => {
                  const ready = p.consentBy && p.identity && p.site && p.fasting && p.allergies
                  const emergencyReason = ready ? null : window.prompt('Consent or checklist is incomplete. Only for an emergency: why can it not wait?')
                  if (ready || emergencyReason) await send(`${path}/start`, { emergencyReason })
                }} />}
              </>}
              {open && team && p.status === 'IN_PROGRESS' && <Action label="Procedure finished" run={() => send(`${path}/complete`)} />}
              {p.records.map((r: Row, k: number) => <div key={k}><strong>{pretty(r.kind)} record</strong> <span className="muted">{r.by} · {when(r.at)}</span><p style={{ whiteSpace: 'pre-wrap' }}>{r.body}</p></div>)}
              {team && p.status !== 'CANCELLED' && <details><summary>Add {p.isSurgeon ? 'surgical' : 'anaesthesia'} record</summary>
                <Form submit="Add record" onSubmit={add(`${path}/records`, v => ({ kind: p.isSurgeon ? 'SURGICAL' : 'ANAESTHESIA', body: v.body }))}>
                  <label>Record (cannot be edited later)<textarea name="body" rows={5} maxLength={8000} required /></label>
                </Form>
              </details>}
            </li>)
        })}</ul>
      </div>}
    </>
  )
}

export function useChart() {
  const [chart, setChart] = useState('')
  return { chart, openChart: setChart, closeChart: () => setChart('') }
}
