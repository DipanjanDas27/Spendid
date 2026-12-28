import assert from 'node:assert/strict'
import { env } from 'node:process'
env.RENDER_ORIGIN = 'https://example.onrender.com.invalid'
await assert.rejects(import('../vercel.mjs?invalid'), /RENDER_ORIGIN/)
env.RENDER_ORIGIN = 'https://example.onrender.com'
const { config } = await import('../vercel.mjs')
for (const prefix of ['/api', '/oauth2', '/login/oauth2']) {
  const source = prefix + '/:path*'
  const rule = config.rewrites.find((route) => route.source === source)
  assert.equal(rule.destination, env.RENDER_ORIGIN + source)
  assert.equal(
    config.headers.find((route) => route.source === source).headers[0].value,
    'private, no-store',
  )
}
const pages = config.rewrites.find((r) => r.destination === '/index.html')
const pattern = new RegExp('^' + pages.source.replace(':page', '') + '$')
for (const path of ['/dashboard', '/reports', '/transactions', '/imports'])
  assert.match(path, pattern)
assert.doesNotMatch('/api/session', pattern)
