import { createContext, ReactNode, useCallback, useContext, useEffect, useState } from 'react'
import { api } from './api'
import { Problem } from './ui'

/** Whose records are on screen. The server re-checks every request; this only drives the UI. */
export interface Person { id: string; fullName: string; relation: 'SELF' | 'GUARDIAN' | 'DELEGATE'; scopes: string; canWrite: boolean }

const Ctx = createContext<{ person: Person; people: Person[]; select: (id: string) => void; reloadPeople: () => Promise<void> }>(null!)
export const usePerson = () => useContext(Ctx)
export const has = (p: Person, scope: string) => p.scopes.split(',').includes(scope)
export const canEdit = (p: Person, scope: string) => p.canWrite && has(p, scope)

export function PersonProvider({ children }: { children: ReactNode }) {
  const [people, setPeople] = useState<Person[]>()
  const [id, select] = useState('')
  const [error, setError] = useState<unknown>()
  const reloadPeople = useCallback(() => api<Person[]>('GET', '/patients').then(setPeople, setError), [])
  useEffect(() => { reloadPeople() }, [reloadPeople])
  if (error) return <Problem error={error} />
  if (!people) return <p role="status">Loading…</p>
  const person = people.find(p => p.id === id) ?? people.find(p => p.relation === 'SELF') ?? people[0]
  return <Ctx.Provider value={{ person, people, select, reloadPeople }}>{children}</Ctx.Provider>
}

export function PersonPicker() {
  const { person, people, select } = usePerson()
  if (people.length < 2) return null
  return (
    <label className="card">Showing records for
      <select value={person.id} onChange={e => select(e.target.value)}>
        {people.map(p => <option key={`${p.id}-${p.relation}-${p.scopes}`} value={p.id}>{p.fullName}{p.relation === 'SELF' ? ' (me)' : ` (${p.relation.toLowerCase()})`}</option>)}
      </select>
    </label>
  )
}
