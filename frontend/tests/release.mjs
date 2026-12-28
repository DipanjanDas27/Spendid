import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'

const origin = 'http://localhost:5173'
const browser = await chromium.launch({ channel: 'chrome', headless: true })
try {
  const page = await browser.newPage()
  const failures = []
  page.on('pageerror', (error) => failures.push(error.message))
  await page.route('**/*', (route) => {
    if (new URL(route.request().url()).origin === origin)
      return route.continue()
    return route.abort()
  })
  const get = (path) => page.request.get(origin + path, { maxRedirects: 0 })
  const health = await (await get('/actuator/health')).json()
  assert.equal(health.status, 'UP')
  assert.equal(health.details, undefined)
  assert.equal(health.components, undefined)
  for (const path of [
    '/api/accounts',
    '/api/session',
    '/actuator/env',
    '/.env',
    '/application.yml',
  ]) {
    assert.equal((await get(path)).status(), 401, path)
  }
  assert.equal((await page.request.post(origin + '/api/logout')).status(), 403)
  for (const path of [
    '/',
    '/dashboard',
    '/reports',
    '/accounts',
    '/transactions',
    '/categories',
    '/payees',
    '/events',
    '/loans',
    '/planning',
    '/imports',
  ]) {
    const response = await page.goto(origin + path)
    assert.equal(response.status(), 200, path)
    await page.getByText('Continue with Google').waitFor({ timeout: 5000 })
  }
  const redirect = await get('/oauth2/authorization/google')
  assert.equal(redirect.status(), 302)
  const target = new URL(redirect.headers().location)
  assert.equal(target.origin, 'https://accounts.google.com')
  assert.equal(
    target.searchParams.get('redirect_uri'),
    origin + '/login/oauth2/code/google',
  )
  assert.deepEqual(failures, [])
  console.log(
    'Local release passed health, access control, CSRF, page reload and Google redirect checks.',
  )
} finally {
  await browser.close()
}
