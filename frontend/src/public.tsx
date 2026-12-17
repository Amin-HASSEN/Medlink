import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import {
  ArrowRight, ArrowUpRight, Brain, CalendarCheck, ChevronRight, CircleHelp, HeartPulse, Leaf, MapPin,
  Menu, Search, ShieldCheck, Sparkles, Stethoscope, Users, Video, X,
} from 'lucide-react'
import { Link, Outlet, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { api, json, setSession, type Account, type Appointment, type Doctor, type Session, type Slot, type Specialty } from './api'
import { Confirm, Empty, Failure, Loading, Logo, PageHeading, Pager, TextLink, clock, formatDate, shortDate, useResource, useToast } from './ui'
import swaggerScript from 'swagger-ui-dist/swagger-ui-bundle.js?url'
import swaggerStyle from 'swagger-ui-dist/swagger-ui.css?url'

type PublicProps = { account?: Account }

export function PublicLayout({ account }: PublicProps) {
  const [menu, setMenu] = useState(false)
  return <>
    <header className="public-header"><div className="shell public-nav">
      <Logo />
      <button className="icon-button mobile-menu" type="button" aria-label={menu ? 'Fermer le menu' : 'Ouvrir le menu'}
        aria-expanded={menu} onClick={() => setMenu(!menu)}>{menu ? <X /> : <Menu />}</button>
      <nav className={menu ? 'nav-links open' : 'nav-links'} aria-label="Navigation principale" onClick={() => setMenu(false)}>
        <Link to="/medecins">Trouver un médecin</Link><Link to="/specialites">Spécialités</Link>
        <Link to="/a-propos">À propos</Link>
      </nav>
      <div className="nav-actions">{account ? <Link to="/espace" className="button primary">Mon espace <ArrowRight size={17} /></Link> :
        <><Link className="nav-login" to="/connexion">Se connecter</Link>
          <Link className="button primary" to="/inscription">Créer un compte <ArrowRight size={16} /></Link></>}</div>
    </div></header>
    <main><Outlet /></main>
    <footer><div className="shell footer-content"><Logo /><div className="row">
      <Link to="/contact">Contact</Link><Link to="/demande-medecin">Espace professionnel</Link>
      {import.meta.env.VITE_OPENAPI_PUBLIC !== 'false' && <Link to="/documentation-api">Documentation API</Link>}
    </div><small>© MediLink</small></div></footer>
  </>
}

export function Home() {
  const [query, setQuery] = useState('')
  const navigate = useNavigate()
  return <>
    <section className="shell hero">
      <div className="hero-copy">
        <div className="eyebrow"><span></span> TÉLÉCONSULTATION MÉDICALE</div>
        <h1>Prenez soin de vous,<br /><em>où que vous soyez.</em></h1>
        <p>Choisissez votre médecin et réservez une consultation en ligne, au moment qui vous convient.</p>
        <form className="hero-search" onSubmit={event => { event.preventDefault(); navigate('/medecins?q=' + encodeURIComponent(query.trim())) }}>
          <Search aria-hidden="true" size={21} /><input value={query} onChange={event => setQuery(event.target.value)} autoComplete="off"
            aria-label="Nom, spécialité ou ville" placeholder="Nom, spécialité ou ville" maxLength={120} />
          <button className="button primary" type="submit">Rechercher <ArrowRight size={17} /></button>
        </form>
        <div className="hero-assurances"><span><ShieldCheck size={18} /> Données de santé protégées</span>
          <span><CalendarCheck size={18} /> Réservation en ligne</span></div>
      </div>
      <div className="hero-picture">
        <img src="/consultation.png" alt="Une médecin en blouse blanche devant son ordinateur" fetchPriority="high" />
        <div className="image-note"><span className="round-icon"><Video size={20} /></span><div><strong>Téléconsultation</strong><small>Dans votre espace MediLink</small></div></div>
      </div>
    </section>
    <section className="specialty-band">
      <div className="shell section-padding">
        <div className="section-top"><div><h2>Consultez par spécialité</h2><p>Trouvez un professionnel adapté à vos besoins.</p></div>
          <TextLink to="/specialites">Toutes les spécialités</TextLink></div>
        <SpecialtyCards limit={6} />
      </div>
    </section>
    <section className="shell section-padding how">
      <h2>Votre consultation, en trois étapes</h2>
      <div className="how-grid">
        {[
          [Search, 'Choisissez un médecin', 'Explorez l’annuaire par nom, lieu ou spécialité.'],
          [CalendarCheck, 'Réservez votre créneau', 'Sélectionnez une disponibilité et suivez la confirmation depuis votre espace.'],
          [Video, 'Retrouvez votre rendez-vous', 'Accédez à vos consultations et aux documents partagés dans votre espace.'],
        ].map(([Icon, title, detail]) => {
          const StepIcon = Icon as typeof Search
          return <article key={String(title)}><span className="round-icon"><StepIcon size={24} /></span>
            <h3>{String(title)}</h3><p>{String(detail)}</p></article>
        })}
      </div>
    </section>
  </>
}

const specialtyIcons: Record<string, typeof Search> = {
  Cardiologie: HeartPulse, Dermatologie: Sparkles, 'Médecine générale': Stethoscope,
  Nutrition: Leaf, Pédiatrie: Users, Psychologie: Brain,
}

function SpecialtyCards({ limit }: { limit?: number }) {
  const { data, error, loading } = useResource<Specialty[]>(signal => api('/api/doctors/specialties', { signal }, false))
  if (loading) return <Loading />
  if (error != null) return <Failure error={error} />
  const list = limit ? data?.slice(0, limit) : data
  return list?.length ? <div className="specialty-grid">
    {list.map(item => {
      const Icon = specialtyIcons[item.name] || Stethoscope
      return <Link key={item.id} className="specialty-card" to={'/medecins?specialite=' + item.id}>
        <span className="round-icon"><Icon size={22} /></span><strong>{item.name}</strong><ArrowUpRight size={15} className="card-arrow" />
      </Link>
    })}
  </div> : <Empty title="Aucune spécialité disponible" />
}

export function Specialties() {
  return <section className="shell section-padding inner"><PageHeading title="Spécialités médicales" detail="Parcourez l’annuaire par domaine de soins." /><SpecialtyCards /></section>
}

export function Directory({ privateArea = false }: { privateArea?: boolean }) {
  const [params, update] = useSearchParams()
  const query = params.get('q') || ''
  const specialty = params.get('specialite') || ''
  const [search, setSearch] = useState(query)
  const [page, setPage] = useState(0)
  useEffect(() => { setSearch(query); setPage(0) }, [query, specialty])
  const specialties = useResource<Specialty[]>(signal => api('/api/doctors/specialties', { signal }, false))
  const results = useResource<Doctor[]>(signal => {
    const values = new URLSearchParams({ q: query, page: String(page) })
    if (specialty) values.set('specialty', specialty)
    return api('/api/doctors?' + values, { signal }, false)
  }, [query, specialty, page])

  function apply(nextQuery: string, nextSpecialty: string) {
    const next = new URLSearchParams()
    if (nextQuery.trim()) next.set('q', nextQuery.trim())
    if (nextSpecialty) next.set('specialite', nextSpecialty)
    update(next)
  }

  return <section className={privateArea ? '' : 'shell section-padding inner'}>
    <PageHeading title="Trouver un médecin" detail="Consultez les profils, les spécialités et les créneaux des médecins." />
    <form className="filter-bar card" onSubmit={event => { event.preventDefault(); apply(search, specialty) }}>
      <label><span>Nom, spécialité ou ville</span><input placeholder="Ex. médecine générale" value={search} maxLength={120}
        onChange={event => setSearch(event.target.value)} /></label>
      <label><span>Spécialité</span><select value={specialty} onChange={event => apply(search, event.target.value)}>
        <option value="">Toutes les spécialités</option>{specialties.data?.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
      </select></label>
      <button className="button primary" type="submit"><Search size={17} /> Rechercher</button>
    </form>
    {results.loading ? <Loading /> : results.error != null ? <Failure error={results.error} /> : results.data?.length ?
      <div className="doctor-grid">{results.data.map(doctor => <article className="card doctor-card" key={doctor.id}>
        <span className="avatar">{doctor.name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join('')}</span>
        <h2>{doctor.name}</h2><p className="accent">{doctor.specialty}</p><p><MapPin size={16} /> {doctor.city} · {doctor.clinic}</p>
        <TextLink to={(privateArea ? '/espace/medecins/' : '/medecins/') + doctor.id}>Voir le profil</TextLink>
      </article>)}</div> : <Empty title="Aucun médecin trouvé">Modifiez votre recherche pour voir d’autres résultats.</Empty>}
    <Pager page={page} hasNext={results.data?.length === 60} onChange={setPage} />
  </section>
}

export function DoctorDetail({ account, privateArea = false }: PublicProps & { privateArea?: boolean }) {
  const { id } = useParams()
  const navigate = useNavigate()
  const toast = useToast()
  const [selected, setSelected] = useState<{ slot: Slot; key: string }>()
  const doctor = useResource<Doctor>(signal => api('/api/doctors/' + id, { signal }, false), [id])
  const slots = useResource<Slot[]>(signal => api('/api/doctors/' + id + '/slots', { signal }, false), [id])
  return <section className={privateArea ? '' : 'shell section-padding inner'}>
    <Link className="text-link back" to={privateArea ? '/espace/medecins' : '/medecins'}>← Retour à l’annuaire</Link>
    {doctor.loading ? <Loading /> : doctor.error != null ? <Failure error={doctor.error} /> : doctor.data &&
      <><PageHeading title={doctor.data.name} detail={doctor.data.specialty + ' · ' + doctor.data.clinic + ' · ' + doctor.data.city} />
        {doctor.data.bio && <div className="card section-card"><h2>Présentation</h2><p>{doctor.data.bio}</p></div>}
        <div className="card section-card"><h2>Créneaux disponibles</h2>
          {slots.loading ? <Loading /> : slots.error != null ? <Failure error={slots.error} /> : slots.data?.length ?
            <div className="slot-grid">{slots.data.map(slot => <button key={slot.id} className="slot-button"
              disabled={account != null && account.role !== 'PATIENT'}
              onClick={() => account ? setSelected({ slot, key: crypto.randomUUID() }) :
                navigate('/connexion?retour=' + encodeURIComponent('/medecins/' + id))}>
              <span>{shortDate(slot.startsAt)}</span><strong>{clock(slot.startsAt)}</strong><ChevronRight size={16} />
            </button>)}</div> : <Empty title="Aucun créneau disponible" />}
          {account == null && <p className="muted">Connectez-vous pour réserver un créneau.</p>}
        </div></>}
    {selected && <Confirm title="Confirmer la réservation" detail={'Rendez-vous le ' + formatDate(selected.slot.startsAt) + '.'}
      confirm="Réserver" onClose={() => setSelected(undefined)} onConfirm={async () => {
        await api<Appointment>('/api/appointments', {
          ...json('POST', { slotId: selected.slot.id, doctorId: id }), headers: { 'Idempotency-Key': selected.key },
        })
        toast('Votre demande de rendez-vous a été envoyée.')
        navigate('/espace/rendez-vous')
      }} />}
  </section>
}

function AuthFrame({ title, detail, children }: { title: string; detail: string; children: ReactNode }) {
  return <section className="shell auth-layout">
    <div className="auth-panel"><span className="round-icon"><ShieldCheck size={24} /></span>
      <h1>{title}</h1><p>{detail}</p>{children}</div>
    <div className="auth-photo"><img src="/consultation.png" alt="" /></div>
  </section>
}

export function AuthForm({ mode }: { mode: 'login' | 'patient' | 'doctor' | 'activation' | 'password' }) {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<unknown>()
  const [done, setDone] = useState(false)
  const [link] = useState(() => window.location.hash.slice(1))
  useEffect(() => {
    if (link && (mode === 'activation' || mode === 'password')) {
      window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
    }
  }, [mode, link])
  const login = mode === 'login'
  const register = mode === 'patient' || mode === 'doctor'
  const usingLink = !register && !login && link
  const captions = {
    login: ['Se connecter', 'Retrouvez votre espace MediLink.'],
    patient: ['Créer un compte patient', 'Réservez vos rendez-vous et suivez votre parcours de soins.'],
    doctor: ['Demander un compte médecin', 'Confirmez votre adresse pour transmettre votre demande à l’administration.'],
    activation: ['Activer mon compte', usingLink ? 'Confirmez l’activation de votre compte.' : 'Recevez un nouveau lien d’activation.'],
    password: ['Réinitialiser le mot de passe', usingLink ? 'Choisissez un nouveau mot de passe.' : 'Recevez un lien de réinitialisation.'],
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = Object.fromEntries(new FormData(event.currentTarget).entries())
    setPending(true)
    setError(undefined)
    try {
      if (login) {
        setSession(await api<Session>('/api/auth/login', json('POST', fields), false))
        const back = params.get('retour')
        navigate(back && /^\/medecins\/[a-f0-9-]{36}$/i.test(back) ? back : '/espace', { replace: true })
      } else {
        const path = mode === 'patient' ? 'register' : mode === 'doctor' ? 'doctor-requests' :
          mode === 'activation' ? (usingLink ? 'activation' : 'activation/request') :
            (usingLink ? 'password/reset' : 'password/request')
        await api('/api/auth/' + path, json('POST', usingLink ? { ...fields, token: link } : fields), false)
        setDone(true)
      }
    } catch (reason) { setError(reason) }
    finally { setPending(false) }
  }

  return <AuthFrame title={captions[mode][0]} detail={captions[mode][1]}>
    {done ? <div className="success" role="status">{usingLink ? 'Votre demande a été traitée.' : 'Vérifiez votre boîte de réception.'}
      <TextLink to="/connexion">Se connecter</TextLink></div> : <form onSubmit={submit} className="form-stack">
      {register && <label>Nom complet<input name="name" required maxLength={100} autoComplete="name" /></label>}
      {mode === 'doctor' && <label>Numéro professionnel<input name="professionalNumber" required maxLength={60} /></label>}
      {!usingLink && <label>Adresse e-mail<input name="email" type="email" required maxLength={254} autoComplete="email" /></label>}
      {(login || register || (mode === 'password' && usingLink)) &&
        <label>Mot de passe<input name="password" type="password" required maxLength={72} minLength={login ? undefined : 12}
          autoComplete={login ? 'current-password' : 'new-password'} />{!login && <small>Au moins 12 caractères.</small>}</label>}
      {error != null && <Failure error={error} />}
      <button className="button primary" type="submit" disabled={pending}>{pending ? 'En cours…' :
        login ? 'Se connecter' : register ? 'Envoyer la demande' : usingLink ? 'Confirmer' : 'Envoyer le lien'}<ArrowRight size={17} /></button>
    </form>}
    {login && <div className="auth-links"><Link to="/mot-de-passe">Mot de passe oublié ?</Link><Link to="/activation">Activer mon compte</Link>
      <Link to="/inscription">Créer un compte</Link></div>}
    {mode === 'patient' && <div className="auth-links"><Link to="/demande-medecin">Vous êtes médecin ?</Link><Link to="/connexion">Déjà inscrit ?</Link></div>}
  </AuthFrame>
}

export function About() {
  return <section className="shell section-padding inner"><PageHeading title="À propos de MediLink"
    detail="Une plateforme de téléconsultation pour les patients et les professionnels de santé." />
    <div className="how-grid">{[
      [CalendarCheck, 'Rendez-vous', 'Choisissez un professionnel et gérez vos rendez-vous depuis votre espace.'],
      [ShieldCheck, 'Confidentialité', 'Les médecins autorisés accèdent à votre dossier avec votre consentement et dans le cadre d’une relation de soins.'],
      [Users, 'Espace professionnel', 'Les médecins disposent d’un planning, d’un espace de suivi et d’outils pour rédiger les comptes rendus.'],
    ].map(([Icon, title, detail]) => {
      const AboutIcon = Icon as typeof Search
      return <article className="card section-card" key={String(title)}><span className="round-icon"><AboutIcon size={20} /></span>
        <h2>{String(title)}</h2><p>{String(detail)}</p></article>
    })}</div>
  </section>
}

export function Contact() {
  const contact = import.meta.env.VITE_CONTACT_EMAIL as string | undefined
  return <section className="shell section-padding inner"><PageHeading title="Contact et assistance" />
    <div className="card section-card"><span className="round-icon"><CircleHelp size={22} /></span><h2>Assistance MediLink</h2>
      {contact ? <a className="text-link" href={'mailto:' + contact}>{contact}</a> : <p>Contactez l’établissement qui vous a communiqué l’accès à MediLink.</p>}
      <div className="auth-links"><Link to="/mot-de-passe">Réinitialiser mon mot de passe</Link><Link to="/activation">Renvoyer mon lien d’activation</Link></div></div>
  </section>
}

interface SwaggerWindow extends Window {
  SwaggerUIBundle?: (options: { domNode: HTMLElement; url: string; validatorUrl: null }) => unknown
}

let swaggerLoad: Promise<void> | undefined

export function ApiDocumentation() {
  const container = useRef<HTMLDivElement>(null)
  const [service, setService] = useState('auth')
  const [error, setError] = useState<unknown>()
  useEffect(() => {
    const host = container.current
    if (!host) return
    let active = true
    if (!swaggerLoad) {
      swaggerLoad = new Promise((resolve, reject) => {
        const style = document.createElement('link')
        style.rel = 'stylesheet'; style.href = swaggerStyle
        document.head.appendChild(style)
        const script = document.createElement('script')
        script.src = swaggerScript
        script.onload = () => resolve()
        script.onerror = reject
        document.head.appendChild(script)
      })
    }
    swaggerLoad.then(() => {
      if (active) (window as SwaggerWindow).SwaggerUIBundle?.({ domNode: host, url: '/api/openapi/' + service, validatorUrl: null })
    }).catch(setError)
    return () => { active = false }
  }, [service])
  return <section className="shell section-padding inner"><PageHeading title="Documentation API" />
    <label>Service<select value={service} onChange={event => setService(event.target.value)}>
      <option value="auth">Identité</option><option value="appointments">Rendez-vous</option>
      <option value="records">Dossiers et consentements</option><option value="notifications">Notifications</option>
    </select></label>
    {error != null && <Failure error={error} />}<div key={service} ref={container}></div>
  </section>
}
