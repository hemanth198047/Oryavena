import { useState } from 'react'
import { Alert, Linking, View } from 'react-native'
import { api, login } from './api'
import { addDays, Body, Button, Card, Input, Loading, Problem, Row, Title, useLoad, when, ist } from './ui'

/** Works with no network and no sign-in. */
export function Emergency() {
  return (
    <>
      <Title>Emergency</Title>
      <Body>If someone may be in danger, call now. Do not wait for this app or for an appointment.</Body>
      <Button danger title="Call 112 (emergency)" onPress={() => Linking.openURL('tel:112')} />
      <Button danger title="Call 108 (ambulance, where available)" onPress={() => Linking.openURL('tel:108')} />
      <Button quiet title="Call 14416 (mental health support)" onPress={() => Linking.openURL('tel:14416')} />
    </>
  )
}

export function SignIn({ onDone }: { onDone: () => void }) {
  const [contact, setContact] = useState('')
  const [password, setPassword] = useState('')
  const [code, setCode] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  return (
    <>
      <Title>Sign in</Title>
      <Input label="Email or mobile number" value={contact} onChangeText={setContact} autoComplete="username" />
      <Input label="Password" value={password} onChangeText={setPassword} secureTextEntry autoComplete="current-password" />
      <Input label="Authenticator code (only if you turned it on)" value={code} onChangeText={setCode} keyboardType="number-pad" />
      <Problem text={error} />
      <Button title={busy ? 'Please wait…' : 'Sign in'} disabled={busy || !contact || !password} onPress={async () => {
        setBusy(true); setError('')
        try { await login(contact.trim(), password, code.trim()); onDone() } catch (e: any) { setError(e.message) } finally { setBusy(false) }
      }} />
      <Body muted>New here? Create your account on the Oryavena website.</Body>
    </>
  )
}

/** Runs an action, shows what went wrong, and reloads. */
function useAct(reload: () => void) {
  const [error, setError] = useState('')
  const run = async (action: () => Promise<unknown>) => {
    setError('')
    try { await action() } catch (e: any) { setError(e.message) }
    reload()
  }
  return { error, run }
}

export function Home({ person }: { person: Row }) {
  const dash = useLoad<Row>(`/patients/${person.id}/dashboard`)
  const notes = useLoad<Row[]>('/me/notifications')
  return (
    <>
      <Title>{person.fullName}</Title>
      <Loading {...dash} />
      {dash.data?.nextActions.map((a: string) => <Card key={a}><Body>{a}</Body></Card>)}
      {dash.data?.upcoming && <Card><Title>Upcoming</Title>
        {dash.data.upcoming.length === 0 && <Body muted>No upcoming appointments.</Body>}
        {dash.data.upcoming.map((a: Row) => <Body key={a.id}>{when(a.startsAt)} · {a.doctor}, {a.facility}</Body>)}
      </Card>}
      {dash.data?.active && <Card><Title>Health summary</Title>
        {dash.data.active.length === 0 && <Body muted>Nothing recorded. This does not mean there is none.</Body>}
        {dash.data.active.map((e: Row) => <Body key={e.id}>{e.type.toLowerCase()}: {e.title}</Body>)}
      </Card>}
      {!!notes.data?.length && <Card><Title>Notifications</Title>
        {notes.data.slice(0, 5).map(n => <Body key={n.id} muted={n.read}>{n.message}</Body>)}
      </Card>}
      <Button quiet title="Refresh" onPress={() => { dash.reload(); notes.reload() }} />
    </>
  )
}

export function Appointments({ person }: { person: Row }) {
  const base = `/patients/${person.id}/appointments`
  const list = useLoad<Row[]>(base)
  const waiting = useLoad<Row[]>(`/patients/${person.id}/waitlist`)
  const { error, run } = useAct(() => { list.reload(); waiting.reload() })
  return (
    <>
      <Title>Appointments</Title>
      <Problem text={error} />
      <Loading {...list} />
      {waiting.data?.filter(w => w.status === 'OFFERED').map(w => (
        <Card key={w.id}>
          <Body>{when(w.offeredStartsAt)} with {w.doctor} is held for you until {ist(w.offerExpiresAt).time}.</Body>
          {person.canWrite && w.modes.split(',').includes('IN_PERSON') && <Button title="Book this time" onPress={() => run(() =>
            api('POST', base, { affiliationId: w.affiliationId, startsAt: w.offeredStartsAt, idempotencyKey: `wait-${w.id}-${Date.parse(w.offeredStartsAt)}` }))} />}
        </Card>))}
      {list.data?.length === 0 && <Body muted>No appointments yet.</Body>}
      {list.data?.map(a => {
        const upcoming = a.status === 'BOOKED' && new Date(a.startsAt) > new Date()
        return (
          <Card key={a.id}>
            <Body>{a.doctor} · {a.status.toLowerCase().replace(/_/g, ' ')}</Body>
            <Body muted>{when(a.startsAt)} · {a.facility} · {a.mode.toLowerCase().replace(/_/g, ' ')}</Body>
            {!!a.paymentStatus && <Body muted>Payment: {a.paymentStatus.toLowerCase().replace(/_/g, ' ')}</Body>}
            {!!a.meetingUrl && <Button title="Join video call" onPress={() => Linking.openURL(a.meetingUrl)} />}
            {a.status === 'CHECKED_IN' && <Body>Token {a.token} · {a.ahead} ahead of you</Body>}
            {a.delayMinutes > 0 && (upcoming || a.status === 'CHECKED_IN') && <Body>Running about {a.delayMinutes} min late</Body>}
            {a.status === 'BOOKED' && person.canWrite && <Button title="I have arrived" onPress={() => run(() => api('POST', `${base}/${a.id}/check-in`))} />}
            {(upcoming || a.status === 'CHECKED_IN') && person.canWrite && <Button quiet title="Cancel appointment" onPress={() =>
              Alert.alert('Cancel this appointment?', when(a.startsAt), [
                { text: 'Keep it' },
                { text: 'Cancel it', style: 'destructive', onPress: () => { run(() => api('POST', `${base}/${a.id}/cancel`, { reason: null })) } },
              ])} />}
          </Card>)
      })}
      <Button quiet title="Refresh" onPress={list.reload} />
    </>
  )
}

