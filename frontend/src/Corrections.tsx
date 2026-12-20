import { useEffect, useState } from 'react'
import { api, rupees } from './api'

type Any = Record<string, any>
const msg = (e: unknown) => (e instanceof Error ? e.message : String(e))

export default function Corrections({ onOpen }: { onOpen: (id: number) => void }) {
  const [rows, setRows] = useState<Any[]>([]); const [reason, setReason] = useState(''); const [err, setErr] = useState('')
  const [pv, setPv] = useState<Record<number, Any>>({}); const [done, setDone] = useState('')
  const load = () => api<Any[]>('/api/bill-corrections').then(setRows).catch(e => setErr(msg(e)))
  useEffect(() => { load() }, [])
  async function preview(id: number) { setErr(''); try { setPv(p => ({ ...p, [id]: undefined as any })); const r = await api<Any>(`/api/claims/${id}/recalculate-bill`, { method: 'POST', body: { preview: true } }); setPv(p => ({ ...p, [id]: r })) } catch (e) { setErr(msg(e)) } }
  async function apply(r: Any) {
    setErr(''); setDone('')
    try { await api(`/api/claims/${r.id}/recalculate-bill`, { method: 'POST', body: { reason } }); setDone(`${r.claim_number} recalculated`); await load() } catch (e) { setErr(msg(e)) }
  }
  return (
    <main><div><h1>Bill corrections</h1><p className="sub">Bills entered under a different room-rent rule from the one that now applies to their insurer and admission date. A recalculation keeps the lines and saves a new bill version with your reason; the earlier version stays.</p></div>
      <section className="card"><div className="row"><input size={50} placeholder="Reason (required to recalculate)" value={reason} onChange={e => setReason(e.target.value)} /></div>
        {err && <p className="err">{err}</p>}{done && <p className="ok">{done}</p>}
        <div className="tablebox"><table><thead><tr><th>Claim</th><th>Stage</th><th>Admission</th><th>Insurer</th><th>Rule used</th><th>Rule now</th><th className="right">Final today</th><th>Preview</th><th></th></tr></thead><tbody>
          {rows.map(r => <tr key={r.id}><td className="mono"><a href="#" onClick={e => { e.preventDefault(); onOpen(r.id) }}>{r.claim_number}</a></td><td>{String(r.stage).replace(/_/g, ' ')}</td><td>{r.admission_date}</td>
            <td>{r.insurer}</td><td>{r.used_rule}</td><td>{r.should_be}</td><td className="right">{rupees(r.final_paise)}</td>
            <td>{pv[r.id] ? `${rupees(pv[r.id].oldFinalPaise)} → ${rupees(pv[r.id].newFinalPaise)}; patient ${rupees(pv[r.id].oldPatientPaise)} → ${rupees(pv[r.id].newPatientPaise)}${pv[r.id].capped ? ' (limited by balance)' : ''}` : ''}</td>
            <td className="right"><button className="sec" onClick={() => preview(r.id)}>Preview</button><button onClick={() => apply(r)} disabled={!reason.trim()}>Recalculate</button></td></tr>)}
          {rows.length === 0 && <tr><td colSpan={9}>No bills need correcting</td></tr>}</tbody></table></div></section></main>
  )
}
