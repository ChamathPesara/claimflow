import { useEffect, useState } from 'react'
import { api, ApiError, openBlob, rupees, setAuth, toPaise } from './api'
import Admin from './Admin'
import Corrections from './Corrections'
import Documents from './Documents'

type Any = Record<string, any>
type Me = { id: number; username: string; role: string; branchIds: number[]; insurerId: number | null }

// Mirror of the server's allowed moves, for buttons only. The server decides.
const NEXT: Record<string, string[]> = {
  REGISTERED: ['UNDER_REVIEW', 'CANCELLED'], UNDER_REVIEW: ['QUERY_RAISED', 'DENIED', 'CANCELLED'],
  QUERY_RAISED: ['UNDER_REVIEW', 'CANCELLED'], INITIALLY_APPROVED: ['ENHANCEMENT_REQUESTED', 'FINAL_BILL_RECEIVED'],
  FINAL_BILL_RECEIVED: ['DENIED'], FINALLY_APPROVED: ['CLOSED'], DENIED: ['CLOSED'],
}
const TRACK = ['REGISTERED', 'UNDER_REVIEW', 'QUERY_RAISED', 'INITIALLY_APPROVED', 'ENHANCEMENT_REQUESTED', 'FINAL_BILL_RECEIVED', 'FINALLY_APPROVED', 'CLOSED']
const CATEGORIES = ['ROOM', 'ICU', 'PROFESSIONAL_FEES', 'INVESTIGATIONS', 'PHARMACY', 'CONSUMABLES', 'OTHER']
const msg = (e: unknown) => (e instanceof Error ? e.message : String(e))
const label = (s: string) => s.replace(/_/g, ' ')
const tone = (s: string) => ['INITIALLY_APPROVED', 'FINALLY_APPROVED'].includes(s) ? 'ok' : ['DENIED', 'CANCELLED'].includes(s) ? 'bad' : ['QUERY_RAISED', 'ENHANCEMENT_REQUESTED'].includes(s) ? 'warn' : ''
const Chip = ({ s }: { s: string }) => <span className={'chip ' + tone(s)}>{label(s)}</span>
const Err = ({ text }: { text: string }) => (text ? <p className="err">{text}</p> : null)

function Login({ onDone }: { onDone: (m: Me) => void }) {
  const [u, setU] = useState(''); const [p, setP] = useState(''); const [err, setErr] = useState('')
  async function go(e: React.FormEvent) {
    e.preventDefault(); setAuth(u, p)
    try { onDone(await api<Me>('/api/me')) } catch (x) { setErr(x instanceof ApiError && x.status === 401 ? 'Wrong user name or password' : msg(x)) }
  }
  return (
    <section className="card login"><div className="brand"><div className="logo">CF</div><div><b>ClaimFlow</b><small>Hyderabad TPA Desk</small></div></div>
      <h2 style={{ marginTop: 24 }}>Sign in</h2>
      <form onSubmit={go}><p><input aria-label="User name" placeholder="User name" value={u} onChange={e => setU(e.target.value)} /></p>
        <p><input aria-label="Password" placeholder="Password" type="password" value={p} onChange={e => setP(e.target.value)} /></p><button>Sign in</button></form>
      <Err text={err} /></section>
  )
}

