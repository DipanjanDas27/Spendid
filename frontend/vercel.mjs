// Browser cookies stay on the frontend host, including during Google's callback.
const backend = process.env.RENDER_ORIGIN
if (!/^https:\/\/[a-z0-9-]+\.onrender\.com$/.test(backend ?? '')) {
  throw new Error(
    'Set RENDER_ORIGIN to the Render HTTPS origin without a trailing slash',
  )
}

const proxyPaths = ['api', 'oauth2', 'login/oauth2']
export const config = {
  framework: 'vite',
  outputDirectory: 'dist',
  headers: proxyPaths.map((prefix) => ({
    source: '/' + prefix + '/:path*',
    headers: [{ key: 'Cache-Control', value: 'private, no-store' }],
  })),
  rewrites: [
    ...proxyPaths.map((prefix) => ({
      source: '/' + prefix + '/:path*',
      destination: backend + '/' + prefix + '/:path*',
    })),
    {
      source:
        '/:page(dashboard|reports|accounts|transactions|categories|payees|events|loans|planning|imports)',
      destination: '/index.html',
    },
  ],
}
