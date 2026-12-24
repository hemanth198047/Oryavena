import { useState } from 'react'
import { api } from '../api'
import { useAuth } from '../auth'
import { Action, Field, Form, List, Select, when } from '../ui'

export default function Security() {
  const { me, reload } = useAuth()
  const [secret, setSecret] = useState<{ secret: string; otpauthUri: string }>()
  if (!me) return null
  return (
    <>
      <h1>Settings and security</h1>
      <div className="card">
        <h2>Preferences</h2>
        <Form submit="Save" done="Saved." onSubmit={async (v) => {
          await api('PUT', '/me/preferences', { ...v, largeText: 'largeText' in v, highContrast: 'highContrast' in v, elderlyMode: 'elderlyMode' in v })
          await reload()
        }}>
          <Field label="Name" name="displayName" defaultValue={me.displayName} required />
          <Select label="Preferred language (app text is English only for now)" name="preferredLanguage" defaultValue={me.preferredLanguage}
            options={[['en', 'English'], ['hi', 'हिन्दी'], ['kn', 'ಕನ್ನಡ'], ['te', 'తెలుగు'], ['ta', 'தமிழ்']]} />
          {([['largeText', 'Large text'], ['highContrast', 'High contrast'], ['elderlyMode', 'Larger controls']] as const).map(([k, l]) =>
            <label className="check" key={k}><input type="checkbox" name={k} defaultChecked={me[k]} />{l}</label>)}
        </Form>
      </div>
      <div className="card">
        <h2>Two-step sign-in</h2>
        {me.mfaEnabled ? <>
          <p className="success">On.</p>
          <Form submit="Turn off" onSubmit={async v => { await api('POST', '/me/mfa/disable', v); await reload() }}>
            <Field label="Password" name="password" type="password" required />
          </Form>
        </> : !secret ?
          <Form submit="Set up" onSubmit={async v => setSecret(await api('POST', '/me/mfa/setup', v))}>
            <Field label="Confirm your password" name="password" type="password" required />
          </Form> : <>
            <p>Add this key to an authenticator app, then enter the code it shows.</p>
            <p><code>{secret.secret}</code></p>
            <p><a href={secret.otpauthUri}>Open in authenticator app</a></p>
            <Form submit="Turn on" onSubmit={async v => { await api('POST', '/me/mfa/confirm', v); setSecret(undefined); await reload() }}>
              <Field label="6-digit code" name="code" inputMode="numeric" required />
            </Form>
          </>}
      </div>
      <div className="card">
        <h2>Change password</h2>
        <Form submit="Change password" done="Changed. Other devices were signed out."
          onSubmit={async (v, f) => { await api('POST', '/me/password', v); f.reset() }}>
          <Field label="Current password" name="currentPassword" type="password" autoComplete="current-password" required />
          <Field label="New password" name="newPassword" type="password" autoComplete="new-password" minLength={12} maxLength={72} required />
        </Form>
      </div>
      <div className="card">
        <h2>Signed-in devices</h2>
        <List path="/me/sessions" empty="No active sessions.">{(s, again) =>
          <div className="row">
            <div>{s.userAgent ?? 'Unknown device'}<div className="muted">Last used {when(s.lastUsedAt)}</div></div>
            {s.current ? <span className="tag">This device</span> :
              <Action danger label="Sign out" run={async () => { await api('DELETE', `/me/sessions/${s.id}`); again() }} />}
          </div>}
        </List>
      </div>
    </>
  )
}
