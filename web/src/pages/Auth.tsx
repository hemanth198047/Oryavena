import { useState } from 'react'
import { api, ApiError } from '../api'
import { useAuth } from '../auth'
import { Field, Form } from '../ui'

type Step = { mode: 'login' | 'register' | 'forgot' } | { mode: 'verify' | 'reset'; challengeId: string }

export default function Auth() {
  const { signIn } = useAuth()
  const [step, setStep] = useState<Step>({ mode: 'login' })
  const [needCode, setNeedCode] = useState(false)
  const [notice, setNotice] = useState('')
  const go = (s: Step, n = '') => { setStep(s); setNotice(n) }

  return (
    <div className="card">
      {notice && <div className="success" role="status">{notice}</div>}
      {step.mode === 'login' && <>
        <h1>Sign in</h1>
        <Form submit="Sign in" onSubmit={async v => {
          try {
            const r = await api<{ accessToken: string }>('POST', '/auth/login', v)
            await signIn(r.accessToken)
          } catch (e) {
            if ((e as ApiError).code === 'MFA_CODE_REQUIRED') setNeedCode(true)
            throw e
          }
        }}>
          <Field label="Email or mobile number" name="contact" autoComplete="username" required />
          <Field label="Password" name="password" type="password" autoComplete="current-password" required />
          {needCode && <Field label="Authenticator code" name="totp" inputMode="numeric" autoComplete="one-time-code" required />}
        </Form>
        <p>
          <button className="quiet" onClick={() => go({ mode: 'register' })}>Create an account</button>{' '}
          <button className="quiet" onClick={() => go({ mode: 'forgot' })}>Forgot password</button>
        </p>
      </>}
      {step.mode === 'register' && <>
        <h1>Create your account</h1>
        <Form submit="Send verification code" onSubmit={async v => {
          const r = await api<{ challengeId: string }>('POST', '/auth/register', v)
          go({ mode: 'verify', challengeId: r.challengeId }, 'If this contact can be registered, a code is on its way.')
        }}>
          <Field label="Your name" name="displayName" autoComplete="name" required maxLength={120} />
          <Field label="Email or mobile number" name="contact" autoComplete="username" required />
          <Field label="Password (at least 12 characters)" name="password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required />
        </Form>
      </>}
      {step.mode === 'verify' && <>
        <h1>Enter your code</h1>
        <Form submit="Verify" onSubmit={async v => {
          await api('POST', '/auth/verify', { challengeId: step.challengeId, code: v.code })
          go({ mode: 'login' }, 'Verified. You can sign in now.')
        }}>
          <Field label="6-digit code" name="code" inputMode="numeric" autoComplete="one-time-code" required />
        </Form>
      </>}
      {step.mode === 'forgot' && <>
        <h1>Reset your password</h1>
        <Form submit="Send code" onSubmit={async v => {
          const r = await api<{ challengeId: string }>('POST', '/auth/password/forgot', v)
          go({ mode: 'reset', challengeId: r.challengeId }, 'If an account exists, a code is on its way.')
        }}>
          <Field label="Email or mobile number" name="contact" required />
        </Form>
      </>}
      {step.mode === 'reset' && <>
        <h1>Choose a new password</h1>
        <Form submit="Save password" onSubmit={async v => {
          await api('POST', '/auth/password/reset', { ...v, challengeId: step.challengeId })
          go({ mode: 'login' }, 'Password changed. Sign in with the new one.')
        }}>
          <Field label="6-digit code" name="code" inputMode="numeric" required />
          <Field label="New password" name="password" type="password" minLength={12} maxLength={72} autoComplete="new-password" required />
        </Form>
      </>}
      {step.mode !== 'login' && <p><button className="quiet" onClick={() => go({ mode: 'login' })}>Back to sign in</button></p>}
    </div>
  )
}
