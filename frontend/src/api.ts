let auth = ''
export const setAuth = (u: string, p: string) => { auth = 'Basic ' + btoa(u + ':' + p) }   // kept in memory only

export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}

async function check(r: Response): Promise<Response> {
  if (!r.ok) {
    let msg = ''
    try { msg = (await r.json()).message } catch { /* no body */ }
    throw new ApiError(r.status, msg || `Request failed (${r.status})`)
  }
  return r
}

export async function api<T>(path: string, opts: { method?: string; body?: unknown } = {}): Promise<T> {
  const hasBody = opts.body !== undefined
  const r = await check(await fetch(path, {
    method: opts.method ?? 'GET',
    headers: { Authorization: auth, ...(hasBody ? { 'Content-Type': 'application/json' } : {}) },
    body: hasBody ? JSON.stringify(opts.body) : undefined,
  }))
  return r.json() as Promise<T>
}

export async function apiForm<T>(path: string, form: FormData): Promise<T> {
  const r = await check(await fetch(path, { method: 'POST', headers: { Authorization: auth }, body: form }))
  return r.json() as Promise<T>
}

export async function apiText<T>(path: string, text: string): Promise<T> {
  const r = await check(await fetch(path, { method: 'POST', headers: { Authorization: auth, 'Content-Type': 'text/plain' }, body: text }))
  return r.json() as Promise<T>
}

export async function apiBlob(path: string): Promise<Blob> {
  return (await check(await fetch(path, { headers: { Authorization: auth } }))).blob()
}

export async function openBlob(path: string) { window.open(URL.createObjectURL(await apiBlob(path)), '_blank') }

// Amounts are only displayed here. All calculation is on the server (BRD A.3).
export const rupees = (paise: number | null | undefined) =>
  paise == null ? '' : new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' }).format(paise / 100)

/** "1234.5" -> 123450 paise, without floating point. Returns null if not a valid amount. */
export function toPaise(s: string): number | null {
  const t = s.trim()
  if (!/^\d+(\.\d{1,2})?$/.test(t)) return null
  const [r, f = ''] = t.split('.')
  return Number(r) * 100 + Number(f.padEnd(2, '0'))
}
