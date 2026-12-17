import { useState, type FormEvent } from 'react'
import { Plus, Stethoscope } from 'lucide-react'
import { api, json, type Account, type Audit, type Specialty } from './api'
import { Confirm, Empty, Failure, Loading, PageHeading, Pager, errorText, formatDate, useResource, useToast } from './ui'

const statuses: Record<string, string> = {
  ACTIVE: 'Actif', DISABLED: 'Désactivé', REJECTED: 'Rejeté', PENDING_EMAIL: 'E-mail à vérifier', PENDING_APPROVAL: 'En attente d’approbation',
}
const roles: Record<string, string> = { PATIENT: 'Patient', DOCTOR: 'Médecin', ADMIN: 'Administrateur' }

export function Users({ approvals = false }: { approvals?: boolean }) {
  const [page, setPage] = useState(0)
  const [change, setChange] = useState<{ account: Account; status: string }>()
  const users = useResource<Account[]>(signal => api('/api/auth/admin/users?page=' + page, { signal }), [page])
  const toast = useToast()
  const rows = users.data?.filter(user => !approvals || user.status === 'PENDING_APPROVAL') || []
  return <>
    <PageHeading title={approvals ? 'Demandes médecins' : 'Utilisateurs'}
      detail={approvals ? 'Examinez les demandes dont l’adresse e-mail a été confirmée.' : 'Consultez les comptes et modifiez leur statut.'} />
    {users.loading ? <Loading /> : users.error != null ? <Failure error={users.error} /> : rows.length ?
      <div className="card table-card"><table><thead><tr><th>Compte</th><th>Rôle</th><th>Statut</th><th>Actions</th></tr></thead>
        <tbody>{rows.map(account => <tr key={account.id}>
          <td><strong>{account.displayName}</strong><small>{account.email}</small>{account.professionalNumber && <small>N° {account.professionalNumber}</small>}</td>
          <td>{roles[account.role]}</td><td><span className="pill">{statuses[account.status] || account.status}</span></td>
          <td><div className="row table-actions">
            {account.status === 'PENDING_APPROVAL' && <button className="button compact primary" onClick={() => setChange({ account, status: 'ACTIVE' })}>Approuver</button>}
            {account.status === 'PENDING_APPROVAL' && <button className="button compact secondary" onClick={() => setChange({ account, status: 'REJECTED' })}>Rejeter</button>}
            {!approvals && account.role !== 'ADMIN' && account.status === 'ACTIVE' &&
              <button className="button compact secondary" onClick={() => setChange({ account, status: 'DISABLED' })}>Désactiver</button>}
            {!approvals && account.status === 'DISABLED' &&
              <button className="button compact secondary" onClick={() => setChange({ account, status: 'ACTIVE' })}>Réactiver</button>}
          </div></td>
        </tr>)}</tbody>
      </table></div> : <Empty title={approvals ? 'Aucune demande à examiner dans cette page' : 'Aucun compte'} />}
    <Pager page={page} hasNext={users.data?.length === 100} onChange={setPage} />
    {change && <Confirm title="Modifier le statut du compte" detail={change.account.displayName + ' · ' + statuses[change.status]}
      confirm="Confirmer" onClose={() => setChange(undefined)} onConfirm={async () => {
        await api('/api/auth/admin/users/' + change.account.id + '/status', json('PATCH', { status: change.status }))
        users.reload(); toast('Le statut du compte a été mis à jour.')
      }} />}
  </>
}

export function SpecialtiesAdmin() {
  const specialties = useResource<Specialty[]>(signal => api('/api/doctors/specialties', { signal }, false))
  const [edit, setEdit] = useState<Specialty | 'new'>()
  const [remove, setRemove] = useState<Specialty>()
  const [pending, setPending] = useState(false)
  const toast = useToast()
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setPending(true)
    try {
      const updating = edit && edit !== 'new'
      await api('/api/doctors/specialties' + (updating ? '/' + edit.id : ''), json(updating ? 'PUT' : 'POST', { name: form.get('name') }))
      setEdit(undefined); specialties.reload(); toast('La spécialité a été enregistrée.')
    } catch (error) { toast(errorText(error), true) }
    finally { setPending(false) }
  }
  return <>
    <PageHeading title="Spécialités médicales" action={<button className="button primary" type="button" onClick={() => setEdit('new')}><Plus size={17} /> Ajouter</button>} />
    {edit && <form className="card filter-bar" key={edit === 'new' ? 'new' : edit.id} onSubmit={submit}>
      <label>Nom de la spécialité<input name="name" defaultValue={edit === 'new' ? '' : edit.name} maxLength={100} required /></label>
      <button className="button secondary" type="button" onClick={() => setEdit(undefined)}>Annuler</button>
      <button className="button primary" type="submit" disabled={pending}>Enregistrer</button>
    </form>}
    {specialties.loading ? <Loading /> : specialties.error != null ? <Failure error={specialties.error} /> : specialties.data?.length ?
      <div className="card list-card">{specialties.data.map(item => <article className="list-row" key={item.id}>
        <span className="round-icon"><Stethoscope size={18} /></span><strong className="grow">{item.name}</strong>
        <button className="button compact secondary" onClick={() => setEdit(item)}>Renommer</button>
        <button className="button compact secondary" onClick={() => setRemove(item)}>Supprimer</button>
      </article>)}</div> : <Empty title="Aucune spécialité" />}
    {remove && <Confirm title="Supprimer la spécialité" detail={remove.name} confirm="Supprimer" onClose={() => setRemove(undefined)}
      onConfirm={async () => { await api('/api/doctors/specialties/' + remove.id, { method: 'DELETE' }); specialties.reload() }} />}
  </>
}

const actions: Record<string, string> = {
  LIST: 'Liste', READ: 'Lecture', READ_METADATA: 'Métadonnées', CREATE: 'Création', UPDATE: 'Modification',
  DELETE: 'Suppression', SOAP_IMPORT: 'Import hospitalier',
}

export function AuditLog() {
  const [page, setPage] = useState(0)
  const audit = useResource<Audit[]>(signal => api('/api/records/admin/audit?page=' + page, { signal }), [page])
  return <>
    <PageHeading title="Journal des accès" detail="Historique des opérations sur les dossiers médicaux." />
    {audit.loading ? <Loading /> : audit.error != null ? <Failure error={audit.error} /> : audit.data?.length ?
      <div className="card table-card"><table><thead><tr><th>Horodatage</th><th>Opération</th><th>Acteur</th>
        <th>Patient et entrée</th><th>Résultat</th><th>Contexte</th></tr></thead>
        <tbody>{audit.data.map(item => <tr key={item.id}><td>{formatDate(item.occurredAt)}</td><td>{actions[item.action] || item.action}</td>
          <td>{roles[item.actorRole] || item.actorRole}<small>{item.actorId}</small></td>
          <td>{item.patientId}<small>{item.recordId}</small></td><td><span className={'pill ' + (item.succeeded ? 'confirmed' : 'cancelled')}>
            {item.succeeded ? 'Succès' : 'Refus ou échec'}</span></td>
          <td>{item.purpose}<small>{item.clientIp}</small><small>{item.correlationId}</small></td></tr>)}</tbody>
      </table></div> : <Empty title="Aucune opération enregistrée" />}
    <Pager page={page} hasNext={audit.data?.length === 100} onChange={setPage} />
  </>
}
