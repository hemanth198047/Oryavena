import { useEffect, useState } from 'react'
import { Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { api } from './api'
import { useAuth } from './auth'
import { PersonPicker, PersonProvider, usePerson } from './person'
import Auth from './pages/Auth'
import Appointments from './pages/Appointments'
import Card from './pages/Card'
import Consultations from './pages/Consultations'
import Dispensary from './pages/Dispensary'
import PharmacyShop from './pages/PharmacyShop'
import Verify from './pages/Verify'
import Visits from './pages/Visits'
import Tests from './pages/Tests'
import Lab from './pages/Lab'
import Results from './pages/Results'
import Hospital from './pages/Hospital'
import Stays from './pages/Stays'
import Inpatients from './pages/Inpatients'
import Dispatch from './pages/Dispatch'
import Care from './pages/Care'
import CareDesk from './pages/CareDesk'
import CareWork from './pages/CareWork'
import Notifications from './pages/Notifications'
import Worklist from './pages/Worklist'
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
        <Route path="/appointments" element={<Appointments />} />
        <Route path="/visits" element={<Visits />} />
        <Route path="/pharmacy" element={<PharmacyShop />} />
        <Route path="/tests" element={<Tests />} />
        <Route path="/care" element={<Care />} />
        <Route path="/stays" element={<Stays />} />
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

/** Checked on each page change and once a minute. */
function useUnread(userId?: string) {
  const [count, setCount] = useState(0)
  const { pathname } = useLocation()
  useEffect(() => {
    if (!userId) return setCount(0)
    const load = () => { api<{ count: number }>('GET', '/me/notifications/unread').then(r => setCount(r.count), () => {}) }
    load()
    const soon = setTimeout(load, 2000)
    const every = setInterval(load, 60_000)
    return () => { clearTimeout(soon); clearInterval(every) }
  }, [userId, pathname])
  return count
}

export default function App() {
  const { me, ready, signOut } = useAuth()
  const unread = useUnread(me?.id)
  const links: [string, string][] = me
    ? [['/', 'Home'], ['/appointments', 'Appointments'], ['/visits', 'Visits'], ['/pharmacy', 'Pharmacy'], ['/tests', 'Tests'], ['/stays', 'Hospital stays'], ['/care', 'Therapy & home care'], ['/notifications', unread ? `Notifications (${unread})` : 'Notifications'], ['/records', 'Health record'], ['/documents', 'Documents'], ['/timeline', 'Timeline'], ['/profile', 'Profile'], ['/family', 'Family'],
      ['/find', 'Find care'], ['/practice', 'My practice'], ['/desk', 'Clinic desk'], ['/consultations', 'Consultations'], ['/dispensary', 'Dispensary'], ['/results', 'Results'], ['/lab', 'Lab'], ['/inpatients', 'Inpatients'], ['/hospital', 'Hospital'], ['/dispatch', 'Dispatch'], ['/care-desk', 'Care desk'], ['/care-work', 'Care work'], ['/organizations', 'Organizations'], ['/history', 'Access history'], ['/settings', 'Settings'],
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
          <Route path="/verify" element={<Verify />} />
          <Route path="/find" element={<FindCare />} />
          <Route path="/doctors/:id" element={<Doctor />} />
          <Route path="/facilities/:id" element={<Facility />} />
          {!ready ? <Route path="*" element={<p role="status">Loading…</p>} />
            : !me ? <Route path="*" element={<Auth />} />
              : <>
                <Route path="/organizations" element={<Organizations />} />
                <Route path="/practice" element={<Practice />} />
                <Route path="/desk" element={<Worklist />} />
                <Route path="/consultations" element={<Consultations />} />
                <Route path="/dispensary" element={<Dispensary />} />
                <Route path="/dispatch" element={<Dispatch />} />
                <Route path="/care-desk" element={<CareDesk />} />
                <Route path="/care-work" element={<CareWork />} />
                <Route path="/hospital" element={<Hospital />} />
                <Route path="/inpatients" element={<Inpatients />} />
                <Route path="/lab" element={<Lab />} />
                <Route path="/results" element={<Results />} />
                <Route path="/notifications" element={<Notifications />} />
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
