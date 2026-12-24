import { useCallback, useEffect, useState } from 'react'
import { BackHandler, ScrollView, View } from 'react-native'
import { StatusBar } from 'expo-status-bar'
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context'
import { api, logout, refresh, signedOut } from './src/api'
import { Appointments, Emergency, Find, Home, SignIn, Visits } from './src/screens'
import { Body, Button, Problem, Row } from './src/ui'

type Tab = 'home' | 'appointments' | 'records' | 'find' | 'emergency'

export default function App() {
  const [state, setState] = useState<'loading' | 'out' | 'in'>('loading')
  const [tab, setTab] = useState<Tab>('home')
  const [people, setPeople] = useState<Row[]>([])
  const [personId, setPersonId] = useState('')
  const [error, setError] = useState('')

  const enter = useCallback(async () => {
    setError('')
    try {
      setPeople(await api<Row[]>('GET', '/patients'))
      setState('in')
    } catch (e: any) { setError(e.message); setState('out') }
  }, [])

  useEffect(() => {
    signedOut.handler = () => { setState('out'); setPeople([]) }
    refresh().then(ok => (ok ? enter() : setState('out')), e => { setError(e.message); setState('out') })
  }, [enter])

  useEffect(() => {
    const sub = BackHandler.addEventListener('hardwareBackPress', () => {
      if (tab === 'home') return false
      setTab('home')
      return true
    })
    return () => sub.remove()
  }, [tab])

  const person = people.find(p => p.id === personId) ?? people.find(p => p.relation === 'SELF') ?? people[0]
  const may = (scope: string) => person?.scopes.split(',').includes(scope)

  return (
    <SafeAreaProvider>
      <SafeAreaView style={{ flex: 1, backgroundColor: '#f4f8f9' }}>
        <StatusBar style="dark" />
        <ScrollView contentContainerStyle={{ padding: 16, gap: 12 }} keyboardShouldPersistTaps="handled">
          <Problem text={error} />
          {tab === 'emergency' ? <Emergency />
            : state === 'loading' ? <Body>Loading…</Body>
              : state === 'out' || !person ? <SignIn onDone={() => { setTab('home'); enter() }} />
                : <>
                  {people.length > 1 && <View style={{ gap: 6 }}><Body muted>Showing records for</Body>
                    {people.map(p => <Button key={p.id + p.relation} quiet={p.id !== person.id} title={p.fullName} onPress={() => setPersonId(p.id)} />)}
                  </View>}
                  {tab === 'home' && <Home key={person.id} person={person} />}
                  {tab === 'appointments' && (may('APPOINTMENTS') ? <Appointments key={person.id} person={person} />
                    : <Body>Appointments are not shared with you.</Body>)}
                  {tab === 'records' && (may('HEALTH') ? <Visits key={person.id} person={person} />
                    : <Body>Records are not shared with you.</Body>)}
                  {tab === 'find' && (may('APPOINTMENTS') && person.canWrite
                    ? <Find key={person.id} person={person} onBooked={() => setTab('appointments')} />
                    : <Body>You cannot book for this person.</Body>)}
                  {tab === 'home' && <Button quiet title="Sign out" onPress={async () => { await logout(); setState('out'); setPeople([]); setPersonId('') }} />}
                </>}
        </ScrollView>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6, padding: 8 }}>
          {([['home', 'Home'], ['appointments', 'Visits'], ['records', 'Records'], ['find', 'Find']] as [Tab, string][]).map(([t, label]) =>
            <Button key={t} quiet={tab !== t} title={label} onPress={() => setTab(t)} />)}
          <Button danger title="Emergency" onPress={() => setTab('emergency')} />
        </View>
      </SafeAreaView>
    </SafeAreaProvider>
  )
}
