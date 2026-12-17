import { useState, type FormEvent } from 'react'
import { Download, FileHeart, FileText, Plus, ShieldCheck } from 'lucide-react'
import { Link, useParams } from 'react-router-dom'
import {
  api, json, type Account, type Consent, type Doctor, type MedicalDetail, type MedicalEntry, type RecordKind,
} from './api'
import { Confirm, Empty, Failure, Loading, PageHeading, Pager, errorText, formatDate, useResource, useToast } from './ui'

const kinds: Record<RecordKind, string> = {
  PROFILE: 'Profil médical', HISTORY: 'Antécédents', DIAGNOSIS: 'Diagnostic', ALLERGY: 'Allergie',
  PRESCRIPTION: 'Ordonnance', CONSULTATION_REPORT: 'Compte rendu', DOCUMENT: 'Document', HOSPITAL_REFERENCE: 'Référence hospitalière',
}

async function fileContent(file: File) {
  const bytes = new Uint8Array(await file.arrayBuffer())
  let input = ''
  for (let offset = 0; offset < bytes.length; offset += 32768) {
    input += String.fromCharCode(...bytes.subarray(offset, offset + 32768))
  }
  return btoa(input)
}

function download(detail: MedicalDetail) {
  if (!detail.base64 || !detail.filename) return
  const bytes = Uint8Array.from(atob(detail.base64), char => char.charCodeAt(0))
  const url = URL.createObjectURL(new Blob([bytes], { type: 'application/octet-stream' }))
  const link = document.createElement('a')
  link.href = url
  link.download = detail.filename
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export function MedicalRecords({ account, documents = false }: { account: Account; documents?: boolean }) {
  const { patient } = useParams()
  const patientId = account.role === 'PATIENT' ? account.id : patient
  const endpoint = '/api/records/patients/' + patientId
  const [page, setPage] = useState(0)
  const [selected, setSelected] = useState<string>()
  const [editing, setEditing] = useState<MedicalDetail | 'new'>()
  const [remove, setRemove] = useState<MedicalEntry>()
  const [kind, setKind] = useState<RecordKind>('PROFILE')
  const [error, setError] = useState<unknown>()
  const [pending, setPending] = useState(false)
  const [soap, setSoap] = useState(false)
  const toast = useToast()
  const recordList = useResource<MedicalEntry[]>(signal => api(endpoint + '?page=' + page, { signal }), [endpoint, page])
  const detail = useResource<MedicalDetail | null>(signal =>
    selected ? api(endpoint + '/' + selected, { signal }) : Promise.resolve(null), [endpoint, selected])
  const visible = recordList.data?.filter(entry => documents === (entry.kind === 'DOCUMENT')) || []
  const writable = account.role === 'PATIENT' ? ['PROFILE', 'HISTORY', 'ALLERGY'] as RecordKind[]
    : ['PROFILE', 'HISTORY', 'DIAGNOSIS', 'ALLERGY', 'PRESCRIPTION', 'CONSULTATION_REPORT'] as RecordKind[]
  const editorKind = documents ? 'DOCUMENT' : kind

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const input: { kind: RecordKind; title: string; text?: string; filename?: string; base64?: string } = {
      kind: editorKind, title: String(data.get('title')),
    }
    setPending(true)
    setError(undefined)
    try {
      if (editorKind === 'DOCUMENT') {
        const file = data.get('file')
        if (file instanceof File && file.size > 0) {
          if (file.size > 1_500_000) { setError(new Error('size')); return }
          input.filename = file.name
          input.base64 = await fileContent(file)
        } else if (editing && editing !== 'new' && editing.filename && editing.base64) {
          input.filename = editing.filename
          input.base64 = editing.base64
        } else {
          setError(new Error('file'))
          return
        }
      } else input.text = String(data.get('text') || '')
      const updating = editing && editing !== 'new'
      const response = await api<MedicalDetail>(endpoint + (updating ? '/' + editing.entry.id : ''), json(updating ? 'PUT' : 'POST', input))
      setEditing(undefined)
      setSelected(response.entry.id)
      recordList.reload()
      detail.reload()
      toast(updating ? 'L’entrée a été mise à jour.' : 'L’entrée a été enregistrée.')
    } catch (reason) { setError(reason) }
    finally { setPending(false) }
  }

  return <>
    {account.role === 'DOCTOR' && <Link className="text-link back" to="/espace/patients">← Retour aux patients</Link>}
    <PageHeading title={documents ? 'Documents médicaux' : account.role === 'DOCTOR' ? 'Dossier du patient' : 'Mon dossier médical'}
      detail={account.role === 'DOCTOR' ? 'Patient ' + patientId : undefined}
      action={recordList.data && <button className="button primary" onClick={() => {
        setEditing('new'); setKind(documents ? 'DOCUMENT' : account.role === 'DOCTOR' ? 'CONSULTATION_REPORT' : 'PROFILE'); setError(undefined)
      }}><Plus size={17} /> {documents ? 'Ajouter un document' : 'Ajouter une entrée'}</button>} />
    {account.role === 'DOCTOR' && recordList.data && <div className="row inline-links">
      <Link className="text-link" to={'/espace/patients/' + patientId + (documents ? '' : '/documents')}>{documents ? 'Voir le dossier' : 'Voir les documents'}</Link>
      {!documents && <button type="button" className="button secondary compact" onClick={() => setSoap(true)}>Importer la référence hospitalière</button>}
    </div>}
    {editing && <form className="card section-card form-stack" onSubmit={save} key={editing === 'new' ? 'new' : editing.entry.id}>
      <h2>{editing === 'new' ? 'Nouvelle entrée' : 'Modifier l’entrée'}</h2>
      {!documents && <label>Type d’entrée<select value={kind} onChange={event => setKind(event.target.value as RecordKind)} disabled={editing !== 'new'}>
        {writable.map(item => <option key={item} value={item}>{kinds[item]}</option>)}</select></label>}
      <label>Titre<input name="title" required maxLength={160} defaultValue={editing === 'new' ? '' : editing.entry.title} /></label>
      {documents ? <label>Fichier<input name="file" type="file" required={editing === 'new'} /><small>1,5 Mo maximum.</small></label> :
        <label>Contenu<textarea name="text" rows={5} required maxLength={10000} defaultValue={editing === 'new' ? '' : editing.text || ''} /></label>}
      {error instanceof Error && error.message === 'size' ? <p role="alert" className="failure">Le fichier dépasse la taille autorisée.</p> :
        error != null && <Failure error={error} />}
      <div className="row"><button type="button" className="button secondary" onClick={() => setEditing(undefined)}>Annuler</button>
        <button type="submit" className="button primary" disabled={pending}>Enregistrer</button></div>
    </form>}
    {recordList.loading ? <Loading /> : recordList.error != null ? <Failure error={recordList.error} /> : visible.length ?
      <div className="card list-card">{visible.map(entry => <article className="list-row" key={entry.id}>
        <span className="round-icon">{documents ? <FileText size={20} /> : <FileHeart size={20} />}</span>
        <div className="grow"><strong>{entry.title}</strong><p>{kinds[entry.kind]} · {formatDate(entry.modifiedAt)}</p></div>
        <button className="button secondary compact" onClick={() => setSelected(selected === entry.id ? undefined : entry.id)}>
          {selected === entry.id ? 'Fermer' : 'Ouvrir'}</button>
      </article>)}</div> : <Empty title={documents ? 'Aucun document dans cette page' : 'Aucune entrée dans cette page'} />}
    <Pager page={page} hasNext={recordList.data?.length === 50} onChange={value => { setPage(value); setSelected(undefined) }} />
    {selected && <div className="card section-card detail-card">
      {detail.loading ? <Loading /> : detail.error != null ? <Failure error={detail.error} /> : detail.data && <>
        <h2>{detail.data.entry.title}</h2><p className="preserve-lines">{detail.data.text}</p>
        <div className="row">
          {detail.data.base64 && <button className="button primary" onClick={() => download(detail.data!)}><Download size={17} /> Télécharger</button>}
          {detail.data.entry.authorId === account.id && <>
            {detail.data.entry.kind !== 'HOSPITAL_REFERENCE' && <button className="button secondary" onClick={() => {
              setKind(detail.data!.entry.kind); setEditing(detail.data!); setError(undefined)
            }}>Modifier</button>}
            <button className="button secondary" onClick={() => setRemove(detail.data!.entry)}>Supprimer</button>
          </>}
        </div>
      </>}
    </div>}
    {remove && <Confirm title="Supprimer cette entrée" detail={remove.title} confirm="Supprimer" onClose={() => setRemove(undefined)}
      onConfirm={async () => {
        await api(endpoint + '/' + remove.id, { method: 'DELETE' })
        setSelected(undefined); setEditing(undefined); recordList.reload(); toast('L’entrée a été supprimée.')
      }} />}
    {soap && <Confirm title="Importer la référence hospitalière" detail="Le service hospitalier reçoit l’identifiant du patient pour retrouver sa référence."
      confirm="Importer" onClose={() => setSoap(false)} onConfirm={async () => {
        const result = await api<MedicalDetail>(endpoint + '/hospital-import', { method: 'POST' })
        setSelected(result.entry.id); recordList.reload(); toast('La référence a été importée.')
      }} />}
  </>
}

