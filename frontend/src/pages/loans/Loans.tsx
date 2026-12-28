import { ArrowDownLeft, ArrowUpRight } from 'lucide-react'
import { AmountTrack } from '../../components/ui/AmountTrack'
import { useState } from 'react'
import {
  Action,
  Account,
  Field,
  Read,
  type Props,
} from '../../components/ui/FormControls'
import { money } from '../../lib/format'
type Party = {
  partyId: string
  name: string
  receivable: string
  liability: string
}
type Loan = {
  id: string
  counterpartyName: string
  direction: string
  principal: string
  principalPaid: string
  outstandingPrincipal: string
  interestPaid: string
  issueDate: string
  overduePrincipal: string
  nextDueDate: string | null
  status: string
}
type Detail = {
  installments: {
    dueDate: string
    remaining: string
    principal: string
    status: string
  }[]
  repayments: {
    id: string
    repaymentDate: string
    principal: string
    interest: string
  }[]
}
export function Loans({ user, data }: Props) {
  const [count, setCount] = useState(1)
  return (
    <div className="feature">
      <Read<{ parties: Party[]; receivable: string; liability: string }>
        user={user}
        url="loans/summary"
      >
        {(r) => (
          <>
            <header>
              <h1>Loans</h1>
              <Action
                user={user}
                label="New loan"
                build={(v) => ({
                  method: 'post',
                  url: 'loans',
                  body: {
                    ...v,
                    partyId: v.partyId || undefined,
                    currency: 'INR',
                  },
                })}
              >
                {(v) => (
                  <>
                    <Field
                      name="direction"
                      label="Direction"
                      choices={{
                        LENT: 'I lent money',
                        BORROWED: 'I borrowed money',
                      }}
                    />
                    <Field
                      name="partyId"
                      label="Existing person"
                      choices={r.parties.map((p) => ({
                        id: p.partyId,
                        name: p.name,
                      }))}
                      optional
                    />
                    {!v.partyId && (
                      <Field name="counterpartyName" label="New person" />
                    )}
                    <Account data={data} />
                    <Field
                      name="principal"
                      label="Loan amount (₹)"
                      type="money"
                    />
                    <Field name="issueDate" label="Date" type="date" />
                  </>
                )}
              </Action>
            </header>
            <div className="stats">
              <section>
                <i>
                  <ArrowDownLeft size={18} />
                </i>
                Owed to you<strong>{money(r.receivable)}</strong>
              </section>
              <section>
                <i className="expenses">
                  <ArrowUpRight size={18} />
                </i>
                You owe<strong>{money(r.liability)}</strong>
              </section>
            </div>
            {r.parties.map((p) => (
              <p className="party" key={p.partyId}>
                {p.name} · Owes you {money(p.receivable)} · You owe{' '}
                {money(p.liability)}
              </p>
            ))}
          </>
        )}
      </Read>
      <Read<Loan[]> user={user} url="loans">
        {(loans) =>
          loans.length ? (
            loans.map((l) => {
              const url = 'loans/' + l.id
              return (
                <section key={l.id}>
                  <h2>
                    {l.counterpartyName} ·{' '}
                    {l.direction === 'LENT' ? 'You lent' : 'You borrowed'}{' '}
                    {money(l.principal)}
                  </h2>
                  <p>
                    {l.issueDate} · {money(l.outstandingPrincipal)} left ·{' '}
                    {money(l.interestPaid)} interest paid
                  </p>
                  <AmountTrack value={l.principalPaid} limit={l.principal} />
                  <p>
                    Overdue {money(l.overduePrincipal)}{' '}
                    {l.nextDueDate && ' · Next due ' + l.nextDueDate}
                  </p>
                  <Action
                    user={user}
                    label="Record repayment"
                    build={(v) => ({
                      method: 'post',
                      url: url + '/repayments',
                      body: { ...v, currency: 'INR' },
                    })}
                  >
                    <p>
                      {l.direction === 'LENT'
                        ? 'Money received from '
                        : 'Money paid to '}
                      {l.counterpartyName}
                    </p>
                    <Account data={data} />
                    <Field
                      name="repaymentDate"
                      label="Payment date"
                      type="date"
                    />
                    <Field
                      name="principal"
                      label="Toward loan (₹)"
                      type="money"
                      initial="0"
                    />
                    <Field
                      name="interest"
                      label="Interest (₹)"
                      type="money"
                      initial="0"
                    />
                  </Action>
                  <Read<Detail> user={user} url={url}>
                    {(d) => (
                      <>
                        {!d.installments.length && (
                          <Action
                            user={user}
                            label="Set due dates"
                            build={(v) => ({
                              method: 'post',
                              url: url + '/schedule',
                              body:
                                count === 1
                                  ? { dueDate: v.date0 }
                                  : {
                                      installments: Array.from(
                                        { length: count },
                                        (_, i) => ({
                                          dueDate: v['date' + i],
                                          principal: v['sum' + i],
                                        }),
                                      ),
                                    },
                            })}
                          >
                            <p>
                              Set the schedule once. Include the full original
                              amount of {money(l.principal)}.
                            </p>
                            {Array.from({ length: count }, (_, i) => (
                              <div className="pair" key={i}>
                                <Field
                                  name={'date' + i}
                                  type="date"
                                  label={'Due date ' + (i + 1)}
                                />
                                {count > 1 && (
                                  <Field
                                    name={'sum' + i}
                                    label="Amount (₹)"
                                    type="money"
                                  />
                                )}
                              </div>
                            ))}
                            <button
                              type="button"
                              className="link"
                              onClick={() => setCount(count + 1)}
                            >
                              Add installment
                            </button>
                            {count > 1 && (
                              <button
                                type="button"
                                className="link"
                                onClick={() => setCount(count - 1)}
                              >
                                Remove last
                              </button>
                            )}
                          </Action>
                        )}
                        {d.installments.map((x) => (
                          <p key={x.dueDate}>
                            {x.dueDate} · {money(x.remaining)} left of{' '}
                            {money(x.principal)} ·{' '}
                            {x.status.toLowerCase().replaceAll('_', ' ')}
                          </p>
                        ))}
                        {d.repayments.map((x) => (
                          <p key={x.id}>
                            {x.repaymentDate} · Repaid {money(x.principal)} +
                            interest {money(x.interest)}
                          </p>
                        ))}
                      </>
                    )}
                  </Read>
                </section>
              )
            })
          ) : (
            <p>No loans recorded.</p>
          )
        }
      </Read>
    </div>
  )
}
