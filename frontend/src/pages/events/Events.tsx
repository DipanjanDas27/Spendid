import { AmountTrack } from '../../components/ui/AmountTrack'
import { useState } from 'react'
import {
  Action,
  Account,
  Field,
  Read,
  type Props,
  type Values,
} from '../../components/ui/FormControls'
import { request } from '../../services/auth'
import { money } from '../../lib/format'
import { message } from '../../services/api'
type Person = { id: string; name: string; type: string }
type Event = { id: string; name: string; participants: Person[] }
type Balances = {
  totalExpenses: string
  participants: {
    name: string
    participantId: string
    paid: string
    share: string
    netBalance: string
  }[]
  debts: { debtorId: string; creditorId: string; amount: string }[]
}
type Summary = {
  totals: { owed: string; outstanding: string; settled: string }
  expenses: {
    expenseId: string
    description: string
    creditorId: string
    totals: { outstanding: string }
    obligations: { debtorId: string; totals: { outstanding: string } }[]
  }[]
}
type RecordBase = {
  id: string
  payerId: string
  effectiveDate: string
  reversedBy: string | null
}
type Expense = RecordBase & {
  description: string
  split: {
    amount: string
    allocations: { participantId: string; amount: string }[]
  }
}
type Payment = RecordBase & {
  payeeId: string
  amount: string
  allocations: { expenseId: string; amount: string }[]
}
export function Events(props: Props) {
  const { user } = props
  const [id, set] = useState('')
  return (
    <div className="feature">
      <header>
        <h1>Shared events</h1>
        <Action
          user={user}
          label="New event"
          done={set}
          build={(v) => ({ method: 'post', url: 'events', body: v })}
        >
          <Field name="name" label="Event name" />
          <Field name="ownerName" label="Your name" initial="Me" />
          <Field name="eventDate" label="Event date" type="date" />
        </Action>
      </header>
      <Read<Event[]> user={user} url="events">
        {(events) => {
          const event = id ? events.find((e) => e.id === id) : events[0]
          return events.length ? (
            <>
              <select
                aria-label="Event"
                value={event?.id ?? ''}
                onChange={(e) => set(e.target.value)}
              >
                {events.map((e) => (
                  <option key={e.id} value={e.id}>
                    {e.name}
                  </option>
                ))}
              </select>
              {event && <Group {...props} key={event.id} event={event} />}
            </>
          ) : (
            <p>Create an event to share a bill.</p>
          )
        }}
      </Read>
    </div>
  )
}
function Group({ user, data, event }: Props & { event: Event }) {
  const people = event.participants
  const owner = people.find((p) => p.type === 'OWNER')!.id
  const name = (id: string) => people.find((p) => p.id === id)?.name
  const url = 'events/' + event.id
  const expenses = url + '/expenses',
    payments = url + '/settlements'
  const reverse = (path: string) => (
    <Action
      user={user}
      label="Reverse"
      submit="Confirm reversal"
      build={(v) => ({ url: path + '/reversals', method: 'post', body: v })}
    >
      <p>
        Undo this record and its effect on your balance. Reverse related
        payments before undoing a bill.
      </p>
      <Field name="reason" label="Reason" />
    </Action>
  )
  function split(v: Values) {
    const shares = people.flatMap((p, i) =>
      v['include' + i] === 'no'
        ? []
        : [
            {
              participantId: p.id,
              value: v.method === 'EQUAL' ? undefined : v['share' + i],
            },
          ],
    )
    return {
      payerId: v.payerId,
      accountId: v.payerId === owner ? v.accountId : undefined,
      categoryId: v.categoryId || undefined,
      effectiveDate: v.date,
      description: v.description,
      split: { shares, currency: 'INR', method: v.method, amount: v.amount },
    }
  }
  return (
    <>
      <div className="actions">
        <Action
          user={user}
          label="Add person"
          build={(v) => ({
            url: url + '/participants',
            method: 'post',
            body: v,
          })}
        >
          <Field name="name" label="Name" />
        </Action>
        <Action
          user={user}
          label="Add bill"
          build={(v) => ({ url: expenses, method: 'post', body: split(v) })}
        >
          {(v) => (
            <>
              <Field name="description" label="What was it for?" />
              <Field name="amount" type="money" label="Bill total (₹)" />
              <Field name="date" label="Date" type="date" />
              <Field name="payerId" label="Who paid?" choices={people} />
              {v.payerId === owner && <Account data={data} />}
              <Field
                name="method"
                label="Split by"
                choices={{
                  EQUAL: 'Equal shares',
                  CUSTOM: 'Exact amounts',
                  PERCENTAGE: 'Percentage',
                }}
              />
              {people.map((p, i) => (
                <div className="pair" key={p.id}>
                  <Field
                    name={'include' + i}
                    label={p.name}
                    initial="yes"
                    choices={{ yes: 'Included', no: 'Excluded' }}
                  />
                  {v['include' + i] !== 'no' &&
                    v.method &&
                    v.method !== 'EQUAL' && (
                      <Field
                        name={'share' + i}
                        label={
                          v.method === 'CUSTOM' ? 'Share (₹)' : 'Share (%)'
                        }
                        type={v.method === 'CUSTOM' ? 'money' : 'text'}
                      />
                    )}
                </div>
              ))}
              {v.amount && v.method && (
                <Preview
                  key={JSON.stringify(split(v).split)}
                  user={user}
                  path={url + '/split-preview'}
                  body={split(v).split}
                  people={people}
                />
              )}
              {v.include0 !== 'no' && (
                <Field
                  name="categoryId"
                  label="Your expense category"
                  optional
                  choices={data.categories.filter(
                    (c) => c.active && c.kind === 'EXPENSE',
                  )}
                />
              )}
            </>
          )}
        </Action>
      </div>
      <Read<Balances> user={user} url={url + '/balances'}>
        {(b) => (
          <section>
            <h2>Total bills · {money(b.totalExpenses)}</h2>
            {b.participants.map((p) => (
              <p key={p.participantId}>
                {p.name} · Paid {money(p.paid)} · Share {money(p.share)}
              </p>
            ))}
            {b.debts.map((d) => (
              <h3 key={d.debtorId + d.creditorId}>
                {name(d.debtorId)} owes {name(d.creditorId)} {money(d.amount)}
              </h3>
            ))}
          </section>
        )}
      </Read>
      <Read<Summary> user={user} url={payments + '/summary'}>
        {(s) => (
          <>
            <section>
              <h2>Still owed · {money(s.totals.outstanding)}</h2>
              <AmountTrack value={s.totals.settled} limit={s.totals.owed} />
              <p>Already paid back {money(s.totals.settled)}</p>
              {s.expenses.map((b) => (
                <p key={b.expenseId}>
                  {b.description} · {money(b.totals.outstanding)} left
                </p>
              ))}
              <Action
                user={user}
                label="Record payment"
                build={(v) => ({
                  method: 'post',
                  url: payments,
                  body: {
                    payerId: v.payerId,
                    payeeId: v.payeeId,
                    accountId: v.accountId,
                    effectiveDate: v.date,
                    amount: v.amount,
                    currency: 'INR',
                    allocations: s.expenses.flatMap((b, i) =>
                      v['bill' + i]
                        ? [{ expenseId: b.expenseId, amount: v['bill' + i] }]
                        : [],
                    ),
                  },
                })}
              >
                {(v) => (
                  <>
                    <Field name="payerId" label="Who paid?" choices={people} />
                    <Field
                      name="payeeId"
                      label="Who received it?"
                      choices={people.filter((p) => p.id !== v.payerId)}
                    />
                    {[v.payerId, v.payeeId].includes(owner) && (
                      <Account data={data} />
                    )}
                    <Field name="date" type="date" label="Date" />
                    <Field name="amount" label="Total paid (₹)" type="money" />
                    <p>Enter how much went toward each bill.</p>
                    {s.expenses.map((b, i) => {
                      const due = b.obligations.find(
                        (o) => o.debtorId === v.payerId,
                      )?.totals.outstanding
                      return b.creditorId === v.payeeId &&
                        due &&
                        due !== '0.00' ? (
                        <Field
                          key={b.expenseId}
                          name={'bill' + i}
                          label={b.description + ' · ' + money(due) + ' left'}
                          type="money"
                          optional
                        />
                      ) : null
                    })}
                  </>
                )}
              </Action>
            </section>
            <Read<Payment[]> user={user} url={payments}>
              {(rows) =>
                rows.map((r) => (
                  <section key={r.id}>
                    {r.effectiveDate} · {name(r.payerId)} → {name(r.payeeId)} ·{' '}
                    {money(r.amount)}
                    {r.allocations.map((a) => (
                      <p key={a.expenseId}>
                        {s.expenses.find((b) => b.expenseId === a.expenseId)
                          ?.description ?? 'Previous bill'}{' '}
                        · {money(a.amount)}
                      </p>
                    ))}
                    {r.reversedBy ? 'Reversed' : reverse(payments + '/' + r.id)}
                  </section>
                ))
              }
            </Read>
          </>
        )}
      </Read>
      <Read<Expense[]> user={user} url={expenses}>
        {(rows) =>
          rows.map((r) => (
            <section key={r.id}>
              <b>
                {r.description} · {money(r.split.amount)}
              </b>
              <p>
                {name(r.payerId)} paid on {r.effectiveDate}
              </p>
              {r.split.allocations.map((a) => (
                <p key={a.participantId}>
                  {name(a.participantId)} · {money(a.amount)}
                </p>
              ))}
              {r.reversedBy ? 'Reversed' : reverse(expenses + '/' + r.id)}
            </section>
          ))
        }
      </Read>
    </>
  )
}

function Preview({
  user,
  path,
  body,
  people,
}: {
  user: string
  path: string
  body: object
  people: Person[]
}) {
  const [result, set] = useState<Expense['split']>()
  const [error, fail] = useState('')
  async function preview() {
    try {
      set(
        await request<Expense['split']>(user, path, {
          url: path,
          method: 'post',
          body,
          key: crypto.randomUUID(),
        }),
      )
      fail('')
    } catch (e) {
      fail(String(message(e)))
    }
  }
  return (
    <>
      <button type="button" onClick={preview} className="link">
        Preview shares
      </button>
      {error && <p role="alert">{error}</p>}
      {result?.allocations.map((a) => (
        <p key={a.participantId}>
          {people.find((p) => p.id === a.participantId)?.name} ·{' '}
          {money(a.amount)}
        </p>
      ))}
    </>
  )
}
