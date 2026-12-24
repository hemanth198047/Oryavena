import { useState } from 'react'
import { api, download } from '../api'
import { canEdit, usePerson } from '../person'
import { Action, day, Field, Form, List, pretty, Select } from '../ui'

const CATEGORIES = ['REPORT', 'PRESCRIPTION', 'DISCHARGE_SUMMARY', 'INSURANCE', 'IMAGE', 'OTHER']

export default function Documents() {
  const { person } = usePerson()
  const [n, setN] = useState(0)
  const base = `/patients/${person.id}/documents`
  const edit = canEdit(person, 'DOCUMENTS')
  return (
    <>
      <h1>Documents</h1>
      <div className="card">
        <List path={base} empty="No documents yet." refreshKey={n}>{(d, again) =>
          <div className="row">
            <div><strong>{d.title}</strong> {d.confidential && <span className="tag">Private</span>}
              <div className="muted">{pretty(d.category)} · {day(d.documentDate ?? d.createdAt)} · {Math.ceil(d.size / 1024)} KB · not virus-scanned</div></div>
            <div>
              <Action label="Download" run={() => download(`${base}/${d.id}/content`, `${d.title}.${d.mime.split('/')[1]}`)} />
              {edit && <Action danger label="Remove" confirm="Remove this document from your list?" run={async () => { await api('DELETE', `${base}/${d.id}`); again() }} />}
            </div>
          </div>}
        </List>
      </div>
      {edit && <div className="card">
        <h2>Upload</h2>
        <Form submit="Upload" done="Uploaded." onSubmit={async (_, f) => { await api('POST', base, new FormData(f)); f.reset(); setN(n + 1) }}>
          <Field label="File (PDF, PNG or JPEG, up to 10 MB)" name="file" type="file" accept="application/pdf,image/png,image/jpeg" required />
          <Field label="Title" name="title" required maxLength={200} />
          <Select label="Category" name="category" options={CATEGORIES} />
          <Field label="Date on the document" name="documentDate" type="date" />
          {person.relation !== 'DELEGATE' && <label className="check"><input type="checkbox" name="confidential" value="true" />Keep private from caregivers</label>}
        </Form>
      </div>}
    </>
  )
}
