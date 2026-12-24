import { Link, NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth'
import Auth from './pages/Auth'
import Emergency from './pages/Emergency'
import History from './pages/History'
import Organizations from './pages/Organizations'
import Platform from './pages/Platform'
import Security from './pages/Security'

export default function App() {
  const { me, ready, signOut } = useAuth()
  const links: [string, string][] = me
    ? [['/organizations', 'Organizations'], ['/history', 'Access history'], ['/settings', 'Settings'],
      ...(me.platformAdmin ? [['/platform', 'Platform'] as [string, string]] : [])]
    : []
  return (
    <>
      <a className="skip" href="#main">Skip to content</a>
      <header className="top">
        <Link className="brand" to="/">Oryavena</Link>
        <nav aria-label="Main">{links.map(([to, label]) => <NavLink key={to} to={to}>{label}</NavLink>)}</nav>
        <div className="row">
          {me && <button className="quiet" onClick={signOut}>Sign out</button>}
          <Link className="sos" to="/emergency">Emergency</Link>
        </div>
      </header>
      <main id="main">
        <Routes>
          <Route path="/emergency" element={<Emergency />} />
          {!ready ? <Route path="*" element={<p role="status">Loading…</p>} />
            : !me ? <Route path="*" element={<Auth />} />
              : <>
                <Route path="/organizations" element={<Organizations />} />
                <Route path="/history" element={<History />} />
                <Route path="/settings" element={<Security />} />
                <Route path="/platform" element={<Platform />} />
                <Route path="*" element={<Navigate to="/organizations" replace />} />
              </>}
        </Routes>
      </main>
    </>
  )
}
