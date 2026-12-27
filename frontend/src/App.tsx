import { lazy, Suspense, useEffect, useState } from 'react'
import {
  NavLink,
  Navigate,
  Route,
  Routes,
  Link,
  useSearchParams,
} from 'react-router-dom'
import {
  CalendarDays,
  HandCoins,
  PiggyBank,
  FileSpreadsheet,
  Wallet,
  ArrowLeftRight,
  Tags,
  Users,
  LogOut,
  Plus,
  Landmark,
  Pencil,
  ArrowUpRight,
  ArrowDownLeft,
  ChevronRight,
  Layers,
  RefreshCw,
} from 'lucide-react'
import { loginState, logout, type LoginState } from './identity/auth'
import {
  api,
  store,
  money,
  today,
  type Workspace,
  type Resource,
} from './store'
import { EditDialog } from './Editor'
import type { Editor } from './commands'
import './App.css'

const Events = lazy(() =>
  import('./Events').then((m) => ({ default: m.Events })),
)
const Loans = lazy(() => import('./Loans').then((m) => ({ default: m.Loans })))
const Planning = lazy(() =>
  import('./Planning').then((m) => ({ default: m.Planning })),
)
const Imports = lazy(() =>
  import('./Imports').then((m) => ({ default: m.Imports })),
)
const features = [
  ['events', 'Shared events', CalendarDays, Events],
  ['loans', 'Loans', HandCoins, Loans],
  ['planning', 'Funds & budgets', PiggyBank, Planning],
  ['imports', 'Statements', FileSpreadsheet, Imports],
] as const
const pages = {
  accounts: ['Accounts', Wallet, 'Add account'],
  transactions: ['Transactions', ArrowLeftRight, 'New transaction'],
  categories: ['Categories', Tags, 'Add category'],
  payees: ['Payees', Users, 'Add payee'],
} as const
const brand = (
  <div className="brand">
    <Layers /> Spendid
  </div>
)
function Landscape() {
  return (
    <svg
      className="art"
      viewBox="0 0 500 300"
      preserveAspectRatio="xMidYMax slice"
      aria-hidden="true"
    >
      <circle cx="328" cy="110" r="63" fill="#ffce83" />
      <path fill="#8dc5a6" d="M0 112Q80 90 214 180T500 124V300H0Z" />
      <path fill="#599981" d="M0 235Q100 230 252 160T500 128V300H0Z" />
      <path fill="#226b59" d="M0 162Q126 123 286 225T500 172V300H0Z" />
      <path fill="#11483d" d="M0 262Q218 265 342 212T500 174V300H0Z" />
      {Array.from({ length: 12 }, (_, i) => (
        <path
          key={i}
          d={`M-40 ${206 + i * 6} Q90 ${130 + i * 7} 240 ${230 + i * 5} T550 ${145 + i * 11}`}
          fill="none"
          stroke="#dbf1c1"
          opacity=".4"
        />
      ))}
    </svg>
  )
}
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
          {brand}
          <h1>
            Know where your
            <br />
            money goes.
          </h1>
          <Landscape />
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
type Props = { user: string; data: Workspace; open: (e: Editor) => void }
function Shell({ user, signOut }: { user: string; signOut: () => void }) {
  const { data, error, refetch } = api.useWorkspaceQuery(user)
  const [editor, open] = useState<Editor | null>(null)
  const keys = Object.keys(pages) as (keyof typeof pages)[]
  return (
    <div className="shell">
      <aside>
        {brand}
        <nav>
          {keys.map((k) => {
            const [name, Icon] = pages[k]
            return (
              <NavLink key={k} to={'/' + k}>
                <Icon size={19} />
                {name}
              </NavLink>
            )
          })}
          {features.map(([path, label, Icon]) => (
            <NavLink key={path} to={'/' + path}>
              <Icon size={19} />
              {label}
            </NavLink>
          ))}
        </nav>
        <button onClick={signOut}>
          <LogOut size={18} />
          Sign out
        </button>
      </aside>
      <main>
        {error ? (
          <button onClick={refetch}>Retry loading accounts</button>
        ) : !data ? (
          <p>Loading…</p>
        ) : (
          <Routes>
            {features.map(([path, , , Screen]) => (
              <Route
                key={path}
                path={'/' + path}
                element={
                  <Suspense fallback={<p>Loading…</p>}>
                    <Screen user={user} data={data} />
                  </Suspense>
                }
              />
            ))}
            {keys.map((k) => {
              const [name, , action] = pages[k]
              const needsAccount =
                k === 'transactions' && !data.accounts.some((a) => a.active)
              return (
                <Route
                  key={k}
                  path={'/' + k}
                  element={
                    <>
                      <header>
                        <div>
                          <small>MY WORKSPACE</small>
                          <h1>{name}</h1>
                        </div>
                        <button
                          onClick={() =>
                            open(
                              k === 'transactions'
                                ? !needsAccount
                                  ? { mode: 'New transaction' }
                                  : { resource: 'accounts' }
                                : { resource: k },
                            )
                          }
                        >
                          <Plus size={18} />
                          {needsAccount ? 'Add account' : action}
                        </button>
                      </header>
                      {k === 'transactions' ? (
                        <History user={user} data={data} open={open} />
                      ) : (
                        <Catalog
                          resource={k}
                          user={user}
                          data={data}
                          open={open}
                        />
                      )}
                    </>
                  }
                />
              )
            })}
            <Route path="*" element={<Navigate to="/accounts" replace />} />
          </Routes>
        )}
        {editor && data && (
          <EditDialog
            editor={editor}
            user={user}
            data={data}
            close={() => open(null)}
          />
        )}
      </main>
    </div>
  )
}
function Catalog({
  resource,
  user,
  data,
  open,
}: Props & { resource: Resource }) {
  const accounts = resource === 'accounts'
  const report = api.useReportQuery(
    { user, date: today() },
    { skip: !accounts },
  )
  const flow = report.data?.selected.flow
  return (
    <>
      {accounts && (
        <>
          <div className="balance">
            <Landscape />
            <div>
              Total balance · INR<h1>{money(data.totalBalance)}</h1>
              <Link to="/transactions">
                View transactions <ChevronRight size={17} />
              </Link>
            </div>
          </div>
          {flow ? (
            <div className="stats">
              {[
                ['Income', flow.income],
                ['Expenses', flow.expenses],
                ['Net cash flow', flow.netCashFlow],
              ].map(([label, value]) => (
                <section key={label}>
                  {label} · This month<strong>{money(value)}</strong>
                </section>
              ))}
            </div>
          ) : report.error ? (
            <button onClick={report.refetch}>Retry monthly totals</button>
          ) : (
            <p>Loading totals…</p>
          )}
        </>
      )}
      <h2>
        {accounts ? 'Bank & cash' : pages[resource][0]}{' '}
        <span>{data[resource].length}</span>
      </h2>
      <section>
        {data[resource].length === 0 && (
          <div className="empty">
            <Wallet />
            <h3>No {resource} yet</h3>
            {accounts
              ? 'Add a bank account or cash wallet to get started.'
              : 'Use the add button above to create your first one.'}
          </div>
        )}
        {data[resource].map((item) => {
          const Icon = accounts
            ? item.kind === 'BANK'
              ? Landmark
              : Wallet
            : pages[resource][1]
          return (
            <div className="row" key={item.id}>
              <i>
                <Icon size={21} />
              </i>
              <div className="grow">
                <b>{item.name}</b>
                <p>
                  {item.kind ?? item.type}
                  {item.parentId &&
                    ' · ' +
                      data.categories.find((c) => c.id === item.parentId)?.name}
                  {!item.active && ' · Archived'}
                </p>
              </div>
              {'balance' in item && typeof item.balance === 'string' && (
                <strong>{money(item.balance)}</strong>
              )}
              <button
                className="icon"
                aria-label={'Edit ' + item.name}
                onClick={() => open({ resource, item })}
              >
                <Pencil size={17} />
              </button>
            </div>
          )
        })}
      </section>
    </>
  )
}
function History({ data, user, open }: Props) {
  const [params, set] = useSearchParams()
  const offset = Number(params.get('offset') || 0)
  function filter(key: string, value: string) {
    const copy = new URLSearchParams(params)
    copy.delete('offset')
    if (value) copy.set(key, value)
    else copy.delete(key)
    set(copy)
  }
  const query = api.useHistoryQuery({ user, params: params.toString() })
  return (
    <>
      <div className="filters">
        {(['accounts', 'categories', 'payees'] as const).map((k) => {
          const key = k === 'categories' ? 'categoryId' : k.slice(0, -1) + 'Id'
          return (
            <select
              key={k}
              aria-label={k}
              value={params.get(key) ?? ''}
              onChange={(e) => filter(key, e.target.value)}
            >
              <option value="">All {k}</option>
              {data[k].map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name}
                </option>
              ))}
            </select>
          )
        })}
        {['from', 'to'].map((k) => (
          <label key={k}>
            {k}
            <input
              type="date"
              value={params.get(k) ?? ''}
              onChange={(e) => filter(k, e.target.value)}
            />
          </label>
        ))}
        <button className="link" onClick={() => set({})}>
          Clear
        </button>
      </div>
      <section>
        {query.error ? (
          <button onClick={query.refetch}>Retry loading transactions</button>
        ) : !query.currentData ? (
          <p>Loading…</p>
        ) : query.currentData.items.length === 0 ? (
          <p className="empty">No transactions found</p>
        ) : (
          query.currentData.items.map((entry) => {
            const Icon =
              entry.kind === 'INCOME' || entry.kind === 'REFUND'
                ? ArrowDownLeft
                : entry.kind === 'EXPENSE'
                  ? ArrowUpRight
                  : ArrowLeftRight
            const editable =
              ['EXPENSE', 'INCOME', 'REFUND', 'TRANSFER', 'OPENING'].includes(
                entry.kind,
              ) && !entry.reversedBy
            return (
              <details key={entry.id}>
                <summary className="row">
                  <i>
                    <Icon size={21} />
                  </i>
                  <div className="grow">
                    <b>{entry.description}</b>
                    <p>
                      {entry.effectiveDate} · {entry.kind.replaceAll('_', ' ')}{' '}
                      {entry.reversedBy && '· Reversed'}
                    </p>
                  </div>
                  <strong>{money(entry.amount)}</strong>
                  <ChevronRight size={16} />
                </summary>
                <div className="details">
                  <p>Transaction ID · {entry.id}</p>
                  {entry.lines.map((l, i) => (
                    <p key={i}>
                      {data.accounts.find((a) => a.id === l.accountId)?.name ??
                        data.categories.find((c) => c.id === l.categoryId)
                          ?.name ??
                        l.ledgerKind.replaceAll('_', ' ')}{' '}
                      · {money(l.debit === '0.00' ? l.credit : l.debit)}
                    </p>
                  ))}
                  {editable &&
                    (['Correct', 'Reverse', 'Refund'] as const)
                      .filter((m) => m !== 'Refund' || entry.kind === 'EXPENSE')
                      .map((mode) => (
                        <button
                          key={mode}
                          className="link"
                          onClick={() => open({ mode, entry })}
                        >
                          {mode}
                        </button>
                      ))}
                </div>
              </details>
            )
          })
        )}
      </section>
      <footer>
        {offset > 0 && (
          <button
            onClick={() => filter('offset', String(Math.max(0, offset - 50)))}
          >
            Previous
          </button>
        )}
        {query.currentData?.hasMore && (
          <button onClick={() => filter('offset', String(offset + 50))}>
            Next
          </button>
        )}
      </footer>
    </>
  )
}
