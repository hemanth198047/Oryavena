import { ReactNode, useCallback, useEffect, useState } from 'react'
import { ActivityIndicator, Pressable, StyleSheet, Text, TextInput, TextInputProps, View } from 'react-native'
import { api } from './api'

export type Row = Record<string, any>

/** India time, computed by offset so it does not depend on the phone's locale data. */
export function ist(iso: string | Date) {
  const d = new Date(new Date(iso).getTime() + 19_800_000)
  const h = d.getUTCHours()
  return {
    date: d.toISOString().slice(0, 10),
    time: `${h % 12 || 12}:${String(d.getUTCMinutes()).padStart(2, '0')} ${h < 12 ? 'am' : 'pm'}`,
  }
}
export const when = (iso: string) => `${ist(iso).date}, ${ist(iso).time}`
export const addDays = (n: number) => ist(new Date(Date.now() + n * 86_400_000)).date

export function useLoad<T>(path: string) {
  const [data, setData] = useState<T>()
  const [error, setError] = useState('')
  const reload = useCallback(() => {
    setError('')
    api<T>('GET', path).then(setData, e => setError(e.message))
  }, [path])
  useEffect(() => { setData(undefined); reload() }, [reload])
  return { data, error, reload }
}

export function Loading({ data, error, reload }: { data: unknown; error: string; reload: () => void }) {
  if (error) return <><Problem text={error} /><Button title="Try again" onPress={reload} quiet /></>
  return data === undefined ? <ActivityIndicator accessibilityLabel="Loading" /> : null
}

export const Title = ({ children }: { children: ReactNode }) => <Text accessibilityRole="header" style={s.title}>{children}</Text>
export const Body = ({ children, muted }: { children: ReactNode; muted?: boolean }) => <Text style={[s.body, muted && s.muted]}>{children}</Text>
export const Card = ({ children }: { children: ReactNode }) => <View style={s.card}>{children}</View>
export const Problem = ({ text }: { text: string }) => (text ? <Text accessibilityRole="alert" style={s.problem}>{text}</Text> : null)

export function Button({ title, onPress, quiet, danger, disabled }: {
  title: string; onPress: () => void; quiet?: boolean; danger?: boolean; disabled?: boolean
}) {
  return (
    <Pressable accessibilityRole="button" disabled={disabled} onPress={onPress}
      style={[s.button, quiet && s.quiet, danger && s.danger, disabled && s.disabled]}>
      <Text style={[s.buttonText, quiet && s.quietText]}>{title}</Text>
    </Pressable>
  )
}

export function Input({ label, ...props }: { label: string } & TextInputProps) {
  return <View><Body>{label}</Body><TextInput accessibilityLabel={label} autoCapitalize="none" style={s.input} {...props} /></View>
}

const s = StyleSheet.create({
  title: { fontSize: 24, fontWeight: '700', color: '#12262b' },
  body: { fontSize: 16, color: '#12262b' },
  muted: { color: '#566a70' },
  card: { backgroundColor: '#fff', borderRadius: 12, padding: 14, gap: 8, borderWidth: 1, borderColor: '#dbe5e7' },
  problem: { fontSize: 16, color: '#8f1d16', backgroundColor: '#fdecea', padding: 10, borderRadius: 8 },
  button: { backgroundColor: '#0b6e6e', borderRadius: 10, minHeight: 48, paddingHorizontal: 16, alignItems: 'center', justifyContent: 'center' },
  quiet: { backgroundColor: '#fff', borderWidth: 1, borderColor: '#0b6e6e' },
  danger: { backgroundColor: '#b3261e' },
  disabled: { opacity: 0.5 },
  buttonText: { color: '#fff', fontSize: 16, fontWeight: '600' },
  quietText: { color: '#0b6e6e' },
  input: { borderWidth: 1, borderColor: '#b9cacd', borderRadius: 8, padding: 12, fontSize: 16, backgroundColor: '#fff' },
})
