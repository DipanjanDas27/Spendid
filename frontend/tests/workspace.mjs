import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
import { preview } from 'vite'
import { createRequire } from 'node:module'
import { resolve } from 'node:path'
import { env } from 'node:process'

const require = createRequire(import.meta.url)
const session = env.SPENDID_TEST_SESSION
delete env.SPENDID_TEST_SESSION
assert(session && /^\d+$/.test(env.SPENDID_TEST_PORT))
const server = await preview({
  preview: {
    host: '127.0.0.1',
    port: 0,
    proxy: { '/api': 'http://localhost:' + env.SPENDID_TEST_PORT },
  },
})
const url = 'http://127.0.0.1:' + server.httpServer.address().port
let browser
try {
  browser = await chromium.launch({ channel: 'chrome', headless: true })
  const context = await browser.newContext()
  await context.addCookies(
    session
      .split('; ')
      .map((pair) => ({
        url,
        name: pair.split('=')[0],
        value: pair.slice(pair.indexOf('=') + 1),
        httpOnly: true,
      })),
  )
  const page = await context.newPage()
  page.setDefaultTimeout(6000)
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  await page.goto(url)
  const text = (name) => page.getByText(name, { exact: true }).first().waitFor()
  await text('₹356.00')
  await text('₹116.00')
  await page.addScriptTag({ path: require.resolve('axe-core/axe.min.js') })
  const issues = []
  async function inspect() {
    const route = new URL(page.url()).pathname
    console.log('Checking', route)
    for (const width of [360, 1280]) {
      await page.setViewportSize({ width, height: 840 })
      await page.evaluate(() => document.fonts.ready)
      if (route === '/dashboard' || route === '/reports')
        await page.screenshot({
          path: resolve('../backend/target/' + route.slice(1) + width + '.png'),
          fullPage: true,
        })
      assert(
        await page.evaluate(
          () => document.documentElement.scrollWidth <= innerWidth,
        ),
        route + ' overflows at ' + width,
      )
    }
    const violations = await page.evaluate(async () =>
      (
        await window.axe.run(document, {
          runOnly: { type: 'tag', values: ['wcag2a', 'wcag2aa', 'wcag21aa'] },
        })
      ).violations.map((v) => [v.id, v.nodes.slice(0, 3).map((n) => n.target)]),
    )
    if (violations.length) console.log(JSON.stringify(violations))
    if (violations.length) issues.push({ route, violations })
  }
  await inspect()
  const reports = page.getByRole('link', { name: 'Reports', exact: true })
  await reports.focus()
  await page.keyboard.press('Enter')
  await text('Period comparison')
  await inspect()
  for (const period of ['DAY', 'YEAR', 'MONTH']) {
    console.log('Comparing', period)
    await page
      .getByRole('combobox', { name: 'Compare', exact: true })
      .selectOption(period)
    const date = await page.locator('input[type=date]').inputValue()
    const { selected } = await (
      await context.request.get(
        url + '/api/reports?period=' + period + '&date=' + date,
      )
    ).json()
    const title = new Date(selected.from + 'T00:00:00Z').toLocaleDateString(
      'en-IN',
      {
        timeZone: 'UTC',
        year: 'numeric',
        month: period === 'YEAR' ? undefined : 'short',
        day: period === 'DAY' ? 'numeric' : undefined,
      },
    )
    await page.getByRole('heading', { name: title, exact: true }).waitFor()
    assert.equal(selected.flow.expenses, '116.00')
    await text('₹116.00')
  }
  await page.getByLabel('Category type').selectOption('INCOME')
  await page.locator('.category-total').getByText('₹2.00').waitFor()
  await page.getByLabel('Category type').selectOption('EXPENSE')
  await page.getByRole('link', { name: 'Food', exact: true }).click()
  await text('Snacks')
  assert.equal(await page.getByText('Lunch', { exact: true }).count(), 0)
  for (const [name, ready] of [
    ['Accounts', 'Bank & cash'],
    ['Transactions', 'Clear'],
    ['Categories', 'Add category'],
    ['Payees', 'Add payee'],
    ['Shared events', 'Add bill'],
    ['Loans', 'Record repayment'],
    ['Funds & budgets', 'Move money'],
    ['Statements', 'Upload statement'],
  ]) {
    await page.getByRole('link', { name, exact: true }).click()
    await page.getByText(ready, { exact: false }).first().waitFor()
    await inspect()
  }
  await page.getByText('Upload statement').click()
  const dialog = page.getByRole('dialog')
  await dialog
    .locator('input[type=file]')
    .setInputFiles(resolve('../backend/target/browser.xlsx'))
  await dialog.locator('[name=accountId]').selectOption({ label: 'Wallet' })
  await dialog.locator('[name=dateFormat]').selectOption('ISO')
  for (const key of ['date', 'description', 'debit', 'credit'])
    await dialog.locator('[name=' + key + ']').fill(key)
  await dialog.getByText('Upload for review').click()
  await page
    .getByText(/Excel purchase/)
    .first()
    .waitFor()
  await page.getByRole('link', { name: 'Dashboard' }).click()
  await text('₹356.00')
  assert.deepEqual(errors, [])
  assert.deepEqual(issues, [])
  console.log('Browser checks passed')
} finally {
  await browser?.close()
  await server.close()
}
