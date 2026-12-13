import { useEffect, useState } from 'react'
import { api, ApiError, setAuth, rupees, toPaise } from './api'

type Any = Record<string, any>
type Me = { id: number; username: string; role: string; branchIds: number[]; insurerId: number | null }

// Mirror of the server's allowed moves, for buttons only. The server decides.
const NEXT: Record<string, string[]> = {
  REGISTERED: ['UNDER_REVIEW', 'CANCELLED'], UNDER_REVIEW: ['QUERY_RAISED', 'DENIED', 'CANCELLED'],
  QUERY_RAISED: ['UNDER_REVIEW', 'CANCELLED'], INITIALLY_APPROVED: ['ENHANCEMENT_REQUESTED', 'FINAL_BILL_RECEIVED'],
  FINAL_BILL_RECEIVED: ['DENIED'], FINALLY_APPROVED: ['CLOSED'], DENIED: ['CLOSED'],
}
const CATEGORIES = ['ROOM', 'ICU', 'PROFESSIONAL_FEES', 'INVESTIGATIONS', 'PHARMACY', 'CONSUMABLES', 'OTHER']
const msg = (e: unknown) => (e instanceof Error ? e.message : String(e))

function Err({ text }: { text: string }) { return text ? <p className="err">{text}</p> : null }

function Login({ onDone }: { onDone: (m: Me) => void }) {
  const [u, setU] = useState(''); const [p, setP] = useState(''); const [err, setErr] = useState('')
  async function go(e: React.FormEvent) {
    e.preventDefault(); setAuth(u, p)
    try { onDone(await api<Me>('/api/me')) }
    catch (x) { setErr(x instanceof ApiError && x.status === 401 ? 'Wrong user name or password' : msg(x)) }
  }
  return (
    <main><section><h2>Sign in</h2>
      <form onSubmit={go}>
        <input placeholder="User name" value={u} onChange={e => setU(e.target.value)} />
        <input placeholder="Password" type="password" value={p} onChange={e => setP(e.target.value)} />
        <button>Sign in</button>
      </form><Err text={err} /></section></main>
  )
}

function Register({ onOpen }: { onOpen: (id: number) => void }) {
  const [q, setQ] = useState(''); const [found, setFound] = useState<Any[]>([]); const [sel, setSel] = useState<Any | null>(null)
  const [branches, setBranches] = useState<Any[]>([]); const [branch, setBranch] = useState(''); const [date, setDate] = useState(''); const [err, setErr] = useState('')
  useEffect(() => { api<Any[]>('/api/branches').then(b => { setBranches(b); if (b.length) setBranch(String(b[0].id)) }).catch(e => setErr(msg(e))) }, [])
  async function search() { setErr(''); setSel(null); try { setFound(await api<Any[]>('/api/members/search?q=' + encodeURIComponent(q))) } catch (e) { setErr(msg(e)) } }
  async function register() {
    setErr('')
    try { const r = await api<Any>('/api/claims', { method: 'POST', body: { memberPk: sel!.id, branchId: Number(branch), admissionDate: date } }); onOpen(r.id) }
    catch (e) { setErr(msg(e)) }
  }
  return (
    <section><h3>Register a request</h3>
      <input placeholder="Member ID, name and employer, or mobile" size={40} value={q} onChange={e => setQ(e.target.value)} onKeyDown={e => e.key === 'Enter' && search()} />
      <button onClick={search}>Find member</button>
      {found.length > 0 && <table><thead><tr><th>Member</th><th>Name</th><th>Relation</th><th>Corporate</th><th>Cover</th><th></th></tr></thead><tbody>
        {found.map(m => <tr key={m.id}><td>{m.member_id}</td><td>{m.name}</td><td>{m.relation}</td><td>{m.corporate_name}</td>
          <td>{m.start_dt} to {m.end_dt}</td><td><button className="light" onClick={() => setSel(m)}>Select</button></td></tr>)}</tbody></table>}
      {sel && <p>Selected: <b>{sel.member_id}</b> ({sel.name}). Branch
        <select value={branch} onChange={e => setBranch(e.target.value)}>{branches.map(b => <option key={b.id} value={b.id}>{b.code}</option>)}</select>
        Admission date <input type="date" value={date} onChange={e => setDate(e.target.value)} />
        <button onClick={register} disabled={!date}>Register</button></p>}
      <Err text={err} /></section>
  )
}

