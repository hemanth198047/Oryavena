import { Link, NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth'
import { PersonPicker, PersonProvider, usePerson } from './person'
import Auth from './pages/Auth'
import Card from './pages/Card'
import Documents from './pages/Documents'
import Family from './pages/Family'
import Home from './pages/Home'
import Profile from './pages/Profile'
import Records from './pages/Records'
import Timeline from './pages/Timeline'
import Emergency from './pages/Emergency'
import FindCare from './pages/FindCare'
import Practice from './pages/Practice'
import { Doctor, Facility } from './pages/Provider'
import History from './pages/History'
import Organizations from './pages/Organizations'
import Platform from './pages/Platform'
import Security from './pages/Security'

function PatientArea() {
  const { person } = usePerson()
  return (
    <>
      <PersonPicker />
      <Routes key={person.id}>
        <Route path="/" element={<Home />} />
        <Route path="/records" element={<Records />} />
        <Route path="/documents" element={<Documents />} />
        <Route path="/timeline" element={<Timeline />} />
        <Route path="/profile" element={<Profile />} />
        <Route path="/family" element={<Family />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </>
  )
}

export default function App() {
  const { me, ready, signOut } = useAuth()
  const links: [string, string][] = me
    ? [['/', 'Home'], ['/records', 'Health record'], ['/documents', 'Documents'], ['/timeline', 'Timeline'], ['/profile', 'Profile'], ['/family', 'Family'],
      ['/find', 'Find care'], ['/practice', 'My practice'], ['/organizations', 'Organizations'], ['/history', 'Access history'], ['/settings', 'Settings'],
      ...(me.platformAdmin ? [['/platform', 'Platform'] as [string, string]] : [])]
    : [['/find', 'Find care'], ['/', 'Sign in']]
  return (
    <>
      <a className="skip" href="#main">Skip to content</a>
      <header className="top">
        <Link className="brand" to="/">Oryavena</Link>
        <nav aria-label="Main">{links.map(([to, label]) => <NavLink key={to} to={to} end={to === '/'}>{label}</NavLink>)}</nav>
        <div className="row">
          {me && <button className="quiet" onClick={signOut}>Sign out</button>}
          <Link className="sos" to="/emergency">Emergency</Link>
        </div>
      </header>
      <main id="main">
        <Routes>
          <Route path="/emergency" element={<Emergency />} />
          <Route path="/card" element={<Card />} />
          <Route path="/find" element={<FindCare />} />
          <Route path="/doctors/:id" element={<Doctor />} />
          <Route path="/facilities/:id" element={<Facility />} />
          {!ready ? <Route path="*" element={<p role="status">Loading…</p>} />
            : !me ? <Route path="*" element={<Auth />} />
              : <>
                <Route path="/organizations" element={<Organizations />} />
                <Route path="/practice" element={<Practice />} />
                <Route path="/history" element={<History />} />
                <Route path="/settings" element={<Security />} />
                <Route path="/platform" element={<Platform />} />
                <Route path="/*" element={<PersonProvider key={me.id}><PatientArea /></PersonProvider>} />
              </>}
        </Routes>
      </main>
    </>
  )
}
