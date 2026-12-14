import { useEffect, useState } from 'react'
import { api, apiBlob, apiForm, apiText } from './api'

type Any = Record<string, any>
const msg = (e: unknown) => (e instanceof Error ? e.message : String(e))

/** A list kept as text, one item per line. */
function ListEditor({ title, note, get, post, replace }: { title: string; note: string; get: string; post: string; replace: boolean }) {
  const [items, setItems] = useState<string[]>([]); const [text, setText] = useState(''); const [err, setErr] = useState('')
  const load = () => api<string[]>(get).then(setItems).catch(e => setErr(msg(e)))
  useEffect(() => { load() }, [])
  async function save() { setErr(''); try { await apiText(post, text); setText(''); await load() } catch (e) { setErr(msg(e)) } }
  return (
    <section className="card"><h3>{title}</h3><p className="sub">{note}</p>
      <div className="row"><textarea rows={5} cols={50} value={text} onChange={e => setText(e.target.value)} placeholder="One per line" />
        <button onClick={save} disabled={!text.trim()}>{replace ? 'Replace list' : 'Add items'}</button></div>
      {err && <p className="err">{err}</p>}
      <p><b>{items.length}</b> now: {items.slice(0, 40).join(', ')}{items.length > 40 ? ' …' : ''}</p></section>
  )
}

function MemberLoad() {
  const [file, setFile] = useState<File | null>(null); const [run, setRun] = useState<Any | null>(null)
  const [runs, setRuns] = useState<Any[]>([]); const [err, setErr] = useState('')
  const loadRuns = () => api<Any[]>('/api/admin/member-load').then(setRuns).catch(e => setErr(msg(e)))
  useEffect(() => { loadRuns() }, [])
  useEffect(() => {
    if (!run || run.status !== 'RUNNING') return
    const t = setInterval(async () => { const r = await api<Any>('/api/admin/member-load/' + run.id); setRun(r); if (r.status !== 'RUNNING') { clearInterval(t); loadRuns() } }, 1500)
    return () => clearInterval(t)
  }, [run?.id, run?.status])
  async function start() {
    setErr(''); const f = new FormData(); f.append('file', file!)
    try { const r = await apiForm<Any>('/api/admin/member-load', f); setRun({ id: r.runId, status: 'RUNNING' }) } catch (e) { setErr(msg(e)) }
  }
  async function report(id: number) {
    const a = document.createElement('a'); a.href = URL.createObjectURL(await apiBlob(`/api/admin/member-load/${id}/report.csv`)); a.download = `load-report-${id}.csv`; a.click()
  }
  return (
    <section className="card"><h3>Member file load</h3>
      <p className="sub">Loads in the background. Loading the same file again changes nothing. The report lists every row and carries no names or phone numbers.</p>
      <input type="file" accept=".csv" onChange={e => setFile(e.target.files?.[0] ?? null)} /><button onClick={start} disabled={!file || run?.status === 'RUNNING'}>Start load</button>
      {run?.status === 'RUNNING' && <p>Loading…</p>}{err && <p className="err">{err}</p>}
      <div className="tablebox"><table><thead><tr><th>Run</th><th>File</th><th>Status</th><th className="right">Total</th><th className="right">Loaded</th><th className="right">With correction</th><th className="right">Left out</th><th></th></tr></thead><tbody>
        {runs.map(r => <tr key={r.id}><td>{r.id}</td><td>{r.file_name}</td><td>{r.status}{r.error ? ` (${r.error})` : ''}</td><td className="right">{r.total}</td><td className="right">{r.loaded}</td>
          <td className="right">{r.corrected}</td><td className="right">{r.left_out}</td><td>{r.status === 'DONE' && <button className="light" onClick={() => report(r.id)}>Report</button>}</td></tr>)}</tbody></table></div></section>
  )
}

function RoomRules() {
  const [ins, setIns] = useState<Any[]>([]); const [rules, setRules] = useState<Any[]>([]); const [err, setErr] = useState('')
  const [insurer, setInsurer] = useState(''); const [rule, setRule] = useState('DIFFERENCE_ONLY'); const [from, setFrom] = useState('')
  const load = () => api<Any[]>('/api/admin/room-rules').then(setRules).catch(e => setErr(msg(e)))
  useEffect(() => { api<Any[]>('/api/admin/insurers').then(i => { setIns(i); if (i[0]) setInsurer(String(i[0].id)) }); load() }, [])
  async function add() { setErr(''); try { await api('/api/admin/room-rules', { method: 'POST', body: { insurerId: Number(insurer), rule, effectiveFrom: from } }); await load() } catch (e) { setErr(msg(e)) } }
  return (
    <section className="card"><h3>Room-rent rules by insurer</h3>
      <p className="sub">With no rule for an insurer, the proportionate rule applies. The rule used is picked by the insurer and the date of admission.</p>
      <select value={insurer} onChange={e => setInsurer(e.target.value)}>{ins.map(i => <option key={i.id} value={i.id}>{i.name}</option>)}</select>
      <select value={rule} onChange={e => setRule(e.target.value)}><option>PROPORTIONATE</option><option>DIFFERENCE_ONLY</option></select>
      <input type="date" value={from} onChange={e => setFrom(e.target.value)} /><button onClick={add} disabled={!from || !insurer}>Add rule</button>
      {err && <p className="err">{err}</p>}
      <div className="tablebox"><table><thead><tr><th>Insurer</th><th>Rule</th><th>Effective from</th></tr></thead><tbody>
        {rules.map(r => <tr key={r.id}><td>{r.insurer}</td><td>{r.rule}</td><td>{r.effective_from}</td></tr>)}</tbody></table></div></section>
  )
}

export default function Admin() {
  const [tab, setTab] = useState('load')
  const tabs: [string, string][] = [['load', 'Member file load'], ['items', 'Non-payable items'], ['rules', 'Room-rent rules'], ['docs', 'Required documents'], ['hosp', 'Network hospitals']]
  return (
    <main><div><h1>Admin</h1><p className="sub">Settings the claims desk depends on.</p></div>
      <div className="tabs">{tabs.map(([k, l]) => <button key={k} className={tab === k ? '' : 'light'} onClick={() => setTab(k)}>{l}</button>)}</div>
      {tab === 'load' && <MemberLoad />}
      {tab === 'items' && <ListEditor title="Non-payable items" note="Items on this list are deducted in full. An item matches by its name, ignoring capitals and extra spaces." get="/api/admin/non-payable" post="/api/admin/non-payable" replace={false} />}
      {tab === 'rules' && <RoomRules />}
      {tab === 'docs' && <ListEditor title="Required documents (cashless claims)" note="A claim cannot be closed until each of these has a file. This list replaces the current one." get="/api/admin/required-documents" post="/api/admin/required-documents" replace />}
      {tab === 'hosp' && <ListEditor title="Network hospitals" note="Once a list exists, a cashless claim needs a hospital from it. This list replaces the current one; hospitals left out are switched off." get="/api/admin/hospitals" post="/api/admin/hospitals" replace />}
    </main>
  )
}
