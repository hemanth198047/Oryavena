import { useEffect } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api'
import { List, when } from '../ui'

export default function Notifications() {
  useEffect(() => {
    const t = setTimeout(() => { api('POST', '/me/notifications/read').catch(() => {}) }, 1500)
    return () => clearTimeout(t)
  }, [])
  return (
    <>
      <h1>Notifications</h1>
      <p className="muted">Shown here only. SMS, email and phone notifications are not connected yet.</p>
      <div className="card">
        <List path="/me/notifications" empty="Nothing yet.">{m => <>
          {!m.read && <span className="tag">New</span>} {m.link ? <Link to={m.link}>{m.message}</Link> : m.message}
          <div className="muted">{when(m.createdAt)}</div></>}
        </List>
      </div>
    </>
  )
}
