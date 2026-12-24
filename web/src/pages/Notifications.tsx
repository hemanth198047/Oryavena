import { useEffect } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { Form, List, Row, useLoad, when } from '../ui'

function Preferences() {
  const { data: p } = useLoad<Row>('/me/notifications/preferences')
  if (!p) return null
  return (
    <div className="card">
      <h2>Preferences</h2>
      <Form submit="Save" done="Saved." onSubmit={async (v) => { await api('PUT', '/me/notifications/preferences', { external: 'external' in v, reminders: 'reminders' in v }) }}>
        <label className="check"><input type="checkbox" name="reminders" defaultChecked={p.reminders} />Visit and follow-up reminders</label>
        <label className="check"><input type="checkbox" name="external" defaultChecked={p.external} disabled={!p.externalAvailable} />
          Also send by SMS or email{!p.externalAvailable && ' (not connected yet)'}</label>
      </Form>
    </div>
  )
}

export default function Notifications() {
  useEffect(() => {
    const t = setTimeout(() => { api('POST', '/me/notifications/read').catch(() => {}) }, 1500)
    return () => clearTimeout(t)
  }, [])
  return (
    <>
      <h1>Notifications</h1>
      <div className="card">
        <List path="/me/notifications" empty="Nothing yet.">{m => <>
          {!m.read && <span className="tag">New</span>} {m.link ? <Link to={m.link}>{m.message}</Link> : m.message}
          <div className="muted">{when(m.createdAt)}</div></>}
        </List>
      </div>
      <Preferences />
    </>
  )
}
