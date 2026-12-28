import { Link } from 'react-router-dom'
import { Wallet, Landmark, Pencil, ChevronRight } from 'lucide-react'
import { BanknoteArt } from '../../components/ui/BanknoteArt'
import { money, today } from '../../lib/format'
import { pages } from '../../routes/navigation'
import { api } from '../../services/api'
import type { Editor } from '../../services/commands'
import type { Workspace, Resource } from '../../types/workspace'
type Props = { user: string; data: Workspace; open: (e: Editor) => void }
export function Catalog({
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
            <BanknoteArt />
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
