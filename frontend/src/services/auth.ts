import axios from 'axios'
const http = axios.create({
  baseURL: '/api',
  timeout: 20000,
  withXSRFToken: false,
})
type Session = { userId: string; csrfHeader: string; csrfToken: string }
export type LoginState = Session | 'disabled' | 'signedOut'
async function post(path: string) {
  const { data } = await http.get<Session>('/csrf')
  await http.post(path, null, {
    headers: { [data.csrfHeader]: data.csrfToken },
  })
}
async function check(): Promise<LoginState> {
  const { data } = await http.get<{
    googleEnabled: boolean
    hasRefreshCookie: boolean
  }>('/auth/status')
  if (!data.googleEnabled) return 'disabled'
  const session = await http.get<Session>('/session', {
    validateStatus: (s) => s === 200 || s === 401,
  })
  if (session.status === 200) return session.data
  if (!data.hasRefreshCookie) return 'signedOut'
  try {
    await post('/refresh')
    return (await http.get<Session>('/session')).data
  } catch (e) {
    if (axios.isAxiosError(e) && e.response?.status === 401) return 'signedOut'
    throw e
  }
}
function exclusive<T>(work: () => Promise<T>): Promise<T> {
  return navigator.locks
    ? navigator.locks.request('spendid-auth', work)
    : work()
}
let pending: Promise<LoginState> | undefined
export function loginState() {
  return (pending ??= exclusive(check).finally(() => {
    pending = undefined
  }))
}
export function logout() {
  return exclusive(() => post('/logout'))
}
export type Command = { url: string; method: 'post' | 'put'; body: object }
export async function request<T>(
  user: string,
  url: string,
  write?: Command & { key: string },
): Promise<T> {
  async function send(session?: Session) {
    return (
      await http.request<T>({
        url,
        method: write?.method ?? 'get',
        timeout: url.startsWith('assistant/') ? 95000 : 20000,
        data: write?.body,
        headers:
          write && session
            ? {
                'Idempotency-Key': write.key,
                [session.csrfHeader]: session.csrfToken,
              }
            : {},
      })
    ).data
  }
  async function verified() {
    const session = await loginState()
    if (typeof session === 'string' || session.userId !== user) {
      window.dispatchEvent(new Event('sessionchange'))
      throw Error('Session changed')
    }
    return session
  }
  try {
    return await send(write ? await verified() : undefined)
  } catch (e) {
    if (!axios.isAxiosError(e) || e.response?.status !== 401) throw e
    return send(await verified())
  }
}
