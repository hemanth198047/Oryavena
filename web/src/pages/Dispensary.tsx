import { useState } from 'react'
import { api } from '../api'
import { rupees } from '../directory'
import { Action, day, Field, Form, List, pretty, Problem, Row, Select, useLoad, when } from '../ui'
import { Lines } from './PharmacyShop'

function Quote({ base, order, products, done }: { base: string; order: Row; products: Row[]; done: () => void }) {
  const usable = products.filter(p => p.active && p.category !== 'RESTRICTED' && (order.prescriptionId || p.category === 'OTC'))
  const [lines, setLines] = useState<{ productId: string; quantity: number; note: string }[]>(
    order.lines.length ? order.lines.map((l: Row) => ({ productId: l.productId, quantity: l.quantity, note: l.note ?? '' })) : [{ productId: '', quantity: 1, note: '' }])
  const set = (n: number, change: object) => setLines(lines.map((l, i) => i === n ? { ...l, ...change } : l))
  return (
    <Form submit={order.atCounter ? 'Customer agrees: reserve stock' : 'Send price to customer'} onSubmit={async () => {
      await api('POST', `${base}/orders/${order.id}/quote`, { lines: lines.map(l => ({ ...l, note: l.note || null })) }); done()
    }}>
      {lines.map((l, n) => <fieldset key={n}><legend>Item {n + 1}</legend>
        <Select label="Product" value={l.productId} required onChange={e => set(n, { productId: e.target.value })}
          options={[['', 'Choose'], ...usable.map(p => [p.id, `${p.name} ${p.strength} (${p.available} available, ${rupees(p.priceMinor)})`] as [string, string])]} />
        <Field label="Quantity" type="number" min={1} max={10000} value={l.quantity} onChange={e => set(n, { quantity: Number(e.target.value) })} />
        <Field label="Note (required if different from the prescription)" value={l.note} maxLength={300} onChange={e => set(n, { note: e.target.value })} />
        {lines.length > 1 && <button type="button" className="quiet" onClick={() => setLines(lines.filter((_, i) => i !== n))}>Remove</button>}
      </fieldset>)}
      <button type="button" className="quiet" onClick={() => setLines([...lines, { productId: '', quantity: 1, note: '' }])}>Add item</button>
    </Form>
  )
}

function Orders({ base }: { base: string }) {
  const [n, setN] = useState(0)
  const products = useLoad<Row[]>(`${base}/products`)
  const refresh = () => { setN(x => x + 1); products.reload() }
  return (
    <div className="card">
      <h2>Orders</h2>
      <Form submit="Start from prescription code" onSubmit={async (v, f) => { await api('POST', `${base}/orders/by-code`, { code: v.code }); f.reset(); refresh() }}>
        <Field label="Code on a customer's prescription" name="code" required />
      </Form>
      <button className="quiet" onClick={refresh}>Refresh</button>
      <List path={`${base}/orders`} empty="No orders." refreshKey={n}>{o => {
        const act = async (step: string, body?: unknown) => { await api('POST', `${base}/orders/${o.id}/${step}`, body); refresh() }
        const open = !['COMPLETED', 'REJECTED', 'CANCELLED'].includes(o.status)
        return (
          <div>
            <strong>{o.patient}</strong> <span className="tag">{pretty(o.status)}</span> {o.atCounter && <span className="tag">At counter</span>}
            <div className="muted">{when(o.createdAt)}{o.doctor && ` · prescribed by ${o.doctor}, reg. ${o.registrationNumber}`}{o.totalMinor != null && ` · ${rupees(o.totalMinor)}`}</div>
            {o.address && <div>Deliver to: {o.address}</div>}
            {o.prescribed && <details open={open}><summary>Prescription</summary>
              <ul>{o.prescribed.map((i: Row, k: number) => <li key={k}>{i.medicine} {i.strength}: {i.dose}, {i.frequency}, {i.duration}. {i.instructions}</li>)}</ul></details>}
            <Lines lines={o.lines} />
            {['REQUESTED', 'QUOTED'].includes(o.status) && products.data && <Quote key={o.status} base={base} order={o} products={products.data} done={refresh} />}
            <div className="row wrap">
              {o.status === 'CONFIRMED' && <Action label="Packed and checked" run={() => act('ready')} />}
              {o.status === 'READY' && o.delivery && <Action label="Send for delivery" run={() => act('dispatch')} />}
              {((o.status === 'READY' && !o.delivery) || o.status === 'OUT_FOR_DELIVERY') && <Action label="Hand over" run={async () => {
                const handoverCode = o.delivery ? window.prompt("Customer's delivery code") : null
                if (o.delivery && !handoverCode) return
                const full = !o.prescriptionId || window.confirm('Is the whole prescription now dispensed?\nOK = yes, nothing left. Cancel = only part.')
                await act('complete', { handoverCode, full })
              }} />}
              {['REQUESTED', 'QUOTED', 'CONFIRMED', 'READY'].includes(o.status) && <Action danger label="Reject" run={async () => {
                const reason = window.prompt('Reason shown to the pharmacy record')
                if (reason) await act('reject', { reason })
              }} />}
            </div>
          </div>)
      }}
      </List>
    </div>
  )
}

