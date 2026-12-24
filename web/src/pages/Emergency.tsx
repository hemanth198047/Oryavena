/** Deliberately static: no login, network, location or AI needed to see these numbers. */
const CONTACTS = [
  ['112', 'National emergency number (police, fire, medical)'],
  ['108', 'Emergency ambulance (available in many states)'],
  ['14416', 'Tele-MANAS mental health helpline'],
]

export default function Emergency() {
  return (
    <>
      <h1>Emergency help in India</h1>
      <p><strong>If someone's life may be in danger, call 112 now.</strong> Do not wait for this app.</p>
      {CONTACTS.map(([n, label]) => (
        <div className="card row" key={n}>
          <div><a className="number" href={`tel:${n}`}>{n}</a><div>{label}</div></div>
          <a className="sos" href={`tel:${n}`}>Call {n}</a>
        </div>
      ))}
      <p className="muted">Pressing call opens your phone's dialler. Oryavena does not place the call or dispatch an ambulance for you.</p>
    </>
  )
}