export function Consents() {
  const result = useResource<Consent[]>(signal => api('/api/consents', { signal }))
  const directory = useResource<Doctor[]>(signal => api('/api/doctors', { signal }, false))
  const [revoke, setRevoke] = useState<Consent>()
  const [pending, setPending] = useState(false)
  const toast = useToast()
  const names = new Map(directory.data?.map(item => [item.id, item.name]) || [])
  async function grant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const fields = new FormData(form)
    const expiresAt = new Date(String(fields.get('expiresAt')) + 'T23:59:59')
    setPending(true)
    try {
      await api('/api/consents/' + fields.get('doctor'), json('PUT', { expiresAt: expiresAt.toISOString() }))
      form.reset(); result.reload(); toast('Votre consentement a été enregistré.')
    } catch (error) { toast(errorText(error), true) }
    finally { setPending(false) }
  }

  return <>
    <PageHeading title="Consentements" detail="Autorisez l’accès à votre dossier jusqu’à une date définie. Le médecin doit aussi avoir un rendez-vous confirmé ou terminé avec vous." />
    <form className="card filter-bar" onSubmit={grant}>
      <label>Médecin<select name="doctor" required defaultValue=""><option value="">Sélectionnez un médecin</option>
        {directory.data?.map(doctor => <option key={doctor.id} value={doctor.id}>{doctor.name}</option>)}</select></label>
      <label>Fin du consentement<input type="date" required name="expiresAt" /></label>
      <button className="button primary" type="submit" disabled={pending}><ShieldCheck size={17} /> Autoriser</button>
    </form>
    {directory.error != null && <Failure error={directory.error} />}
    {result.loading ? <Loading /> : result.error != null ? <Failure error={result.error} /> : result.data?.length ?
      <div className="card list-card">{result.data.map(consent => <article className="list-row" key={consent.doctorId}>
        <span className="round-icon"><ShieldCheck size={20} /></span><div className="grow">
          <strong>{names.get(consent.doctorId) || 'Médecin ' + consent.doctorId.slice(0, 8)}</strong><p>
            {consent.active ? 'Actif jusqu’au ' + formatDate(consent.expiresAt) : 'Inactif'}</p></div>
        {consent.active && <button className="button compact secondary" onClick={() => setRevoke(consent)}>Révoquer</button>}
      </article>)}</div> : <Empty title="Aucun consentement enregistré" />}
    {revoke && <Confirm title="Révoquer le consentement" detail="Le médecin perdra l’autorisation d’accès à votre dossier."
      confirm="Révoquer" onClose={() => setRevoke(undefined)} onConfirm={async () => {
        await api('/api/consents/' + revoke.doctorId, { method: 'DELETE' }); result.reload(); toast('Consentement révoqué.')
      }} />}
  </>
}
