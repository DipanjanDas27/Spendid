import { PiggyBank, Wallet, ShieldAlert } from 'lucide-react'
import { AmountTrack } from '../../components/ui/AmountTrack'
import { useState } from 'react'
import {
  Action,
  Read,
  Field,
  type Props,
} from '../../components/ui/FormControls'
import { money, today } from '../../lib/format'
type Pool = {
  allocated: string
  unallocated: string
  shortfall: string
  funds: {
    id: string
    name: string
    allocated: string
    target?: string
    remainingToTarget?: string
  }[]
}
type Move = {
  operationId: string
  fundId: string
  type: string
  effectiveDate: string
  amount: string
  notes: string
}
type Budget = {
  id: string
  categoryName: string
  spent: string
  remaining: string
  limit: string
  overBudget: string
  alert: string
}
export function Planning({ user, data }: Props) {
  const [month, set] = useState(today().slice(0, 7))
  return (
    <div className="feature">
      <header>
        <h1>Funds & budgets</h1>
        <Action
          user={user}
          label="New fund"
          build={(v) => ({
            url: 'funds',
            method: 'post',
            body: {
              name: v.name,
              currency: 'INR',
              ...(v.target ? { target: v.target } : {}),
            },
          })}
        >
          <Field label="Fund name" name="name" />
          <Field
            name="target"
            type="money"
            label="Savings goal (₹, optional)"
            optional
          />
        </Action>
      </header>
      <Read<Pool> user={user} url="funds">
        {(pool) => (
          <>
            <div className="stats">
              <section>
                <i>
                  <PiggyBank size={18} />
                </i>
                Set aside<strong>{money(pool.allocated)}</strong>
              </section>
              <section>
                <i>
                  <Wallet size={18} />
                </i>
                Available to set aside<strong>{money(pool.unallocated)}</strong>
              </section>
              <section>
                <i>
                  <ShieldAlert size={18} />
                </i>
                Shortfall<strong>{money(pool.shortfall)}</strong>
              </section>
            </div>
            <p>
              Setting money aside keeps your bank and cash balances unchanged.
            </p>
            {pool.funds.map((f) => (
              <section className="row" key={f.id}>
                <div className="grow">
                  <b>
                    {f.name} · {money(f.allocated)}
                  </b>
                  {f.target && (
                    <AmountTrack value={f.allocated} limit={f.target} />
                  )}
                  {f.target && (
                    <p>
                      Goal {money(f.target)} · {money(f.remainingToTarget!)}{' '}
                      left
                    </p>
                  )}
                </div>
                <Action
                  user={user}
                  label="Move money"
                  build={(v) => ({
                    method: 'post',
                    url: 'funds/movements',
                    body: { ...v, currency: 'INR', fundId: f.id },
                  })}
                >
                  {(v) => (
                    <>
                      <b>{f.name}</b>
                      <Field
                        label="Action"
                        name="action"
                        choices={{
                          ALLOCATE: 'Set aside',
                          RELEASE: 'Release',
                          REALLOCATE: 'Move to another fund',
                        }}
                      />
                      {v.action === 'REALLOCATE' && (
                        <Field
                          name="destinationId"
                          label="Destination"
                          choices={pool.funds.filter((x) => x.id !== f.id)}
                        />
                      )}
                      <Field name="amount" label="Amount (₹)" type="money" />
                      <Field name="notes" label="Notes" optional />
                    </>
                  )}
                </Action>
              </section>
            ))}
            <details>
              <summary>Fund history</summary>
              <Read<Move[]> user={user} url="funds/movements">
                {(moves) =>
                  moves.map((m) => (
                    <p key={m.operationId + m.fundId}>
                      {m.effectiveDate} ·{' '}
                      {pool.funds.find((f) => f.id === m.fundId)?.name} ·{' '}
                      {m.type} {money(m.amount)} {m.notes}
                    </p>
                  ))
                }
              </Read>
            </details>
          </>
        )}
      </Read>
      <header>
        <h2>Monthly budgets</h2>
        <input
          aria-label="Budget month"
          type="month"
          value={month}
          onChange={(e) => set(e.target.value)}
        />
      </header>
      {month && (
        <>
          <Action
            user={user}
            label="Set budget"
            build={(v) => ({
              url: 'budgets/' + month + '/' + v.category,
              method: 'put',
              body: { amount: v.amount, currency: 'INR' },
            })}
          >
            <p>{month} · Includes spending in subcategories.</p>
            <Field
              name="category"
              label="Expense category"
              choices={data.categories.filter(
                (c) => c.active && c.kind === 'EXPENSE',
              )}
            />
            <Field name="amount" label="Monthly limit (₹)" type="money" />
          </Action>
          <Read<{ budgets: Budget[] }>
            user={user}
            url={'budgets?month=' + month}
          >
            {(r) =>
              r.budgets.length ? (
                r.budgets.map((b) => (
                  <section className="row" key={b.id}>
                    <div className="grow">
                      <b>{b.categoryName}</b>
                      <AmountTrack
                        value={b.spent}
                        limit={b.limit}
                        tone={b.alert}
                      />
                      <p>
                        {money(b.spent)} spent of {money(b.limit)}
                      </p>
                    </div>
                    <strong className={'badge ' + b.alert}>
                      {b.alert === 'AT_100_PERCENT'
                        ? 'Limit reached · ' + money(b.overBudget) + ' over'
                        : (b.alert === 'AT_80_PERCENT' ? '80% used · ' : '') +
                          money(b.remaining) +
                          ' left'}
                    </strong>
                  </section>
                ))
              ) : (
                <p>No budgets for this month.</p>
              )
            }
          </Read>
        </>
      )}
    </div>
  )
}
