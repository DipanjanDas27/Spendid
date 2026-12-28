import { useState, useEffect } from 'react'
import { ArrowUpRight, RefreshCw } from 'lucide-react'
import { loginState, logout, type LoginState } from './services/auth'
import { api } from './services/api'
import { store } from './store'
import { Shell } from './routes/WorkspaceRoutes'
import { Brand } from './components/ui/Brand'
import { BanknoteArt } from './components/ui/BanknoteArt'
import './styles/App.css'
export default function App() {
  const [session, set] = useState<LoginState | 'loading' | 'error'>('loading')
  useEffect(() => {
    let active = true
    function check() {
      loginState().then(
        (s) => {
          if (active) set(s)
        },
        () => {
          if (active) set('error')
        },
      )
    }
    check()
    window.addEventListener('focus', check)
    window.addEventListener('sessionchange', check)
    return () => {
      active = false
      window.removeEventListener('focus', check)
      window.removeEventListener('sessionchange', check)
    }
  }, [])
  async function signOut() {
    set('loading')
    try {
      await logout()
      set('signedOut')
    } catch {
      set('error')
    } finally {
      store.dispatch(api.util.resetApiState())
    }
  }
  if (typeof session === 'object')
    return (
      <Shell key={session.userId} user={session.userId} signOut={signOut} />
    )
  return (
    <main className="login">
      <section>
        <div className="poster">
          <Brand />
          <h1>
            Know where your
            <br />
            money goes.
          </h1>
          <BanknoteArt />
        </div>
        <div className="welcome">
          <small>PERSONAL FINANCE</small>
          <h2>Welcome to Spendid</h2>
          {session === 'loading' ? (
            <p>Checking sign-in…</p>
          ) : session === 'signedOut' ? (
            <>
              <p>
                Sign in to manage your accounts and spending. Your first sign-in
                creates an account.
              </p>
              <a className="primary" href="/oauth2/authorization/google">
                Continue with Google <ArrowUpRight />
              </a>
            </>
          ) : (
            <>
              <p role="status">
                {session === 'disabled'
                  ? 'Google sign-in isn’t configured on this server.'
                  : 'Couldn’t connect to your account.'}
              </p>
              <button onClick={() => location.reload()}>
                <RefreshCw size={16} /> Try again
              </button>
            </>
          )}
        </div>
      </section>
    </main>
  )
}
