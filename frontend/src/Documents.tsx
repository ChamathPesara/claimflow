import { useEffect, useState } from 'react'
import { api, apiBlob, apiForm } from './api'

type Any = Record<string, any>

export default function Documents({ claimId, readOnly }: { claimId: number; readOnly: boolean }) {
  const [d, setD] = useState<Any | null>(null); const [type, setType] = useState('')
  const [file, setFile] = useState<File | null>(null); const [err, setErr] = useState('')
  const load = () => api<Any>(`/api/claims/${claimId}/documents`)
    .then(r => { setD(r); setType(t => t || r.required[0]?.name || 'Other') }).catch(e => setErr(e.message))
  useEffect(() => { load() }, [claimId])

  async function upload() {
    if (!file) return
    setErr('')
    const form = new FormData(); form.append('docType', type); form.append('file', file)
    try { await apiForm(`/api/claims/${claimId}/documents`, form); setFile(null); await load() } catch (e) { setErr((e as Error).message) }
  }
  async function open(id: number) {
    try { window.open(URL.createObjectURL(await apiBlob(`/api/claims/${claimId}/documents/${id}/file`)), '_blank') } catch (e) { setErr((e as Error).message) }
  }
  if (!d) return err ? <p className="err">{err}</p> : null
  return (
    <section><h3>Documents</h3>
      <p>{d.required.map((r: Any) => <span key={r.name} className="pill" style={{ marginRight: 8 }}>{r.present ? '✓' : '✗'} {r.name}</span>)}</p>
      {!readOnly && <p>
        <select value={type} onChange={e => setType(e.target.value)}>
          {d.required.map((r: Any) => <option key={r.name}>{r.name}</option>)}<option>Other</option></select>
        <input type="file" accept=".pdf,.jpg,.jpeg,.png" onChange={e => setFile(e.target.files?.[0] ?? null)} />
        <button onClick={upload} disabled={!file}>Attach</button> <small>PDF, JPEG or PNG, up to 15 MB</small></p>}
      <table><thead><tr><th>Type</th><th>File</th><th>Size</th><th>Added</th><th></th></tr></thead><tbody>
        {d.documents.map((x: Any) => <tr key={x.id}><td>{x.doc_type}</td><td>{x.file_name}</td><td>{Math.ceil(x.size_bytes / 1024)} KB</td>
          <td>{new Date(x.uploaded_at).toLocaleString()}</td><td><button className="light" onClick={() => open(x.id)}>Open</button></td></tr>)}</tbody></table>
      {err && <p className="err">{err}</p>}</section>
  )
}
