import { useState } from 'react'
import { api } from '../api'
import { day, Field, Form, pretty, Row } from '../ui'
import { Medicines } from './VisitParts'

export default function Verify() {
  const [rx, setRx] = useState<Row>()
  return (
    <>
      <h1>Check a prescription</h1>
      <div className="card">
        <Form submit="Check" onSubmit={async v => { setRx(undefined); setRx(await api<Row>('GET', `/public/prescriptions/${encodeURIComponent(v.code.trim())}`)) }}>
          <Field label="Code printed on the prescription" name="code" required maxLength={100} />
        </Form>
      </div>
      {rx && <div className="card" role="status">
        <h2>{rx.status !== 'ISSUED' ? `${pretty(rx.status)}: do not dispense` : rx.dispenseStatus === 'FULL' ? 'Already dispensed: do not dispense again' : rx.dispenseStatus === 'PARTIAL' ? 'Issued, partly dispensed' : 'Issued through Oryavena'}</h2>
        <p>{rx.doctor} · {rx.council} {rx.registrationNumber} · {day(rx.issuedAt)} · consultation: {pretty(rx.consultation)}</p>
        <Medicines items={rx.items} />
        <p className="muted">This confirms what was issued. It does not show the patient's name, only dispensing recorded in Oryavena, and it is not a legally certified digital signature.</p>
      </div>}
    </>
  )
}
