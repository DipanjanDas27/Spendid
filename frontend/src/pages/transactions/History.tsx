import { useSearchParams } from 'react-router-dom'
import {
  ArrowDownLeft,
  ArrowUpRight,
  ArrowLeftRight,
  ChevronRight,
} from 'lucide-react'
import { money } from '../../lib/format'
import { api } from '../../services/api'
import type { Editor } from '../../services/commands'
import type { Workspace } from '../../types/workspace'
type Props = { user: string; data: Workspace; open: (e: Editor) => void }
export function History({ data, user, open }: Props) {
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