function StockPanel({ base }: { base: string }) {
  const products = useLoad<Row[]>(`${base}/products`)
  const [n, setN] = useState(0)
  const refresh = () => { setN(x => x + 1); products.reload() }
  return (
    <>
      <div className="card">
        <h2>Products</h2>
        <Problem error={products.error} />
        <ul className="list">{products.data?.map(p => <li key={p.id}>
          <strong>{p.name}</strong> {p.strength} {p.form} · {p.genericName} · {rupees(p.priceMinor)} <span className="tag">{pretty(p.category)}</span>
          {!p.active && <span className="tag">Hidden</span>} <span className="muted">{p.available} available</span>
          <details><summary>Receive stock or change</summary>
            <Form submit="Receive batch" done="Received." onSubmit={async (v, f) => {
              await api('POST', `${base}/products/${p.id}/batches`, { ...v, quantity: Number(v.quantity) }); f.reset(); refresh()
            }}>
              <Field label="Batch number" name="batchNo" required />
              <Field label="Expiry date" name="expiresOn" type="date" required />
              <Field label="Quantity" name="quantity" type="number" min={1} required />
            </Form>
            <Form submit="Save" done="Saved." onSubmit={async v => {
              await api('PUT', `${base}/products/${p.id}`, { price: Math.round(Number(v.price) * 100), reorderLevel: Number(v.reorderLevel), active: 'active' in v }); refresh()
            }}>
              <Field label="Price (₹)" name="price" type="number" step="0.01" min={0} defaultValue={p.priceMinor / 100} required />
              <Field label="Warn when stock is at or below" name="reorderLevel" type="number" min={0} defaultValue={p.reorderLevel} required />
              <label className="check"><input type="checkbox" name="active" defaultChecked={p.active} />Offer this product</label>
            </Form>
          </details>
        </li>)}</ul>
        <h2>Add a product</h2>
        <Form submit="Add product" done="Added." onSubmit={async (v, f) => {
          await api('POST', `${base}/products`, { ...v, price: Math.round(Number(v.price) * 100), reorderLevel: Number(v.reorderLevel) }); f.reset(); refresh()
        }}>
          <Field label="Name" name="name" required />
          <Field label="Ingredient (generic name)" name="genericName" required />
          <Field label="Strength" name="strength" />
          <Field label="Form (tablet, syrup…)" name="form" required />
          <Select label="Supply rule" name="category" options={[['PRESCRIPTION', 'Prescription only'], ['OTC', 'Over the counter'], ['RESTRICTED', 'Restricted: not supplied here']]} />
          <Field label="Price (₹)" name="price" type="number" step="0.01" min={0} required />
          <Field label="Warn when stock is at or below" name="reorderLevel" type="number" min={0} defaultValue={0} />
        </Form>
      </div>
      <div className="card">
        <h2>Batches</h2>
        <List path={`${base}/stock`} empty="No stock." refreshKey={n}>{b => <div>
          {b.name} {b.strength} · batch {b.batchNo} · expires {day(b.expiresOn)} · {b.quantity} ({b.reserved} reserved)
          {b.alert && <span className="tag">{pretty(b.alert)}</span>}
          <div className="row wrap">
            <Action label="Adjust" run={async () => {
              const delta = Number(window.prompt('Change in quantity, for example -2 for breakage'))
              const reason = delta ? window.prompt('Reason') : null
              if (reason) { await api('POST', `${base}/batches/${b.id}/adjust`, { delta, reason }); refresh() }
            }} />
            {b.alert !== 'RECALLED' && <Action danger label="Recall" run={async () => {
              const reason = window.prompt('Recall reason. Everyone who received this batch will be told.')
              if (!reason) return
              const r = await api<{ patientsTold: number }>('POST', `${base}/batches/${b.id}/recall`, { reason })
              window.alert(`${r.patientsTold} customer(s) told.`); refresh()
            }} />}
          </div>
        </div>}
        </List>
      </div>
      <details className="card"><summary>Stock movements</summary>
        <List path={`${base}/movements`} empty="None." refreshKey={n}>{m =>
          <>{when(m.at)} · {pretty(m.kind)} {m.quantity} · {m.name} batch {m.batchNo} · {m.by}{m.note && ` · ${m.note}`}</>}
        </List>
      </details>
    </>
  )
}

export default function Dispensary() {
  const { data, error } = useLoad<Row[]>('/dispensary/pharmacies')
  const [chosen, setChosen] = useState('')
  const [tab, setTab] = useState<'orders' | 'stock'>('orders')
  if (error) return <Problem error={error} />
  if (!data) return <p role="status">Loading…</p>
  const id = chosen || data[0]?.id
  return (
    <>
      <h1>Dispensary</h1>
      {!id ? <p className="muted">Nothing to manage. A verified pharmacy listing and the pharmacist or administrator role are needed.</p> : <>
        <Select label="Pharmacy" value={id} onChange={e => setChosen(e.target.value)} options={data.map(p => [p.id, `${p.name}, ${p.city}`] as [string, string])} />
        <div className="row wrap">
          <button className={tab === 'orders' ? '' : 'quiet'} onClick={() => setTab('orders')}>Orders</button>
          <button className={tab === 'stock' ? '' : 'quiet'} onClick={() => setTab('stock')}>Stock</button>
        </div>
        {tab === 'orders' ? <Orders key={id} base={`/dispensary/${id}`} /> : <StockPanel key={id} base={`/dispensary/${id}`} />}
      </>}
    </>
  )
}
