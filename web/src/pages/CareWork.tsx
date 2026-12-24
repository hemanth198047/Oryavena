import { useState } from 'react'
import { api } from '../api'
import { Action, day, Field, Form, List, pretty, Row, Select, when } from '../ui'

const DISCIPLINES = ['PHYSIOTHERAPY', 'OCCUPATIONAL', 'SPEECH', 'MENTAL_HEALTH', 'NUTRITION', 'YOGA_NATUROPATHY', 'AYURVEDA', 'ELDER_COMPANION']

function Patient({ e, reload }: { e: Row; reload: () => void }) {
  const post = async (path: string, body?: unknown) => { await api('POST', path, body); reload() }
  return (
    <div>
      <strong>{e.patient}</strong> {e.dateOfBirth && <span className="muted">born {day(e.dateOfBirth)}</span>}
      <div className="muted">{e.package} · {pretty(e.discipline)}{e.referral && ` · referred by ${e.referral}`}</div>
      {e.plans[0] ? <div><p>Assessment: {e.plans[0].assessment}</p><p>Goals: {e.plans[0].goals}</p>{e.plans[0].precautions && <p><strong>Precautions:</strong> {e.plans[0].precautions}</p>}<div className="muted">Version {e.plans[0].version}</div></div>
        : <p className="error">No care plan yet.</p>}
      <details><summary>{e.plans[0] ? 'Revise plan' : 'Write plan'}</summary>
        <Form submit="Save plan" onSubmit={v => post(`/care-work/enrolments/${e.id}/plan`, v)}>
          <Field label="Assessment" name="assessment" required defaultValue={e.plans[0]?.assessment} />
          <Field label="Precautions" name="precautions" defaultValue={e.plans[0]?.precautions} />
          <Field label="Goals" name="goals" required defaultValue={e.plans[0]?.goals} />
        </Form></details>
      <ul>{e.sessions.map((s: Row) => <li key={s.id}>{when(s.startsAt)} · {pretty(s.mode)} · {pretty(s.status)}
        <div className="muted">{e.homeAddresses.find((a: Row) => a.sessionId === s.id)?.address}</div>
        {s.notes.map((x: Row, k: number) => <div key={k} className="muted">{x.note}</div>)}
        {s.status === 'BOOKED' && new Date(s.startsAt) <= new Date() && <Form submit="Close session" onSubmit={v => post(`/care-work/sessions/${s.id}/result`, v)}>
          <Select label="Result" name="status" options={['COMPLETED', 'MISSED']} />
          <Field label="Session note" name="note" required />
        </Form>}
      </li>)}</ul>
      {e.scores.length > 0 && <p className="muted">{e.scores.map((s: Row) => `${s.measure}: ${s.score} (${day(s.at)})`).join(' · ')}</p>}
      <Form submit="Record measure" onSubmit={async (v, f) => { await post(`/care-work/enrolments/${e.id}/scores`, { measure: v.measure, score: Number(v.score) }); f.reset() }}>
        <Field label="Outcome measure" name="measure" required /><Field label="Score" name="score" type="number" step="any" required />
      </Form>
      {e.exercises.map((x: Row) => <div key={x.id}>{x.title}, {x.perDay}× daily {x.stoppedAt ? <span className="tag">Stopped</span>
        : <Action label="Stop" run={() => post(`/care-work/exercises/${x.id}/stop`)} />}
        <div className="muted">{x.log.map((l: Row) => `${day(l.doneOn)} pain ${l.pain}`).join(' · ')}</div></div>)}
      <Form submit="Add home exercise" onSubmit={async (v, f) => { await post(`/care-work/enrolments/${e.id}/exercises`, { ...v, perDay: Number(v.perDay) }); f.reset() }}>
        <Field label="Exercise" name="title" required /><Field label="How to do it" name="instructions" required /><Field label="Times a day" name="perDay" type="number" min={1} max={10} defaultValue={1} required />
      </Form>
    </div>
  )
}

export default function CareWork() {
  const [n, setN] = useState(0)
  return (
    <>
      <h1>My care work</h1>
      <div className="card"><h2>Home visits</h2>
        <List path="/care-work/visits" empty="No visits assigned.">{(v, reload) => {
          const post = async (step: string, body: unknown) => { await api('POST', `/home-visits/${v.id}/${step}`, body); reload() }
          return <div>
            <strong>{v.patient}</strong> {v.service} <span className="tag">{pretty(v.status)}</span>
            <div>{when(v.wantedAt)} · {v.address}</div>{v.note && <div className="muted">{v.note}</div>}
            {v.status === 'ASSIGNED' && <Form submit="Check in" onSubmit={f => post('check-in', { code: f.code })}><Field label="Code from the household" name="code" inputMode="numeric" required maxLength={6} /></Form>}
            {v.status === 'CHECKED_IN' && <>
              <Form submit="Check out" onSubmit={f => post('check-out', { note: f.note })}><Field label="What was done" name="note" required /></Form>
              <details><summary>Report a problem</summary><Form submit="Report" done="Your office was told." onSubmit={async (f, el) => { await api('POST', `/home-visits/${v.id}/incidents`, { detail: f.detail, urgent: 'urgent' in f }); el.reset() }}>
                <p className="error">If someone is in danger, call 112 first.</p>
                <Field label="What happened" name="detail" required /><label className="check"><input type="checkbox" name="urgent" />Urgent</label>
              </Form></details></>}
          </div>
        }}</List>
      </div>
      <div className="card"><h2>Therapy patients</h2>
        <List path="/care-work/enrolments" empty="No patients assigned.">{(e, reload) => <Patient e={e} reload={reload} />}</List>
      </div>
      <div className="card"><h2>My credentials</h2>
        <List path="/care/credentials" empty="None submitted." refreshKey={n}>{c => <div>{pretty(c.discipline)} · {c.qualification} · {c.licence} <span className="tag">{pretty(c.status)}</span></div>}</List>
        <Form submit="Submit for checking" done="Submitted." onSubmit={async (v, f) => { await api('POST', '/care/credentials', v); f.reset(); setN(n + 1) }}>
          <Select label="Discipline" name="discipline" options={DISCIPLINES} />
          <Field label="Qualification" name="qualification" required /><Field label="Licence or registration number" name="licence" required />
        </Form>
      </div>
    </>
  )
}

export function CareWorkerChecks() {
  return (
    <div className="card"><h2>Care credential checks</h2>
      <List path="/platform/care-workers" empty="None.">{(w, reload) => {
        const decide = async (decision: string) => { const reason = window.prompt('What was checked, or why (recorded)'); if (reason) { await api('POST', `/platform/care-workers/${w.id}/decision`, { decision, reason }); reload() } }
        return <div><strong>{w.name}</strong> {pretty(w.discipline)} · {w.qualification} · {w.licence} <span className="tag">{pretty(w.status)}</span>
          {w.status !== 'VERIFIED' && <Action label="Verify" run={() => decide('VERIFIED')} />}
          {w.status !== 'SUSPENDED' && <Action danger label="Suspend" run={() => decide('SUSPENDED')} />}</div>
      }}</List>
    </div>
  )
}
