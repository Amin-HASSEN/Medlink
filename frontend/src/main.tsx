import { useEffect, useState, useSyncExternalStore, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import '@fontsource-variable/dm-sans'
import './styles.css'
import { getSession, refreshSession, subscribe, type Account, type Role } from './api'
import { About, ApiDocumentation, AuthForm, Contact, Directory, DoctorDetail, Home, PublicLayout, Specialties } from './public'
import { AccountSettings, AppointmentList, Availability, DashboardLayout, DoctorProfile, Notifications, Overview, Patients } from './dashboard'
import { Consents, MedicalRecords } from './records'
import { AuditLog, SpecialtiesAdmin, Users } from './admin'
import { Loading, PageHeading, Toasts } from './ui'

function RequireRole({ account, role, children }: { account: Account; role: Role; children: ReactNode }) {
  return account.role === role ? children : <Navigate to="/espace" replace />
}

function App() {
  const session = useSyncExternalStore(subscribe, getSession)
  const [ready, setReady] = useState(false)
  const account = session?.account
  const location = useLocation()
  useEffect(() => { window.scrollTo(0, 0) }, [location.pathname])
  useEffect(() => {
    refreshSession().catch(() => null).finally(() => setReady(true))
  }, [])

  const privateLayout = !ready ? <Loading /> : account ? <DashboardLayout account={account} /> : <Navigate to="/connexion" replace />
  const restricted = (role: Role, content: ReactNode) =>
    account ? <RequireRole account={account} role={role}>{content}</RequireRole> : null

  return <Routes>
    <Route element={<PublicLayout account={account} />}>
      <Route index element={<Home />} />
      <Route path="medecins" element={<Directory />} />
      <Route path="medecins/:id" element={<DoctorDetail key={location.pathname} account={account} />} />
      <Route path="specialites" element={<Specialties />} />
      <Route path="a-propos" element={<About />} />
      <Route path="contact" element={<Contact />} />
      <Route path="connexion" element={account ? <Navigate to="/espace" replace /> : <AuthForm key="login" mode="login" />} />
      <Route path="inscription" element={<AuthForm key="patient" mode="patient" />} />
      <Route path="demande-medecin" element={<AuthForm key="doctor" mode="doctor" />} />
      <Route path="activation" element={<AuthForm key="activation" mode="activation" />} />
      <Route path="mot-de-passe" element={<AuthForm key="password" mode="password" />} />
      {import.meta.env.VITE_OPENAPI_PUBLIC !== 'false' && <Route path="documentation-api" element={<ApiDocumentation />} />}
      <Route path="*" element={<section className="shell section-padding inner"><PageHeading title="Page introuvable" /><Link to="/">Retour à l’accueil</Link></section>} />
    </Route>
    <Route path="espace" element={privateLayout}>
      <Route index element={account && <Overview account={account} />} />
      <Route path="rendez-vous" element={account && <AppointmentList account={account} />} />
      <Route path="notifications" element={<Notifications />} />
      <Route path="compte" element={account && <AccountSettings account={account} />} />
      <Route path="medecins" element={restricted('PATIENT', <Directory privateArea />)} />
      <Route path="medecins/:id" element={restricted('PATIENT', <DoctorDetail key={location.pathname} account={account} privateArea />)} />
      <Route path="dossier" element={account && restricted('PATIENT', <MedicalRecords key="patient-records" account={account} />)} />
      <Route path="documents" element={account && restricted('PATIENT', <MedicalRecords key="patient-documents" account={account} documents />)} />
      <Route path="consentements" element={restricted('PATIENT', <Consents />)} />
      <Route path="profil" element={account && restricted('DOCTOR', <DoctorProfile account={account} />)} />
      <Route path="disponibilites" element={restricted('DOCTOR', <Availability />)} />
      <Route path="patients" element={restricted('DOCTOR', <Patients />)} />
      <Route path="patients/:patient" element={account && restricted('DOCTOR', <MedicalRecords key={location.pathname} account={account} />)} />
      <Route path="patients/:patient/documents" element={account && restricted('DOCTOR', <MedicalRecords key={location.pathname} account={account} documents />)} />
      <Route path="utilisateurs" element={restricted('ADMIN', <Users key="users" />)} />
      <Route path="approbations" element={restricted('ADMIN', <Users key="approvals" approvals />)} />
      <Route path="specialites" element={restricted('ADMIN', <SpecialtiesAdmin />)} />
      <Route path="audit" element={restricted('ADMIN', <AuditLog />)} />
      <Route path="*" element={<Navigate to="/espace" replace />} />
    </Route>
  </Routes>
}

createRoot(document.getElementById('root')!).render(
  <BrowserRouter><Toasts><App /></Toasts></BrowserRouter>,
)
