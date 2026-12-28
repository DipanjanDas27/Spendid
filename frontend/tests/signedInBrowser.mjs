import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'
import { preview } from 'vite'
import { env } from 'node:process'

export async function signedInBrowser(check) {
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
      session.split('; ').map((pair) => ({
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
    await check({ page, context, url, errors })
  } finally {
    await browser?.close()
    await server.close()
  }
}
