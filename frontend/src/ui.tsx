import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react'
import { ArrowRight, Check, CircleAlert, HeartPulse, LoaderCircle, Plus, X } from 'lucide-react'
import { Link } from 'react-router-dom'
import { ApiError } from './api'

export const formatDate = (date: string) => new Intl.DateTimeFormat('fr-FR', {
  dateStyle: 'medium', timeStyle: 'short',
}).format(new Date(date))

export const shortDate = (date: string) => new Intl.DateTimeFormat('fr-FR', {
  weekday: 'short', day: 'numeric', month: 'short',
}).format(new Date(date))

export const clock = (date: string) => new Intl.DateTimeFormat('fr-FR', {
  hour: '2-digit', minute: '2-digit',
}).format(new Date(date))

export const errorText = (error: unknown) => error instanceof ApiError ? error.message
  : 'La connexion est indisponible. Réessayez dans quelques instants.'

export function Logo() {
  return <Link to="/" className="logo" aria-label="MediLink, accueil">
    <span className="logo-mark"><HeartPulse size={20} /></span><span>Medi<span className="logo-accent">Link</span></span>
  </Link>
}

export function Loading() {
  return <div className="loading" role="status"><LoaderCircle size={19} className="spin" /> Chargement…</div>
}

export function Failure({ error }: { error: unknown }) {
  return <div className="failure" role="alert"><CircleAlert size={18} />
    <div>{errorText(error)}{error instanceof ApiError && error.correlation &&
      <small>Référence {error.correlation}</small>}</div>
  </div>
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="empty"><span className="round-icon"><Plus size={20} /></span><strong>{title}</strong>{children && <div>{children}</div>}</div>
}

export function PageHeading({ title, detail, action }: { title: string; detail?: string; action?: ReactNode }) {
  return <div className="page-heading"><div><h1>{title}</h1>{detail && <p>{detail}</p>}</div>{action}</div>
}

export function TextLink({ to, children }: { to: string; children: ReactNode }) {
  return <Link className="text-link" to={to}>{children}<ArrowRight size={16} /></Link>
}

export function useResource<T>(load: (signal: AbortSignal) => Promise<T>, deps: ReadonlyArray<unknown> = []) {
  const [data, setData] = useState<T>()
  const [error, setError] = useState<unknown>()
  const [loading, setLoading] = useState(true)
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    const controller = new AbortController()
    setLoading(true)
    setData(undefined)
    setError(undefined)
    load(controller.signal).then(result => {
      if (!controller.signal.aborted) setData(result)
    }).catch(reason => {
      if (!controller.signal.aborted) setError(reason)
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false)
    })
    return () => controller.abort()
  }, [...deps, revision])
  return { data, error, loading, reload: () => setRevision(v => v + 1) }
}

const ToastContext = createContext<(message: string, error?: boolean) => void>(() => {})
export const useToast = () => useContext(ToastContext)

export function Toasts({ children }: { children: ReactNode }) {
  const [toast, setToast] = useState<{ message: string; error: boolean }>()
  const timer = useRef<ReturnType<typeof setTimeout> | undefined>(undefined)
  const show = useCallback((message: string, error = false) => {
    clearTimeout(timer.current)
    setToast({ message, error })
    timer.current = setTimeout(() => setToast(undefined), 4500)
  }, [])
  useEffect(() => () => clearTimeout(timer.current), [])
  return <ToastContext.Provider value={show}>{children}
    {toast && <div className={toast.error ? 'toast toast-error' : 'toast'} role={toast.error ? 'alert' : 'status'}>
      {toast.error ? <CircleAlert size={18} /> : <Check size={18} />}{toast.message}
      <button type="button" onClick={() => setToast(undefined)} aria-label="Fermer"><X size={16} /></button>
    </div>}
  </ToastContext.Provider>
}

export function Confirm({ title, detail, confirm, onClose, onConfirm }: {
  title: string; detail: string; confirm: string; onClose: () => void; onConfirm: () => Promise<void>
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<unknown>()
  useEffect(() => { dialog.current?.showModal() }, [])
  return <dialog ref={dialog} onCancel={event => { event.preventDefault(); if (!pending) onClose() }}>
    <h2>{title}</h2><p>{detail}</p>{error != null && <Failure error={error} />}
    <div className="row actions">
      <button className="button secondary" disabled={pending} onClick={onClose}>Retour</button>
      <button className="button primary" disabled={pending} onClick={async () => {
        setPending(true)
        try { await onConfirm(); onClose() }
        catch (reason) { setError(reason); setPending(false) }
      }}>{pending ? 'En cours…' : confirm}</button>
    </div>
  </dialog>
}

export function Pager({ page, hasNext, onChange }: { page: number; hasNext: boolean; onChange: (page: number) => void }) {
  if (!hasNext && page === 0) return null
  return <div className="row actions">
    <button className="button secondary" disabled={page === 0} onClick={() => onChange(page - 1)}>Précédent</button>
    <span>Page {page + 1}</span>
    <button className="button secondary" disabled={!hasNext} onClick={() => onChange(page + 1)}>Suivant</button>
  </div>
}
