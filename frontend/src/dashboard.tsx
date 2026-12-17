import { useMemo, useState, type FormEvent } from 'react'
import {
  ArrowRight, Bell, Calendar, CalendarCheck, ClipboardList, Clock, FileHeart, Hospital, LayoutDashboard,
  LogOut, Menu, Plus, Settings, ShieldCheck, Stethoscope, UserRound, Users, Video, X,
} from 'lucide-react'
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import {
  api, getSession, json, logout, setSession, type Account, type Appointment, type AppointmentStatus, type Doctor,
  type Notice, type Slot, type Specialty,
} from './api'
import { Confirm, Empty, Failure, Loading, Logo, PageHeading, Pager, TextLink, errorText, formatDate, shortDate, useResource, useToast } from './ui'

const patientNav = [
  ['/espace', 'Vue d’ensemble', LayoutDashboard], ['/espace/medecins', 'Trouver un médecin', Stethoscope],
  ['/espace/rendez-vous', 'Mes rendez-vous', Calendar], ['/espace/dossier', 'Mon dossier', FileHeart],
  ['/espace/documents', 'Mes documents', ClipboardList], ['/espace/consentements', 'Consentements', ShieldCheck],
]
const doctorNav = [
  ['/espace', 'Vue d’ensemble', LayoutDashboard], ['/espace/profil', 'Profil professionnel', Hospital],
  ['/espace/disponibilites', 'Disponibilités', CalendarCheck], ['/espace/rendez-vous', 'Consultations', Calendar],
  ['/espace/patients', 'Patients et dossiers', Users],
]
const adminNav = [
  ['/espace', 'Vue d’ensemble', LayoutDashboard], ['/espace/utilisateurs', 'Utilisateurs', Users],
  ['/espace/approbations', 'Demandes médecins', Stethoscope], ['/espace/specialites', 'Spécialités', ClipboardList],
  ['/espace/rendez-vous', 'Rendez-vous', Calendar], ['/espace/audit', 'Journal des accès', ShieldCheck],
]
const sharedNav = [['/espace/notifications', 'Notifications', Bell], ['/espace/compte', 'Mon compte', Settings]]

const roleLabels = { PATIENT: 'Espace patient', DOCTOR: 'Espace médecin', ADMIN: 'Administration' }
export const statuses: Record<AppointmentStatus, string> = {
  PENDING: 'En attente', CONFIRMED: 'Confirmé', CANCELLED: 'Annulé', COMPLETED: 'Terminé', NO_SHOW: 'Absence',
}

export function DashboardLayout({ account }: { account: Account }) {
  const [side, setSide] = useState(false)
  const navigate = useNavigate()
  const toast = useToast()
  const navigation = account.role === 'PATIENT' ? patientNav : account.role === 'DOCTOR' ? doctorNav : adminNav
  return <div className="dashboard">
    <aside className={side ? 'sidebar open' : 'sidebar'}><Logo /><div className="workspace-label">{roleLabels[account.role]}</div>
      <nav aria-label={roleLabels[account.role]}>
        {[...navigation, ...sharedNav].map(([path, label, Icon]) => {
          const NavIcon = Icon as typeof Calendar
          return <NavLink key={String(path)} end={path === '/espace'} to={String(path)} onClick={() => setSide(false)}>
            <NavIcon size={18} />{String(label)}</NavLink>
        })}
      </nav>
      <div className="sidebar-bottom"><div className="account-mini"><span className="avatar"><UserRound size={18} /></span>
        <div><strong>{account.displayName}</strong><small>{roleLabels[account.role]}</small></div></div>
        <button type="button" className="plain logout" onClick={async () => {
          try { await logout(); navigate('/connexion', { replace: true }) }
          catch (error) { toast(errorText(error), true) }
        }}><LogOut size={18} /> Se déconnecter</button></div>
    </aside>
    <div className="workspace">
      <header className="workspace-top">
        <button type="button" className="icon-button mobile-menu" aria-label={side ? 'Fermer le menu' : 'Ouvrir le menu'}
          aria-expanded={side} onClick={() => setSide(!side)}>{side ? <X size={21} /> : <Menu size={21} />}</button>
        <span>{roleLabels[account.role]}</span><div className="row">
          <Link className="icon-button" to="/espace/notifications" aria-label="Notifications"><Bell size={19} /></Link>
          <Link className="avatar small-avatar" to="/espace/compte" aria-label="Mon compte">{account.displayName.charAt(0)}</Link>
        </div>
      </header>
      <main className="workspace-content"><Outlet /></main>
    </div>
  </div>
}

