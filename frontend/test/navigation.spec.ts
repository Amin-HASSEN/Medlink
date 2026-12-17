import { expect, test } from '@playwright/test'
import { readFileSync } from 'node:fs'

const env = Object.fromEntries(readFileSync(new URL('../../.env', import.meta.url), 'utf8').split(/\r?\n/)
  .filter(line => /^(BOOTSTRAP_ADMIN_EMAIL|BOOTSTRAP_ADMIN_PASSWORD)=/.test(line))
  .map(line => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]))

test('the public directory loads live specialties and filters doctors', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Prenez soin de vous, où que vous soyez.' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Cardiologie' })).toBeVisible()
  await page.getByRole('link', { name: 'Cardiologie' }).click()
  await expect(page.getByRole('heading', { name: 'Trouver un médecin' })).toBeVisible()
  await expect(page.getByRole('combobox', { name: 'Spécialité', exact: true }).locator('option:checked')).toHaveText('Cardiologie')
})

test('protected routes redirect to login and admin login opens the correct workspace', async ({ page }) => {
  await page.goto('/espace/audit')
  await expect(page).toHaveURL(/\/connexion$/)
  await page.getByLabel('Adresse e-mail').fill(env.BOOTSTRAP_ADMIN_EMAIL)
  await page.getByLabel('Mot de passe', { exact: true }).fill(env.BOOTSTRAP_ADMIN_PASSWORD)
  await page.getByRole('button', { name: 'Se connecter' }).click()
  await expect(page.getByRole('heading', { name: /Bonjour, Administration MediLink/ })).toBeVisible()
  await page.goto('/espace/audit')
  await expect(page.getByRole('heading', { name: 'Journal des accès' })).toBeVisible()
  await page.goto('/espace/dossier')
  await expect(page).toHaveURL(/\/espace$/)
  expect(await page.evaluate(() => localStorage.length)).toBe(0)
})