function Register({ onOpen }: { onOpen: (id: number) => void }) {
  const [q, setQ] = useState(''); const [found, setFound] = useState<Any[]>([]); const [sel, setSel] = useState<Any | null>(null)
  const [branches, setBranches] = useState<Any[]>([]); const [hosp, setHosp] = useState<Any[]>([]); const [branch, setBranch] = useState('')
  const [hospital, setHospital] = useState(''); const [date, setDate] = useState(''); const [diag, setDiag] = useState(''); const [plan, setPlan] = useState(''); const [err, setErr] = useState('')
  useEffect(() => {
    api<Any[]>('/api/branches').then(b => { setBranches(b); if (b.length) setBranch(String(b[0].id)) }).catch(e => setErr(msg(e)))
    api<Any[]>('/api/hospitals').then(setHosp).catch(() => undefined)
  }, [])
  async function search(e?: React.FormEvent) { e?.preventDefault(); setErr(''); setSel(null); try { setFound(await api<Any[]>('/api/members/search?q=' + encodeURIComponent(q))) } catch (x) { setErr(msg(x)) } }
  async function register() {
    setErr('')
    try {
      const r = await api<Any>('/api/claims', { method: 'POST', body: { memberPk: sel!.id, branchId: Number(branch), admissionDate: date,
        hospitalId: hospital ? Number(hospital) : null, diagnosis: diag || null, plannedTreatment: plan || null } })
      onOpen(r.id)
    } catch (x) { setErr(msg(x)) }
  }
  return (
    <section className="card"><h1>Register a request</h1><p className="sub">Look up an insured member to open a new cashless claim.</p>
      <form onSubmit={search} className="row"><input size={46} aria-label="Search member" placeholder="Member ID, name and employer, or mobile" value={q} onChange={e => setQ(e.target.value)} /><button>Search</button></form>
      {found.length > 0 && <div className="tablebox"><table><thead><tr><th>Member ID</th><th>Name</th><th>Relation</th><th>Corporate</th><th>Cover period</th><th className="right">Action</th></tr></thead><tbody>
        {found.map(m => <tr key={m.id} style={sel?.id === m.id ? { background: 'var(--primary-c)' } : undefined}><td className="mono">{m.member_id}</td><td>{m.name}</td><td>{m.relation}</td><td>{m.corporate_name}</td>
          <td>{m.start_dt} – {m.end_dt}</td><td className="right"><button className={sel?.id === m.id ? '' : 'light'} onClick={() => setSel(m)}>{sel?.id === m.id ? 'Selected' : 'Select'}</button></td></tr>)}</tbody></table></div>}
      {sel && <div className="row" style={{ marginTop: 16 }}>
        <label>Branch <select value={branch} onChange={e => setBranch(e.target.value)}>{branches.map(b => <option key={b.id} value={b.id}>{b.code}</option>)}</select></label>
        <label>Admission date <input type="date" value={date} onChange={e => setDate(e.target.value)} /></label>
        {hosp.length > 0 && <label>Hospital <select value={hospital} onChange={e => setHospital(e.target.value)}><option value="">Choose…</option>{hosp.map(h => <option key={h.id} value={h.id}>{h.name}</option>)}</select></label>}
        <input placeholder="Diagnosis" value={diag} onChange={e => setDiag(e.target.value)} /><input placeholder="Planned treatment" value={plan} onChange={e => setPlan(e.target.value)} />
        <button onClick={register} disabled={!date}>Register</button></div>}
      <Err text={err} /></section>
  )
}

function ClaimList({ onOpen }: { onOpen: (id: number) => void }) {
  const [rows, setRows] = useState<Any[]>([]); const [err, setErr] = useState(''); const [f, setF] = useState('')
  useEffect(() => { api<Any[]>('/api/claims').then(setRows).catch(e => setErr(msg(e))) }, [])
  const stages = Array.from(new Set(rows.map(r => r.stage))); const shown = f ? rows.filter(r => r.stage === f) : rows
  return (
    <section className="card"><h1>Claims</h1><Err text={err} />
      <div className="filters"><button className={f ? 'light' : ''} onClick={() => setF('')}>All</button>{stages.map(s => <button key={s} className={f === s ? '' : 'light'} onClick={() => setF(s)}>{label(s)}</button>)}</div>
      <div className="tablebox"><table><thead><tr><th>Claim number</th><th>Member</th><th>Corporate</th><th>Stage</th><th>Admission</th><th>Registered</th><th></th></tr></thead><tbody>
        {shown.map(c => <tr key={c.id}><td className="mono">{c.claim_number}</td><td>{c.member_name}</td><td>{c.corporate_name}</td><td><Chip s={c.stage} /></td><td>{c.admission_date}</td>
          <td>{new Date(c.created_at).toLocaleString()}</td><td className="right"><button className="light" onClick={() => onOpen(c.id)}>Open</button></td></tr>)}
        {shown.length === 0 && <tr><td colSpan={7}>No claims in this stage</td></tr>}</tbody></table></div></section>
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
    <section className="card"><h3>Enter the final bill</h3><p className="sub">Amounts in rupees. The system calculates the deductions by rule.</p>
      {lines.map((l, i) => <div key={i} className="row">
        <select value={l.category} onChange={e => set(i, { category: e.target.value })}>{CATEGORIES.map(c => <option key={c} value={c}>{label(c)}</option>)}</select>
        <input placeholder="Description" value={l.description} onChange={e => set(i, { description: e.target.value })} />
        {l.category === 'ROOM'
          ? <><input placeholder="Days" size={4} value={l.days} onChange={e => set(i, { days: e.target.value })} /><input placeholder="Rate per day (Rs.)" size={14} value={l.rate} onChange={e => set(i, { rate: e.target.value })} /></>
          : <><input placeholder="Amount (Rs.)" size={14} value={l.amount} onChange={e => set(i, { amount: e.target.value })} />
              <label><input type="checkbox" checked={l.implant} onChange={e => set(i, { implant: e.target.checked })} />Implant</label></>}
        <button className="sec" onClick={() => setLines(ls => ls.filter((_, k) => k !== i))}>Remove</button></div>)}
      <button className="sec" onClick={() => setLines(ls => [...ls, blank()])}>Add line</button>
      <p>Single AC policies only: was the room within the single AC category?
        <select value={within} onChange={e => setWithin(e.target.value)}><option value="">Not applicable</option><option value="yes">Yes</option><option value="no">No</option></select>
        {within === 'no' && <input placeholder="Single AC rate (Rs.)" value={acRate} onChange={e => setAcRate(e.target.value)} />}</p>
      <button onClick={save}>Calculate and save</button><Err text={err} /></section>
  )
}