const upcoming = (appointment: Appointment) =>
  (appointment.status === 'PENDING' || appointment.status === 'CONFIRMED') && Date.parse(appointment.endsAt) > Date.now()

export function Overview({ account }: { account: Account }) {
  const results = useResource<Appointment[]>(signal => api('/api/appointments', { signal }))
  const unread = useResource<Notice[]>(signal => api('/api/notifications', { signal }))
  const all = results.data || []
  const planned = all.filter(upcoming).sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt))
  const next = planned[0]
  const patient = account.role === 'PATIENT'
  const admin = account.role === 'ADMIN'
  return <>
    <PageHeading title={'Bonjour, ' + account.displayName}
      detail={admin ? 'Suivez l’activité de la plateforme et les demandes de compte.' :
        patient ? 'Retrouvez vos rendez-vous et votre dossier de santé.' : 'Retrouvez vos consultations et gérez vos disponibilités.'}
      action={patient ? <Link className="button primary" to="/espace/medecins">Prendre rendez-vous <ArrowRight size={17} /></Link> : undefined} />
    {results.error != null && <Failure error={results.error} />}
    <div className="stats-grid">
      <article className="card stat"><span className="round-icon"><Calendar size={21} /></span>
        <div><small>Rendez-vous à venir</small><strong>{results.data ? planned.length : '…'}</strong></div></article>
      <article className="card stat"><span className="round-icon"><CalendarCheck size={21} /></span>
        <div><small>Consultations terminées</small><strong>{results.data ? all.filter(a => a.status === 'COMPLETED').length : '…'}</strong></div></article>
      <article className="card stat"><span className="round-icon"><Bell size={21} /></span>
        <div><small>Notifications non lues</small><strong>{unread.data ? unread.data.filter(item => !item.readAt).length : '…'}</strong></div></article>
    </div>
    <div className="overview-grid">
      <article className="card section-card"><h2>{admin ? 'Prochain rendez-vous enregistré' : 'Prochain rendez-vous'}</h2>
        {results.loading ? <Loading /> : next ? <div className="next-appointment">
          <span className="round-icon"><Calendar size={21} /></span>
          <div><strong>{patient || admin ? next.doctorName : 'Patient ' + next.patientId.slice(0, 8)}</strong>
            <p>{formatDate(next.startsAt)}</p><span className={'pill ' + next.status.toLowerCase()}>{statuses[next.status]}</span></div>
        </div> : <Empty title="Aucun rendez-vous à venir" />}
        <TextLink to="/espace/rendez-vous">Voir les rendez-vous</TextLink></article>
      <article className="card section-card shortcut"><h2>Accès rapides</h2>
        {patient ? <><TextLink to="/espace/dossier">Consulter mon dossier</TextLink><TextLink to="/espace/consentements">Gérer mes consentements</TextLink></> :
          admin ? <><TextLink to="/espace/approbations">Examiner les demandes médecins</TextLink><TextLink to="/espace/audit">Consulter le journal des accès</TextLink></> :
            <><TextLink to="/espace/disponibilites">Gérer mes disponibilités</TextLink><TextLink to="/espace/patients">Ouvrir un dossier autorisé</TextLink></>}
        <TextLink to="/espace/notifications">Voir mes notifications</TextLink>
      </article>
    </div>
  </>
}