export function Find({ person, onBooked }: { person: Row; onBooked: () => void }) {
  const [q, setQ] = useState('')
  const [results, setResults] = useState<Row[]>()
  const [doctor, setDoctor] = useState<Row>()
  const [error, setError] = useState('')
  if (doctor) return <Book person={person} doctor={doctor} onBack={() => setDoctor(undefined)} onBooked={onBooked} />
  return (
    <>
      <Title>Find a doctor</Title>
      <Input label="Name, clinic or specialty" value={q} onChangeText={setQ} />
      <Button title="Search" onPress={async () => {
        setError('')
        try { setResults(await api<Row[]>('POST', '/public/search/doctors', { q: q.trim() || null })) } catch (e: any) { setError(e.message) }
      }} />
      <Problem text={error} />
      {results?.length === 0 && <Body muted>No checked doctors match. Try fewer words.</Body>}
      {results?.map(d => (
        <Card key={d.id}>
          <Body>{d.name}</Body>
          <Body muted>{d.facilityName}, {d.city}</Body>
          <Button quiet title="See times" onPress={() => setDoctor(d)} />
        </Card>))}
    </>
  )
}

function Book({ person, doctor, onBack, onBooked }: { person: Row; doctor: Row; onBack: () => void; onBooked: () => void }) {
  const places = useLoad<Row[]>(`/public/doctors/${doctor.id}/booking-places`)
  return (
    <>
      <Button quiet title="Back to results" onPress={onBack} />
      <Title>{doctor.name}</Title>
      <Body muted>Booking a clinic visit for {person.fullName}. Pay at the clinic. Use the website for video, phone or home visits.</Body>
      <Loading {...places} />
      {places.data?.length === 0 && <Body muted>In-person booking is not offered. Call the clinic.</Body>}
      {places.data?.filter(p => p.modes.split(',').includes('IN_PERSON')).map(p => <Times key={p.affiliationId} person={person} place={p} onBooked={onBooked} />)}
    </>
  )
}

function Times({ person, place, onBooked }: { person: Row; place: Row; onBooked: () => void }) {
  const [offset, setOffset] = useState(0)
  const date = addDays(offset)
  const slots = useLoad<Row[]>(`/public/affiliations/${place.affiliationId}/slots?date=${date}`)
  const { error, run } = useAct(slots.reload)
  return (
    <Card>
      <Body>{place.name}, {place.city}{place.feeMinor != null ? ` · ₹${place.feeMinor / 100}` : ''}</Body>
      <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}>
        <Button quiet title="Earlier" disabled={offset === 0} onPress={() => setOffset(offset - 1)} />
        <Body>{date}</Body>
        <Button quiet title="Later" disabled={offset === 30} onPress={() => setOffset(offset + 1)} />
      </View>
      <Problem text={error} />
      <Loading {...slots} />
      {slots.data?.length === 0 && <Body muted>No free times on this date.</Body>}
      {slots.data?.map(s => <Button key={s.startsAt} quiet title={ist(s.startsAt).time} onPress={() =>
        Alert.alert('Book this time?', when(s.startsAt), [
          { text: 'Not now' },
          { text: 'Book', onPress: () => { run(async () => {
            // The same key on a retry means the server books once.
            await api('POST', `/patients/${person.id}/appointments`, {
              affiliationId: place.affiliationId, startsAt: s.startsAt, idempotencyKey: `m-${person.id.slice(0, 8)}-${Date.parse(s.startsAt)}-${Math.floor(Date.now() / 60000)}`,
            })
            onBooked()
          }) } },
        ])} />)}
    </Card>
  )
}

export function Visits({ person }: { person: Row }) {
  const list = useLoad<Row[]>(`/patients/${person.id}/visits`)
  return (
    <>
      <Title>Records and prescriptions</Title>
      <Loading {...list} />
      {list.data?.length === 0 && <Body muted>No signed visit records yet.</Body>}
      {list.data?.map(v => (
        <Card key={v.id}>
          <Body>{v.doctor} · {when(v.visitAt)}</Body>
          {!!v.assessment && <Body>Assessment: {v.assessment}</Body>}
          {!!v.advice && <Body>Advice: {v.advice}</Body>}
          {!!v.followUpOn && <Body>Follow up by {v.followUpOn}</Body>}
          {v.prescriptions.map((p: Row) => (
            <View key={p.id} style={{ gap: 4 }}>
              <Body>{p.status === 'ISSUED' ? 'Prescription' : 'CANCELLED prescription, do not use'}</Body>
              {p.items.map((i: Row, n: number) => <Body key={n} muted>{i.medicine} {i.strength}: {i.dose}, {i.frequency}, {i.duration}. {i.instructions}</Body>)}
              {p.status === 'ISSUED' && <Body muted>Code: {p.code}</Body>}
            </View>))}
          {v.referrals.map((r: Row) => <Body key={r.id}>Referral: {r.doctor ?? r.specialty} ({r.urgency.toLowerCase()}). {r.reason}</Body>)}
        </Card>))}
      <Button quiet title="Refresh" onPress={list.reload} />
    </>
  )
}