function ClaimList({ onOpen }: { onOpen: (id: number) => void }) {
  const [rows, setRows] = useState<Any[]>([]); const [err, setErr] = useState('')
  useEffect(() => { api<Any[]>('/api/claims').then(setRows).catch(e => setErr(msg(e))) }, [])
  return (
    <section><h3>Claims</h3><Err text={err} />
      <table><thead><tr><th>Number</th><th>Stage</th><th>Admission</th><th></th></tr></thead><tbody>
        {rows.map(c => <tr key={c.id}><td>{c.claim_number}</td><td><span className="pill">{c.stage}</span></td><td>{c.admission_date}</td>
          <td><button className="light" onClick={() => onOpen(c.id)}>Open</button></td></tr>)}</tbody></table></section>
  )
}

type L = { category: string; description: string; amount: string; days: string; rate: string; implant: boolean }
const blank = (): L => ({ category: 'OTHER', description: '', amount: '', days: '', rate: '', implant: false })

function BillForm({ claimId, onSaved }: { claimId: number; onSaved: () => void }) {
  const [lines, setLines] = useState<L[]>([{ ...blank(), category: 'ROOM' }]); const [within, setWithin] = useState('')
  const [acRate, setAcRate] = useState(''); const [err, setErr] = useState('')
  const set = (i: number, p: Partial<L>) => setLines(ls => ls.map((l, k) => (k === i ? { ...l, ...p } : l)))
  async function save() {
    setErr('')
    const out: Any[] = []
    for (const l of lines) {
      if (l.category === 'ROOM') {
        const r = toPaise(l.rate), d = Number(l.days)
        if (r == null || !Number.isInteger(d) || d <= 0) return setErr('Room line needs whole days and a rate per day')
        out.push({ category: 'ROOM', description: l.description || 'Room rent', days: d, ratePaise: r })
      } else {
        const a = toPaise(l.amount)
        if (a == null || !l.description.trim()) return setErr('Every line needs a description and an amount')
        out.push({ category: l.category, description: l.description, billedPaise: a, implant: l.implant })
      }
    }
    const body: Any = { lines: out }
    if (within) body.roomWithinCategory = within === 'yes'
    if (acRate) { const r = toPaise(acRate); if (r == null) return setErr('Single AC rate is not valid'); body.singleAcRatePaise = r }
    try { await api('/api/claims/' + claimId + '/bill', { method: 'POST', body }); onSaved() } catch (e) { setErr(msg(e)) }
  }
  return (
    <section><h3>Enter the final bill</h3>
      {lines.map((l, i) => <div key={i}>
        <select value={l.category} onChange={e => set(i, { category: e.target.value })}>{CATEGORIES.map(c => <option key={c}>{c}</option>)}</select>
        <input placeholder="Description" value={l.description} onChange={e => set(i, { description: e.target.value })} />
        {l.category === 'ROOM'
          ? <><input placeholder="Days" size={4} value={l.days} onChange={e => set(i, { days: e.target.value })} />
              <input placeholder="Rate per day (Rs.)" size={12} value={l.rate} onChange={e => set(i, { rate: e.target.value })} /></>
          : <><input placeholder="Amount (Rs.)" size={12} value={l.amount} onChange={e => set(i, { amount: e.target.value })} />
              <label><input type="checkbox" checked={l.implant} onChange={e => set(i, { implant: e.target.checked })} />Implant</label></>}
        <button className="light" onClick={() => setLines(ls => ls.filter((_, k) => k !== i))}>Remove</button>
      </div>)}
      <button className="light" onClick={() => setLines(ls => [...ls, blank()])}>Add line</button>
      <p>Single AC policies only: room within the single AC category?
        <select value={within} onChange={e => setWithin(e.target.value)}><option value="">Not applicable</option><option value="yes">Yes</option><option value="no">No</option></select>
        {within === 'no' && <input placeholder="Single AC rate (Rs.)" value={acRate} onChange={e => setAcRate(e.target.value)} />}</p>
      <button onClick={save}>Calculate and save</button><Err text={err} /></section>
  )
}

function BillView({ bill }: { bill: Any }) {
  return (
    <section><h3>Bill, version {bill.version}</h3>
      <p>Room rule used: <b>{bill.room_rule}</b></p>
      <table><thead><tr><th>#</th><th>Category</th><th>Item</th><th className="right">Billed</th><th className="right">Deducted</th><th>Reason</th><th className="right">Admissible</th></tr></thead><tbody>
        {bill.lines.map((l: Any) => <tr key={l.line_no}><td>{l.line_no}</td><td>{l.category}</td><td>{l.description}</td>
          <td className="right">{rupees(l.billed_paise)}</td><td className="right">{rupees(l.deducted_paise)}</td><td>{l.reason}</td><td className="right">{rupees(l.admissible_paise)}</td></tr>)}
        <tr><td colSpan={3}><b>Total</b></td><td className="right">{rupees(bill.billed_paise)}</td><td className="right">{rupees(bill.deducted_paise)}</td><td></td><td className="right">{rupees(bill.admissible_paise)}</td></tr>
      </tbody></table>
      <p>Co-pay {bill.copay_pct}%: {rupees(bill.copay_paise)}. Final approved amount: <b>{rupees(bill.final_paise)}</b>
        {bill.capped && ' (limited by the balance of sum insured)'}. Amount to collect from the patient: <b>{rupees(bill.patient_paise)}</b>.</p></section>
  )
}