export function AppointmentList({ account }: { account: Account }) {
  const [page, setPage] = useState(0)
  const [mode, setMode] = useState<'upcoming' | 'history' | 'all'>('all')
  const [filterDate, setFilterDate] = useState('')
  const [action, setAction] = useState<{ appointment: Appointment; status: AppointmentStatus }>()
  const toast = useToast()
  const results = useResource<Appointment[]>(signal => api('/api/appointments?page=' + page, { signal }), [page])
  const rows = (results.data || []).filter(item => mode === 'all' || (mode === 'upcoming') === upcoming(item))
    .filter(item => !filterDate || new Date(item.startsAt).toLocaleDateString('en-CA') === filterDate)

  async function join(appointment: Appointment) {
    const tab = window.open('about:blank', '_blank')
    if (tab) tab.opener = null
    try {
      const delivery = await api<{ url: string }>('/api/appointments/' + appointment.id + '/video', { method: 'POST' })
      if (tab) tab.location.replace(delivery.url)
      else window.location.assign(delivery.url)
    } catch (reason) { tab?.close(); toast(errorText(reason), true) }
  }

  const doctor = account.role === 'DOCTOR'
  return <>
    <PageHeading title={doctor ? 'Mes consultations' : account.role === 'ADMIN' ? 'Suivi des rendez-vous' : 'Mes rendez-vous'} />
    <div className="filter-bar card">
      <label>Afficher<select value={mode} onChange={event => setMode(event.target.value as typeof mode)}>
        <option value="all">Tous les rendez-vous</option><option value="upcoming">À venir</option><option value="history">Historique</option>
      </select></label>
      <label>Date du rendez-vous<input type="date" value={filterDate} onChange={event => setFilterDate(event.target.value)} /></label>
    </div>
    {results.loading ? <Loading /> : results.error != null ? <Failure error={results.error} /> : rows.length ?
      <div className="card table-card"><table><thead><tr><th>Date</th><th>{doctor ? 'Patient' : 'Médecin'}</th><th>Statut</th><th>Actions</th></tr></thead><tbody>
        {rows.map(item => {
          const buttons: [AppointmentStatus, string][] = []
          if (account.role !== 'ADMIN' && upcoming(item)) buttons.push(['CANCELLED', 'Annuler'])
          if (doctor && item.status === 'PENDING' && Date.parse(item.endsAt) > Date.now()) buttons.unshift(['CONFIRMED', 'Confirmer'])
          if (doctor && item.status === 'CONFIRMED' && Date.parse(item.startsAt) <= Date.now()) buttons.unshift(['COMPLETED', 'Terminer'])
          if (doctor && item.status === 'CONFIRMED' && Date.parse(item.endsAt) <= Date.now()) buttons.push(['NO_SHOW', 'Signaler une absence'])
          return <tr key={item.id}><td>{formatDate(item.startsAt)}</td>
            <td>{doctor ? <Link className="text-link" to={'/espace/patients/' + item.patientId}>Patient {item.patientId.slice(0, 8)}</Link> : item.doctorName}</td>
            <td><span className={'pill ' + item.status.toLowerCase()}>{statuses[item.status]}</span></td>
            <td><div className="row table-actions">{buttons.map(([status, label]) => <button key={status} className="button compact secondary"
              onClick={() => setAction({ appointment: item, status })}>{label}</button>)}
              {account.role !== 'ADMIN' && item.videoAvailable && <button className="button compact primary" onClick={() => join(item)}><Video size={16} /> Rejoindre</button>}
            </div></td></tr>
        })}
      </tbody></table></div> : <Empty title="Aucun rendez-vous pour cette période" />}
    <Pager page={page} hasNext={results.data?.length === 100} onChange={setPage} />
    {action && <Confirm title="Modifier le rendez-vous" detail={'Nouveau statut : ' + statuses[action.status]}
      confirm="Appliquer" onClose={() => setAction(undefined)} onConfirm={async () => {
        await api('/api/appointments/' + action.appointment.id + '/status', json('PATCH', { status: action.status }))
        toast('Le rendez-vous a été mis à jour.')
        results.reload()
      }} />}
  </>
}

const notificationLabels: Record<string, string> = {
  BOOKED: 'Demande de rendez-vous', CONFIRMED: 'Rendez-vous confirmé', CANCELLED: 'Rendez-vous annulé',
  COMPLETED: 'Consultation terminée', REMINDER: 'Rappel de rendez-vous',
}

