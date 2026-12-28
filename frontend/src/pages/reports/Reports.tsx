import { Assistant } from '../../components/custom/Assistant'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import {
  ArrowRight,
  Plus,
  ArrowDownLeft,
  ArrowUpRight,
  Activity,
} from 'lucide-react'
import {
  api,
  type Interval,
  type Period,
  type Report,
} from '../../services/api'
import { money, today } from '../../lib/format'
import type { Workspace } from '../../types/workspace'
import type { Editor } from '../../services/commands'
import { BanknoteArt } from '../../components/ui/BanknoteArt'
import { MovementIcon } from '../../components/ui/MovementIcon'
import {
  CalendarDays,
  Landmark,
  Wallet,
  PiggyBank,
  Users,
  HandCoins,
} from 'lucide-react'
import './reports.css'

type Props = {
  user: string
  data: Workspace
  overview: boolean
  open: (e: Editor) => void
}
const metrics = [
  ['income', 'Income', ArrowDownLeft],
  ['expenses', 'Expenses', ArrowUpRight],
  ['netCashFlow', 'Net cash flow', Activity],
] as const
const details = [
  ['inflow', 'Money in'],
  ['outflow', 'Money out'],
  ['refunds', 'Refunds'],
  ['transfersOut', 'Between your accounts'],
  ['eventPayments', 'Group bills you paid'],
  ['eventExpenseShare', 'Your share of bills'],
  ['eventContributions', 'Group repayments sent'],
  ['eventCollections', 'Group repayments received'],
  ['loanPrincipalIn', 'Loan amounts received'],
  ['loanPrincipalOut', 'Loan amounts paid'],
  ['interestReceived', 'Interest received'],
  ['interestPaid', 'Interest paid'],
] as const
function label(date: string, period: Interval) {
  return new Date(date + 'T00:00:00Z').toLocaleDateString('en-IN', {
    timeZone: 'UTC',
    year: 'numeric',
    month: period === 'YEAR' ? undefined : 'short',
    day: period === 'DAY' ? 'numeric' : undefined,
  })
}
function history(p: Period, id?: string | null) {
  return (
    '/transactions?from=' +
    p.from +
    '&to=' +
    p.to +
    (id ? '&categoryId=' + id : '')
  )
}
// Only the drawing scale uses ratios. Displayed values come directly from the report.
function scale(amounts: string[]) {
  const magnitude = (s: string) => BigInt(s.replace('-', '').replace('.', ''))
  const max = amounts.map(magnitude).reduce((a, b) => (a > b ? a : b), 1n)
  return (s: string) => Number((magnitude(s) * 10000n) / max) / 100 + '%'
}
function Bar({
  amount,
  width,
  prior = false,
}: {
  amount: string
  width: (v: string) => string
  prior?: boolean
}) {
  return (
    <div className="bar" aria-hidden="true">
      <div
        className={prior ? 'prior' : amount.startsWith('-') ? 'negative' : ''}
        style={{ width: width(amount) }}
      />
    </div>
  )
}
function Comparison({ report, period }: { report: Report; period: Interval }) {
  const { selected, previous } = report
  const width = scale(
    metrics.flatMap(([key]) => [selected.flow[key], previous.flow[key]]),
  )
  return (
    <section className="panel">
      <h2>Period comparison</h2>
      {metrics.map(([key, title]) => (
        <div className="comparison" key={key}>
          <b>{title}</b>
          {[selected, previous].map((p, i) => (
            <div key={p.from}>
              <div className="between">
                <span>{label(p.from, period)}</span>
                <strong>{money(p.flow[key])}</strong>
              </div>
              <Bar amount={p.flow[key]} width={width} prior={i === 1} />
            </div>
          ))}
        </div>
      ))}
      <p>Bars show size. A minus sign means a negative total.</p>
    </section>
  )
}
const palette = [
  '#087f64',
  '#92d7b0',
  '#8189dd',
  '#f5bd6c',
  '#64b8cd',
  '#d37a88',
]
// Use the server total for the ring. Signed categories use bars instead.
function ring(amounts: string[], total: string) {
  if (
    !amounts.length ||
    amounts.length > palette.length ||
    total.startsWith('-') ||
    amounts.some((a) => a.startsWith('-'))
  )
    return
  const units = BigInt(total.replace('.', ''))
  if (!units) return
  let offset = 0n
  const stops = amounts.map((value, i) => {
    const start = offset
    offset += BigInt(value.replace('.', ''))
    return (
      palette[i] +
      ' ' +
      Number((start * 10000n) / units) / 100 +
      '% ' +
      Number((offset * 10000n) / units) / 100 +
      '%'
    )
  })
  if (offset === units) return 'conic-gradient(' + stops.join(',') + ')'
}
function Categories({ period }: { period: Period }) {
  const [kind, set] = useState('EXPENSE')
  const rows = period.categories.filter((c) => c.kind === kind)
  const total = kind === 'EXPENSE' ? period.flow.expenses : period.flow.income
  const background = ring(
    rows.map((c) => c.amount),
    total,
  )
  const width = scale(rows.map((c) => c.amount))
  return (
    <section className="panel">
      <div className="between">
        <h2>By category</h2>
        <select
          aria-label="Category type"
          value={kind}
          onChange={(e) => set(e.target.value)}
        >
          <option value="EXPENSE">Expenses</option>
          <option value="INCOME">Income</option>
        </select>
      </div>
      {rows.length === 0 && (
        <p>No {kind === 'EXPENSE' ? 'expenses' : 'income'} in this period.</p>
      )}
      {background && (
        <div className="ring" aria-hidden="true" style={{ background }}>
          <div>
            <span>{kind === 'EXPENSE' ? 'Expenses' : 'Income'}</span>
            <b>{money(total)}</b>
          </div>
        </div>
      )}
      {rows.map((c, i) => (
        <div className="category-total" key={c.id ?? 'none'}>
          <div className="between">
            {background && (
              <i className="dot" style={{ background: palette[i] }} />
            )}
            {c.id ? (
              <Link to={history(period, c.id)}>{c.name}</Link>
            ) : (
              <span>Uncategorized</span>
            )}
            <strong>{money(c.amount)}</strong>
          </div>
          {!background && <Bar amount={c.amount} width={width} />}
        </div>
      ))}
      {kind === 'EXPENSE' && rows.length > 0 && (
        <p>Refunds reduce spending in the period they arrive.</p>
      )}
    </section>
  )
}
function Snapshot({ report }: { report: Report }) {
  const b = report.currentBalances
  return (
    <section className="panel snapshot">
      <h2>Current balances</h2>
      <div className="positions">
        {(
          [
            [Landmark, 'Bank', b.BANK],
            [Wallet, 'Cash', b.CASH],
            [PiggyBank, 'Set aside in funds', report.currentAllocated],
            [Users, 'Group members owe you', b.EVENT_RECEIVABLE],
            [Users, 'You owe group members', b.EVENT_PAYABLE],
            [HandCoins, 'Loans owed to you', b.LOAN_RECEIVABLE],
            [HandCoins, 'Loans you owe', b.LOAN_PAYABLE],
          ] as const
        ).map(([Icon, name, value]) => (
          <div key={name}>
            <Icon size={17} />
            {name}
            <strong>{money(value)}</strong>
          </div>
        ))}
      </div>
      <p>Funds are already included in your bank and cash balances.</p>
    </section>
  )
}
function Recent({ user }: { user: string }) {
  const q = api.useHistoryQuery({ user, params: 'limit=5' })
  return (
    <section className="panel">
      <div className="between">
        <h2>Recent activity</h2>
        <Link to="/transactions">
          View all <ArrowRight size={16} />
        </Link>
      </div>
      {q.error ? (
        <button onClick={q.refetch}>Retry activity</button>
      ) : !q.data ? (
        <p>Loading…</p>
      ) : q.data.items.length === 0 ? (
        <p>No transactions yet.</p>
      ) : (
        q.data.items.map((e) => (
          <div className="between line activity" key={e.id}>
            <MovementIcon kind={e.kind} />
            <div>
              {e.description}
              <p>
                {label(e.effectiveDate, 'DAY')} ·{' '}
                {e.kind.toLowerCase().replaceAll('_', ' ')}{' '}
                {e.reversedBy && '· Reversed'}
              </p>
            </div>
            <strong>{money(e.amount)}</strong>
          </div>
        ))
      )}
    </section>
  )
}
export default function Reports({ user, data, overview, open }: Props) {
  const [period, setPeriod] = useState<Interval>('MONTH')
  const [date, setDate] = useState(today())
  const q = api.useReportQuery({ user, date, period }, { skip: !date })
  const report = q.currentData
  const active = data.accounts.some((a) => a.active)
  return (
    <div className="reports">
      <header>
        <div>
          <h1>{overview ? 'Dashboard' : 'Reports'}</h1>
        </div>
        {overview ? (
          <button
            onClick={() =>
              open(
                active ? { mode: 'New transaction' } : { resource: 'accounts' },
              )
            }
          >
            <Plus size={18} />
            {active ? 'New transaction' : 'Add account'}
          </button>
        ) : (
          <div className="period-controls">
            <label>
              Compare
              <select
                value={period}
                onChange={(e) => setPeriod(e.target.value as Interval)}
              >
                <option value="DAY">Days</option>
                <option value="MONTH">Months</option>
                <option value="YEAR">Years</option>
              </select>
            </label>
            <label>
              Date in period
              <input
                type="date"
                min="0002-01-01"
                max="9998-12-31"
                value={date}
                onChange={(e) => setDate(e.target.value)}
              />
            </label>
          </div>
        )}
      </header>
      {overview && (
        <div className="balance">
          <BanknoteArt />
          Total balance · INR
          <div className="total">{money(data.totalBalance)}</div>
          <Link to="/accounts">
            View accounts <ArrowRight size={16} />
          </Link>
        </div>
      )}
      {!date ? (
        <p>Choose a date to compare periods.</p>
      ) : q.error ? (
        <button onClick={q.refetch}>Retry report</button>
      ) : !report ? (
        <p role="status">Loading report…</p>
      ) : (
        <>
          {period === 'MONTH' && (
            <Assistant
              key={JSON.stringify([report.selected.flow, report.previous.flow])}
              user={user}
              task={{ month: report.selected.from.slice(0, 7) }}
            />
          )}
          <div className="between period-heading">
            <h2>
              <CalendarDays size={17} />
              {label(report.selected.from, period)}
            </h2>
            {overview ? (
              <Link to="/reports">
                Full report <ArrowRight size={16} />
              </Link>
            ) : (
              <Link to={history(report.selected)}>
                View transactions <ArrowRight size={16} />
              </Link>
            )}
          </div>
          <div className="stats">
            {metrics.map(([key, title, Icon]) => (
              <section key={key}>
                <i className={key}>
                  <Icon size={18} />
                </i>
                {title}
                <strong>{money(report.selected.flow[key])}</strong>
                {overview && (
                  <p>
                    {label(report.previous.from, period)} ·{' '}
                    {money(report.previous.flow[key])}
                  </p>
                )}
              </section>
            ))}
          </div>
          <div className="report-grid">
            {overview ? (
              <Recent user={user} />
            ) : (
              <Comparison report={report} period={period} />
            )}
            <Categories period={report.selected} />
          </div>
          {overview ? (
            <Snapshot report={report} />
          ) : (
            <section className="panel">
              <h2>Money movements</h2>
              <p>
                Transfers stay separate from income and spending. Opening
                balances are excluded.
              </p>
              <table>
                <thead>
                  <tr>
                    <th scope="col">Activity</th>
                    <th scope="col">{label(report.selected.from, period)}</th>
                    <th scope="col">{label(report.previous.from, period)}</th>
                  </tr>
                </thead>
                <tbody>
                  {details.map(([key, title]) => (
                    <tr key={key}>
                      <th scope="row">{title}</th>
                      <td>{money(report.selected.flow[key])}</td>
                      <td>{money(report.previous.flow[key])}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </section>
          )}
        </>
      )}
    </div>
  )
}
