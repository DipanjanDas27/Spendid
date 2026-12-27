// @vitest-environment jsdom
import { expect, it, vi } from 'vitest'
const client = vi.hoisted(() => ({
  get: vi.fn(),
  post: vi.fn(),
  request: vi.fn(),
}))
vi.mock('axios', () => ({
  default: { create: () => client, isAxiosError: () => true },
}))
import { loginState, logout, request } from './auth'
it('shares one refresh and obtains a fresh CSRF token for logout', async () => {
  const csrf = { csrfHeader: 'X-XSRF-TOKEN', csrfToken: 'test' }
  const session = { ...csrf, userId: 'owner' }
  client.get
    .mockResolvedValueOnce({
      data: { googleEnabled: true, hasRefreshCookie: true },
    })
    .mockResolvedValueOnce({ status: 401 })
    .mockResolvedValueOnce({ data: csrf })
    .mockResolvedValueOnce({ status: 200, data: session })
    .mockResolvedValueOnce({ data: csrf })
  expect(await Promise.all([loginState(), loginState()])).toEqual([
    session,
    session,
  ])
  expect(client.post).toHaveBeenCalledTimes(1)
  await logout()
  expect(client.post.mock.calls.map((c) => c[0])).toEqual([
    '/refresh',
    '/logout',
  ])
  expect(client.post.mock.calls[0][2].headers).toEqual({
    'X-XSRF-TOKEN': 'test',
  })
})
it('stops a save when the signed-in user changes', async () => {
  client.get
    .mockResolvedValueOnce({ data: { googleEnabled: true } })
    .mockResolvedValueOnce({ status: 200, data: { userId: 'other' } })
  await expect(
    request('owner', 'accounts', {
      key: 'key',
      url: 'accounts',
      method: 'post',
      body: {},
    }),
  ).rejects.toThrow('Session changed')
  expect(client.request).not.toHaveBeenCalled()
})
