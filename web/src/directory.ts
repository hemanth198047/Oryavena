import { pretty, Row } from './ui'

export const LANGUAGES: [string, string][] = [['en', 'English'], ['hi', 'Hindi'], ['kn', 'Kannada'], ['te', 'Telugu'], ['ta', 'Tamil'], ['ml', 'Malayalam'], ['mr', 'Marathi'], ['bn', 'Bengali'], ['ur', 'Urdu']]
export const MODES = ['IN_PERSON', 'VIDEO', 'AUDIO', 'HOME_VISIT']
export const FACILITY_TYPES = ['CLINIC', 'HOSPITAL', 'PHARMACY', 'LABORATORY', 'RADIOLOGY', 'THERAPY_CENTRE']
export const ACCESS = ['WHEELCHAIR', 'LIFT', 'ACCESSIBLE_TOILET', 'ACCESSIBLE_PARKING', 'SIGN_LANGUAGE']
export const SYSTEMS = ['ALLOPATHY', 'DENTISTRY', 'AYURVEDA', 'YOGA_NATUROPATHY', 'UNANI', 'SIDDHA', 'SOWA_RIGPA', 'HOMOEOPATHY', 'NURSING', 'ALLIED']

export const rupees = (minor?: number | null) => (minor == null ? 'Fee not listed' : `₹${(minor / 100).toLocaleString('en-IN')}`)
export const list = (csv?: string) => (csv ? csv.split(',') : [])
export const labels = (csv?: string) => list(csv).map(pretty).join(', ')
export const languageNames = (csv?: string) => list(csv).map(c => LANGUAGES.find(l => l[0] === c)?.[1] ?? c).join(', ')
export const directions = (f: Row) => `https://www.google.com/maps/dir/?api=1&destination=${f.lat},${f.lng}`

/** Emergency availability is the facility's own statement and goes stale after 30 days. */
export function emergencyNote(f: Row) {
  if (!f.hasEmergency) return ''
  const fresh = f.emergencyConfirmedAt && Date.now() - Date.parse(f.emergencyConfirmedAt) < 30 * 864e5
  return fresh ? 'Emergency department (reported recently). Call ahead.' : 'Emergency department listed, not recently confirmed. Call ahead.'
}