export function Notifications() {
  const [page, setPage] = useState(0)
  const result = useResource<Notice[]>(signal => api('/api/notifications?page=' + page, { signal }), [page])
  const toast = useToast()
  return <>
    <PageHeading title="Notifications" detail="Retrouvez les confirmations, les changements de statut et les rappels." />
    {result.loading ? <Loading /> : result.error != null ? <Failure error={result.error} /> : result.data?.length ?
      <div className="card list-card">{result.data.map(item => <article className={item.readAt ? 'list-row' : 'list-row unread'} key={item.id}>
        <span className="round-icon"><Bell size={19} /></span>
        <div className="grow"><strong>{notificationLabels[item.kind] || item.kind}</strong><p>{formatDate(item.startsAt)}</p>
          <small>Reçu le {formatDate(item.createdAt)}</small></div>
        {!item.readAt && <button className="button compact secondary" onClick={async () => {
          try { await api('/api/notifications/' + item.id + '/read', { method: 'PATCH' }); result.reload() }
          catch (error) { toast(errorText(error), true) }
        }}>Marquer comme lue</button>}
      </article>)}</div> : <Empty title="Aucune notification" />}
    <Pager page={page} hasNext={result.data?.length === 100} onChange={setPage} />
  </>
}

export function AccountSettings({ account }: { account: Account }) {
  const toast = useToast()
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<unknown>()
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setPending(true)
    setError(undefined)
    const data = new FormData(event.currentTarget)
    try {
      const updated = await api<Account>('/api/auth/me', json('PATCH', { name: data.get('name') }))
      const session = getSession()
      if (session) setSession({ ...session, account: updated })
      toast('Votre profil a été mis à jour.')
    } catch (reason) { setError(reason) }
    finally { setPending(false) }
  }
  return <>
    <PageHeading title={account.role === 'PATIENT' ? 'Mon profil et mon compte' : 'Mon compte'} />
    <form className="card section-card form-stack narrow" onSubmit={save}>
      <label>Nom complet<input name="name" defaultValue={account.displayName} maxLength={100} required /></label>
      <label>Adresse e-mail<input value={account.email} disabled /></label>
      {account.professionalNumber && <label>Numéro professionnel<input value={account.professionalNumber} disabled /></label>}
      {error != null && <Failure error={error} />}
      <button type="submit" className="button primary" disabled={pending}>Enregistrer</button>
      <TextLink to="/mot-de-passe">Réinitialiser le mot de passe</TextLink>
    </form>
  </>
}

export function DoctorProfile({ account }: { account: Account }) {
  const profile = useResource<Doctor | null>(signal => api<Doctor>('/api/doctors/me/profile', { signal }).catch(error => {
    if (error?.status === 404) return null
    throw error
  }))
  const specialties = useResource<Specialty[]>(signal => api('/api/doctors/specialties', { signal }, false))
  const toast = useToast()
  const [pending, setPending] = useState(false)
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setPending(true)
    try {
      await api('/api/doctors/me/profile', json('PUT', { ...Object.fromEntries(form), listed: form.has('listed') }))
      toast('Votre profil professionnel a été enregistré.')
      profile.reload()
    } catch (error) { toast(errorText(error), true) }
    finally { setPending(false) }
  }
  const doctor = profile.data
  return <>
    <PageHeading title="Profil professionnel" detail="Les informations publiées apparaissent dans l’annuaire MediLink." />
    {profile.loading ? <Loading /> : profile.error != null ? <Failure error={profile.error} /> :
      <form className="card section-card form-stack narrow" onSubmit={save}>
        <label>Nom affiché<input name="name" defaultValue={doctor?.name ?? account.displayName} required maxLength={100} /></label>
        <label>Spécialité<select name="specialtyId" defaultValue={doctor?.specialtyId || ''} required>
          <option value="">Sélectionner</option>{specialties.data?.map(s => <option value={s.id} key={s.id}>{s.name}</option>)}</select></label>
        {specialties.error != null && <Failure error={specialties.error} />}
        <label>Établissement<input name="clinic" defaultValue={doctor?.clinic} required maxLength={120} /></label>
        <label>Ville<input name="city" defaultValue={doctor?.city} required maxLength={100} /></label>
        <label>Présentation<textarea name="bio" defaultValue={doctor?.bio} maxLength={1000} rows={4} /></label>
        <label className="check"><input name="listed" type="checkbox" defaultChecked={doctor?.listed ?? true} /> Publier mon profil</label>
        <button type="submit" className="button primary" disabled={pending}>Enregistrer le profil</button>
      </form>}
  </>
}