function BillView({ bill, claimId }: { bill: Any; claimId: number }) {
  return (
    <section className="card"><div className="row" style={{ justifyContent: 'space-between' }}><h3>Final bill, version {bill.version}</h3>
      <button className="sec" onClick={() => openBlob(`/api/claims/${claimId}/bill-sheet.pdf`)}>Print processing sheet</button></div>
      <p className="sub">Room rule used: <b>{bill.room_rule}</b></p>
      {bill.correction_reason && <p className="banner warn">Recalculated from version {bill.corrects_version}: {bill.correction_reason}</p>}
      <div className="tablebox"><table><thead><tr><th>#</th><th>Category</th><th>Item</th><th className="right">Billed</th><th className="right">Deducted</th><th>Reason</th><th className="right">Admissible</th></tr></thead><tbody>
        {bill.lines.map((l: Any) => <tr key={l.line_no}><td>{l.line_no}</td><td>{label(l.category)}</td><td>{l.description}</td><td className="right">{rupees(l.billed_paise)}</td><td className="right">{rupees(l.deducted_paise)}</td>
          <td>{l.reason && <span className={'chip ' + (l.reason === 'Non-payable' ? 'bad' : 'warn')}>{l.reason}</span>}</td><td className="right">{rupees(l.admissible_paise)}</td></tr>)}
        <tr><td colSpan={3}><b>Total</b></td><td className="right"><b>{rupees(bill.billed_paise)}</b></td><td className="right"><b>{rupees(bill.deducted_paise)}</b></td><td></td><td className="right"><b>{rupees(bill.admissible_paise)}</b></td></tr></tbody></table></div>
      <div className="cards"><div className="stat"><small>Co-pay {bill.copay_pct}%</small><b>{rupees(bill.copay_paise)}</b></div>
        <div className="stat"><small>Final approved amount</small><b>{rupees(bill.final_paise)}</b>{bill.capped && <small>Limited by the balance of sum insured</small>}</div>
        <div className="stat"><small>To collect from the patient</small><b>{rupees(bill.patient_paise)}</b></div></div></section>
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
  if (!c) return <main><div><button className="sec" onClick={onBack}>Back</button></div><Err text={err} /></main>
  const readOnly = ['INSURER_VIEWER', 'ACCOUNTS'].includes(me.role)
  const canApprove = ['MEDICAL_OFFICER', 'SENIOR_MEDICAL_OFFICER'].includes(me.role)
  const approving = c.stage === 'UNDER_REVIEW' || c.stage === 'ENHANCEMENT_REQUESTED'
  const idx = TRACK.indexOf(c.stage); const rs = c.response_seconds
  const mins = rs != null ? Math.round(rs / 60) : Math.round((Date.now() - new Date(c.created_at).getTime()) / 60000)
  return (
    <main><div><button className="sec" onClick={onBack}>Back</button></div>
      <section className="card"><div className="row" style={{ justifyContent: 'space-between' }}>
        <div><h2 className="mono">{c.claim_number} <Chip s={c.stage} /></h2>
          <p className="sub">{c.member_name} ({c.relation}) · {c.corporate_name} · {c.insurer} · Policy {c.policy_no}<br />Hospital: {c.hospital ?? 'not recorded'} · Admission {c.admission_date}{c.diagnosis ? ` · ${c.diagnosis}` : ''}</p></div>
        <div>{(c.held_paise > 0 || c.final_approved_paise) && <button className="sec" onClick={() => openBlob(`/api/claims/${id}/authorisation.pdf`)}>Print authorisation letter</button>}</div></div>
        <div className="track">{TRACK.map((s, i) => <span key={s} className={i === idx ? 'now' : idx >= 0 && i < idx ? 'done' : ''}>{label(s)}</span>)}</div>
        <div className="cards">
          <div className="stat"><small>Available balance</small><b>{rupees(c.available_paise)}</b><small>Held {rupees(c.held_paise)}</small></div>
          <div className="stat"><small>{rs != null ? 'First response (query time left out)' : 'Waiting for first response'}</small><b>{mins} min</b>
            <div className="bar"><i className={mins > 60 ? 'late' : ''} style={{ width: Math.min(100, (mins / 60) * 100) + '%' }} /></div></div>
          <div className="stat"><small>Co-pay</small><b>{c.copay_pct ?? 0}%</b><small>Room: {c.room_limit_type ? label(c.room_limit_type) : ''}{c.room_limit_value ? ` ${c.room_limit_value}` : ''}</small></div></div>
        {c.warning && <p className="banner warn">{c.warning}</p>}
        {!readOnly && <>
          <div className="row"><input placeholder="Reason (needed for deny, cancel or reopen)" size={38} value={reason} onChange={e => setReason(e.target.value)} />
            {(NEXT[c.stage] ?? []).map(s => <button key={s} className={['DENIED', 'CANCELLED'].includes(s) ? 'danger' : ''} onClick={() => act('stage', { toStage: s, reason: reason || null })}>{label(s)}</button>)}
            {c.stage === 'CLOSED' && me.role === 'SENIOR_MEDICAL_OFFICER' && <button className="sec" onClick={() => act('reopen', { reason })}>Reopen (within 15 days)</button>}</div>
          {approving && canApprove && <div className="row"><input placeholder="Amount to approve (Rs.)" value={amount} onChange={e => setAmount(e.target.value)} />
            <button onClick={() => { const p = toPaise(amount); p ? act('approve', { amountPaise: p }) : setErr('Enter a valid amount') }}>{c.stage === 'UNDER_REVIEW' ? 'Approve initial amount' : 'Approve enhancement'}</button></div>}
          {c.stage === 'FINAL_BILL_RECEIVED' && bill && canApprove && <button onClick={() => act('final-approve')}>Final approval</button>}
        </>}
        <Err text={err} /></section>
      {!readOnly && c.stage === 'FINAL_BILL_RECEIVED' && <BillForm claimId={id} onSaved={load} />}
      {bill && <BillView bill={bill} claimId={id} />}
      <Documents claimId={id} readOnly={readOnly} />
      <section className="card"><h3>History</h3><div className="tablebox"><table><thead><tr><th>When</th><th>From</th><th>To</th><th>By</th><th>Reason</th></tr></thead><tbody>
        {hist.map((h, i) => <tr key={i}><td>{new Date(h.changed_at).toLocaleString()}</td><td>{h.from_stage ? label(h.from_stage) : ''}</td><td>{label(h.to_stage)}</td><td>{h.changed_by_name}</td><td>{h.reason}</td></tr>)}</tbody></table></div></section>
    </main>
  )
}

export default function App() {
  const [me, setMe] = useState<Me | null>(null); const [open, setOpen] = useState<number | null>(null); const [tab, setTab] = useState('desk')
  if (!me) return <Login onDone={setMe} />
  return (
    <>
      <header className="top"><div><div className="row"><div className="brand"><div className="logo">CF</div><div><b>ClaimFlow</b><small>Hyderabad TPA Desk</small></div></div>
        <nav><button className={tab === 'desk' ? 'on' : ''} onClick={() => { setTab('desk'); setOpen(null) }}>Claims desk</button>
          {['MEDICAL_OFFICER', 'SENIOR_MEDICAL_OFFICER', 'ADMIN'].includes(me.role) && <button className={tab === 'corr' ? 'on' : ''} onClick={() => { setTab('corr'); setOpen(null) }}>Bill corrections</button>}
          {me.role === 'ADMIN' && <button className={tab === 'admin' ? 'on' : ''} onClick={() => setTab('admin')}>Admin</button>}</nav></div>
        <div className="row"><span>{me.username}</span><span className="chip">{label(me.role).toLowerCase()}</span>
          <button className="sec" onClick={() => { setAuth('', ''); setMe(null); setOpen(null); setTab('desk') }}>Sign out</button></div></div></header>
      {tab === 'corr' ? <Corrections onOpen={id => { setTab('desk'); setOpen(id) }} /> : tab === 'admin' ? <Admin /> : open !== null ? <ClaimView key={open} id={open} me={me} onBack={() => setOpen(null)} />
        : <main>{me.role === 'DESK_EXECUTIVE' && <Register onOpen={setOpen} />}<ClaimList onOpen={setOpen} /></main>}
    </>
  )
}