function ClaimView({ id, me, onBack }: { id: number; me: Me; onBack: () => void }) {
  const [c, setC] = useState<Any | null>(null); const [hist, setHist] = useState<Any[]>([]); const [bill, setBill] = useState<Any | null>(null)
  const [reason, setReason] = useState(''); const [amount, setAmount] = useState(''); const [err, setErr] = useState('')
  async function load() {
    try {
      setC(await api<Any>('/api/claims/' + id)); setHist(await api<Any[]>(`/api/claims/${id}/history`))
      try { setBill(await api<Any>(`/api/claims/${id}/bill`)) } catch { setBill(null) }
    } catch (e) { setErr(msg(e)) }
  }
  useEffect(() => { load() }, [id])
  async function act(path: string, body?: unknown) { setErr(''); try { await api(`/api/claims/${id}/${path}`, { method: 'POST', body: body ?? {} }); setReason(''); setAmount(''); await load() } catch (e) { setErr(msg(e)) } }
  if (!c) return <main><button className="light" onClick={onBack}>Back</button><Err text={err} /></main>
  const readOnly = ['INSURER_VIEWER', 'ACCOUNTS'].includes(me.role)
  const canApprove = ['MEDICAL_OFFICER', 'SENIOR_MEDICAL_OFFICER'].includes(me.role)
  const approving = c.stage === 'UNDER_REVIEW' || c.stage === 'ENHANCEMENT_REQUESTED'
  return (
    <main><button className="light" onClick={onBack}>Back</button>
      <section><h2>{c.claim_number} <span className="pill">{c.stage}</span></h2>
        <p>Admission {c.admission_date}. Held {rupees(c.held_paise)}. Available balance {rupees(c.available_paise)}.
          {c.response_seconds != null && ` First response in ${Math.round(c.response_seconds / 60)} min (query time left out).`}</p>
        {c.warning && <p className="warn">{c.warning}</p>}
        {!readOnly && <>
          <input placeholder="Reason (needed for deny or cancel)" size={34} value={reason} onChange={e => setReason(e.target.value)} />
          {(NEXT[c.stage] ?? []).map(s => <button key={s} onClick={() => act('stage', { toStage: s, reason: reason || null })}>{s.replaceAll('_', ' ')}</button>)}
          {approving && canApprove && <p><input placeholder="Amount to approve (Rs.)" value={amount} onChange={e => setAmount(e.target.value)} />
            <button onClick={() => { const p = toPaise(amount); p ? act('approve', { amountPaise: p }) : setErr('Enter a valid amount') }}>
              {c.stage === 'UNDER_REVIEW' ? 'Approve initial amount' : 'Approve enhancement'}</button></p>}
          {c.stage === 'FINAL_BILL_RECEIVED' && bill && canApprove && <button onClick={() => act('final-approve')}>Final approval</button>}
        </>}
        <Err text={err} /></section>
      {!readOnly && c.stage === 'FINAL_BILL_RECEIVED' && <BillForm claimId={id} onSaved={load} />}
      {bill && <BillView bill={bill} />}
      <section><h3>History</h3><table><thead><tr><th>When</th><th>From</th><th>To</th><th>By (user id)</th><th>Reason</th></tr></thead><tbody>
        {hist.map((h, i) => <tr key={i}><td>{new Date(h.changed_at).toLocaleString()}</td><td>{h.from_stage}</td><td>{h.to_stage}</td><td>{h.changed_by}</td><td>{h.reason}</td></tr>)}</tbody></table></section>
    </main>
  )
}

export default function App() {
  const [me, setMe] = useState<Me | null>(null); const [open, setOpen] = useState<number | null>(null)
  if (!me) return <Login onDone={setMe} />
  return (
    <>
      <header><b>ClaimFlow</b><span>{me.username} ({me.role.replaceAll('_', ' ').toLowerCase()}) <button className="light" onClick={() => { setAuth('', ''); setMe(null); setOpen(null) }}>Sign out</button></span></header>
      {open !== null ? <ClaimView key={open} id={open} me={me} onBack={() => setOpen(null)} />
        : <main>{me.role === 'DESK_EXECUTIVE' && <Register onOpen={setOpen} />}<ClaimList onOpen={setOpen} /></main>}
    </>
  )
}