export function Availability() {
  const slots = useResource<Slot[]>(signal => api('/api/doctors/me/availability', { signal }))
  const toast = useToast()
  const [pending, setPending] = useState(false)
  const [remove, setRemove] = useState<Slot>()
  const byDay = useMemo(() => {
    const groups = new Map<string, Slot[]>()
    for (const slot of slots.data || []) {
      const day = shortDate(slot.startsAt)
      groups.set(day, [...(groups.get(day) || []), slot])
    }
    return groups
  }, [slots.data])
  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const element = event.currentTarget
    const fields = new FormData(element)
    const begins = new Date(String(fields.get('start')))
    const ends = new Date(begins.getTime() + Number(fields.get('minutes')) * 60_000)
    setPending(true)
    try {
      await api('/api/doctors/me/availability', json('POST', { startsAt: begins.toISOString(), endsAt: ends.toISOString() }))
      element.reset()
      toast('Le créneau est disponible.')
      slots.reload()
    } catch (error) { toast(errorText(error), true) }
    finally { setPending(false) }
  }
  return <>
    <PageHeading title="Disponibilités" detail="Les créneaux libres sont visibles sur votre profil public." />
    <form className="card filter-bar" onSubmit={create}>
      <label>Date et heure de début<input type="datetime-local" name="start" required /></label>
      <label>Durée<select name="minutes" defaultValue="30"><option value="15">15 minutes</option><option value="30">30 minutes</option>
        <option value="45">45 minutes</option><option value="60">1 heure</option><option value="120">2 heures</option></select></label>
      <button className="button primary" disabled={pending}><Plus size={18} /> Ajouter un créneau</button>
    </form>
    {slots.loading ? <Loading /> : slots.error != null ? <Failure error={slots.error} /> : byDay.size ?
      <div className="calendar-grid">{[...byDay.entries()].map(([day, items]) => <article className="card section-card" key={day}>
        <h2>{day}</h2>{items.map(slot => <div className="calendar-slot" key={slot.id}><Clock size={17} />
          <span>{formatDate(slot.startsAt)}</span><button type="button" className="button compact secondary" onClick={() => setRemove(slot)}>Supprimer</button></div>)}
      </article>)}</div> : <Empty title="Aucun créneau à venir"><TextLink to="/espace/profil">Gérer mon profil professionnel</TextLink></Empty>}
    {remove && <Confirm title="Supprimer le créneau" detail={formatDate(remove.startsAt)} confirm="Supprimer"
      onClose={() => setRemove(undefined)} onConfirm={async () => {
        await api('/api/doctors/me/availability/' + remove.id, { method: 'DELETE' }); slots.reload()
      }} />}
  </>
}

export function Patients() {
  const [page, setPage] = useState(0)
  const appointments = useResource<Appointment[]>(signal => api('/api/appointments?page=' + page, { signal }), [page])
  const patients = new Map<string, Appointment>()
  appointments.data?.filter(item => item.status === 'CONFIRMED' || item.status === 'COMPLETED').forEach(item => {
    if (!patients.has(item.patientId)) patients.set(item.patientId, item)
  })
  return <>
    <PageHeading title="Patients et dossiers" detail="Les dossiers sont accessibles avec le consentement actif du patient." />
    {appointments.loading ? <Loading /> : appointments.error != null ? <Failure error={appointments.error} /> : patients.size ?
      <div className="card list-card">{[...patients.values()].map(item => <article key={item.patientId} className="list-row">
        <span className="round-icon"><UserRound size={20} /></span><div className="grow"><strong>Patient {item.patientId.slice(0, 8)}</strong>
          <p>Rendez-vous du {formatDate(item.startsAt)}</p></div>
        <TextLink to={'/espace/patients/' + item.patientId}>Ouvrir le dossier</TextLink>
      </article>)}</div> : <Empty title="Aucun patient dans cette période" />}
    <Pager page={page} hasNext={appointments.data?.length === 100} onChange={setPage} />
  </>
}
