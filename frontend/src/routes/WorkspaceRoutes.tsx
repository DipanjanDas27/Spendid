import { lazy, Suspense, useState } from 'react'
import { NavLink, Navigate, Route, Routes } from 'react-router-dom'
import { LayoutDashboard, ChartColumn, LogOut, Plus } from 'lucide-react'
import { pages, features } from './navigation'
import { Brand } from '../components/ui/Brand'
import { api } from '../services/api'
import { EditDialog } from '../components/custom/EditDialog'
import type { Editor } from '../services/commands'
import { Catalog } from '../pages/accounts/Catalog'
import { History } from '../pages/transactions/History'
const Reports = lazy(() => import('../pages/reports/Reports'))
export function Shell({
  user,
  signOut,
}: {
  user: string
  signOut: () => void
}) {
  const { data, error, refetch } = api.useWorkspaceQuery(user)
  const [editor, open] = useState<Editor | null>(null)
  const keys = Object.keys(pages) as (keyof typeof pages)[]
  return (
    <div className="shell">
      <aside>
        <Brand />
        <nav aria-label="Workspace">
          <NavLink to="/dashboard">
            <LayoutDashboard size={19} />
            Dashboard
          </NavLink>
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
          <NavLink to="/reports">
            <ChartColumn size={19} />
            Reports
          </NavLink>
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
            {['dashboard', 'reports'].map((path) => (
              <Route
                key={path}
                path={'/' + path}
                element={
                  <Suspense fallback={<p>Loading…</p>}>
                    <Reports
                      user={user}
                      data={data}
                      overview={path === 'dashboard'}
                      open={open}
                    />
                  </Suspense>
                }
              />
            ))}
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
            <Route path="*" element={<Navigate to="/dashboard" replace />} />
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
