import { api } from '../api'
import { Action, day, List, when } from '../ui'

/** Waiting-list entries, including a time that is being held. */
export default function Waiting({ base, edit, onBooked }: { base: string; edit: boolean; onBooked: () => void }) {
  return (
    <details className="card" open>
      <summary>Waiting list</summary>
      <List path={`${base}/waitlist`} empty="You are not waiting for any date.">{(w, again) => {
        const mode = w.modes.split(',').includes('IN_PERSON') ? 'IN_PERSON' : null
        return (
          <div>
            {w.doctor} at {w.facility} on {day(w.day)}
            {w.status === 'OFFERED' && <p><strong>{when(w.offeredStartsAt)} is held for you until {when(w.offerExpiresAt)}.</strong></p>}
            {edit && <div className="row wrap">
              {w.status === 'OFFERED' && mode && <Action label="Book this time" run={async () => {
                await api('POST', `${base}/appointments`, { affiliationId: w.affiliationId, startsAt: w.offeredStartsAt, mode, idempotencyKey: `wait-${w.id}-${Date.parse(w.offeredStartsAt)}` })
                again(); onBooked()
              }} />}
              {w.status === 'OFFERED' && !mode && <span className="muted">Book it from the doctor's page.</span>}
              <Action label="Leave list" run={async () => { await api('DELETE', `${base}/waitlist/${w.id}`); again() }} />
            </div>}
          </div>)
      }}
      </List>
    </details>
  )
}
