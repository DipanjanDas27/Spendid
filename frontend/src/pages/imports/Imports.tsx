import { useFormContext } from 'react-hook-form'
import { Assistant } from '../../components/custom/Assistant'
import { useState } from 'react'
import {
  Action,
  Read,
  Field,
  Account,
  type Props,
  type Values,
} from '../../components/ui/FormControls'
import { money, today } from '../../lib/format'
type Batch = {
  id: string
  filename: string
  accountId: string
  rowCount: number
  flaggedCount: number
  status: string
}
type Data = {
  date: string | null
  amount: string | null
  description: string
  currency: string
  direction: string | null
  sourceId: string | null
  reference: string | null
}
type Row = {
  id: string
  sourceRow: number
  normalized: Data
  issues: string[]
  raw: { value: string }[]
  status: string
  transactionId: string | null
}
type Movement = {
  id: string
  signedAmount: string
  description: string
  date: string
}
type Review = {
  version: string
  evidence: {
    row: {
      sourceRow: number
      status: string
      data: Data
      issues: string[]
      accountId: string
    }
    ledger: Movement[]
    statements: {
      row: {
        id: string
        sourceRow: number
        data: Data
        transactionId: string | null
        accountId: string
      }
      reasons: string[]
    }[]
  }
  history: { action: string; reason: string }[]
}
type Report = {
  statementNet: string
  ledgerNet: string
  difference: string
  unresolvedRows: string[]
  undatedRows: string[]
  unmatchedLedger: Movement[]
}
function upload(v: Values, form: HTMLFormElement) {
  const file =
    form.querySelector<HTMLInputElement>('input[type=file]')!.files![0]
  const body = new FormData()
  const { accountId, headerRow, ...mapping } = v
  body.append('file', file)
  body.append(
    'mapping',
    new Blob(
      [
        JSON.stringify({
          ...Object.fromEntries(
            Object.entries(mapping).filter(([, value]) => value),
          ),
          headerRow: Number(headerRow),
        }),
      ],
      { type: 'application/json' },
    ),
  )
  return {
    url: 'imports?accountId=' + accountId,
    method: 'post' as const,
    body,
  }
}
export function Imports(props: Props) {
  const { user, data } = props
  const [id, set] = useState('')
  const [offset, page] = useState(0)
  const [row, select] = useState('')
  function batch(value: string) {
    set(value)
    page(0)
    select('')
  }
  return (
    <div className="feature">
      <header>
        <h1>Statements</h1>
        <Action
          user={user}
          label="Upload statement"
          submit="Upload for review"
          build={upload}
          done={batch}
        >
          <Account data={data} />
          <label>
            CSV or Excel · up to 1 MB
            <input type="file" required accept=".csv,.xlsx" />
          </label>
          <p>
            Enter the column names exactly as they appear in the file. Uploading
            leaves balances unchanged.
          </p>
          <Field
            name="headerRow"
            type="number"
            label="Header row"
            initial="1"
          />
          <Field name="sheet" label="Excel sheet (if multiple)" optional />
          <Field
            name="delimiter"
            label="CSV separator"
            initial="COMMA"
            choices={{ COMMA: 'Comma', SEMICOLON: 'Semicolon', TAB: 'Tab' }}
          />
          <Field
            name="dateFormat"
            label="Date order"
            choices={{
              ISO: 'Year / month / day (2025-01-31)',
              DAY_FIRST: 'Day / month / year',
              MONTH_FIRST: 'Month / day / year',
            }}
          />
          {[
            'date',
            'description',
            'debit',
            'credit',
            'sourceId',
            'reference',
            'currency',
          ].map((key, i) => (
            <Field
              key={key}
              name={key}
              optional={i >= 4}
              label={
                [
                  'Date',
                  'Description',
                  'Money out',
                  'Money in',
                  'Bank transaction ID (optional)',
                  'Reference (optional)',
                  'Currency (optional)',
                ][i]
              }
              hint={['Date', 'Description', 'Debit', 'Credit'][i]}
            />
          ))}
        </Action>
      </header>
      <Read<Batch[]> user={user} url="imports">
        {(list) => (
          <>
            <select
              value={id}
              aria-label="Statement"
              onChange={(e) => batch(e.target.value)}
            >
              <option value="">Choose a statement ({list.length})</option>
              {list.map((b) => (
                <option key={b.id} value={b.id}>
                  {b.filename} ·{' '}
                  {data.accounts.find((a) => a.id === b.accountId)?.name} ·{' '}
                  {b.status}
                </option>
              ))}
            </select>
            {id && (
              <Read<{
                batch: Batch
                records: Row[]
                hasMore: boolean
                headers: string[]
              }>
                user={user}
                url={'imports/' + id + '?limit=20&offset=' + offset}
              >
                {(d) => (
                  <>
                    <p>
                      {d.batch.rowCount} rows · {d.batch.flaggedCount} flagged
                    </p>
                    {d.records.map((r) => (
                      <section className="statement-row" key={r.id}>
                        <button
                          className="link"
                          aria-expanded={row === r.id}
                          onClick={() => select(row === r.id ? '' : r.id)}
                        >
                          #{r.sourceRow} ·{' '}
                          {r.normalized.description || 'Missing description'} ·{' '}
                          {r.normalized.amount && money(r.normalized.amount)}
                        </button>
                        <p className={'badge ' + r.status}>
                          {r.normalized.date} ·{' '}
                          {r.normalized.direction === 'CREDIT'
                            ? 'Money in'
                            : r.normalized.direction === 'DEBIT'
                              ? 'Money out'
                              : 'Check direction'}{' '}
                          · {r.status.replaceAll('_', ' ')}
                        </p>
                        {row === r.id && (
                          <>
                            <details>
                              <summary>Original row</summary>
                              {r.raw.map((cell, i) => (
                                <p key={i}>
                                  {d.headers[i]} · {cell.value}
                                </p>
                              ))}
                            </details>
                            <Read<Review>
                              user={user}
                              url={'imports/rows/' + r.id}
                            >
                              {(review) => (
                                <Decision
                                  key={review.version}
                                  {...props}
                                  id={r.id}
                                  review={review}
                                />
                              )}
                            </Read>
                          </>
                        )}
                      </section>
                    ))}
                    <footer>
                      {offset > 0 && (
                        <button onClick={() => page(offset - 20)}>
                          Previous
                        </button>
                      )}
                      {d.hasMore && (
                        <button onClick={() => page(offset + 20)}>Next</button>
                      )}
                    </footer>
                  </>
                )}
              </Read>
            )}
          </>
        )}
      </Read>
      <Compare {...props} />
    </div>
  )
}
function ImportAssistant({
  user,
  kind,
  description,
}: {
  user: string
  kind: string
  description: string
}) {
  const { setValue } = useFormContext<Values>()
  return (
    <Assistant
      user={user}
      task={{ kind, description }}
      apply={(id) => setValue('categoryId', id, { shouldDirty: true })}
    />
  )
}

function Decision({
  user,
  data,
  id,
  review,
}: { id: string; review: Review } & Props) {
  const { row, ledger, statements } = review.evidence
  const n = row.data
  const candidates = ledger.length + statements.length > 0
  const account = (id: string) => data.accounts.find((a) => a.id === id)?.name
  const choices: Values = { EDIT: 'Correct this row', IGNORE: 'Skip this row' }
  if (!row.issues.length) {
    choices.LINK = 'Link an existing transaction'
    choices.TRANSFER = 'Record a transfer'
    if (n.direction === 'DEBIT') choices.EXPENSE = 'Record an expense'
    else choices.INCOME = 'Record income'
  }
  return (
    <>
      <p>
        {account(row.accountId)} · {n.currency} {n.sourceId} {n.reference}
      </p>
      {row.issues.map((issue) => (
        <p role="alert" key={issue}>
          {issue.replaceAll('_', ' ')}
        </p>
      ))}
      {candidates && <h3>Possible matches</h3>}
      {ledger.map((m) => (
        <p key={m.id}>
          {m.date} · {m.description} · {money(m.signedAmount)}
        </p>
      ))}
      {statements.map((c) => (
        <p key={c.row.id}>
          {account(c.row.accountId)} · Row {c.row.sourceRow} · {c.row.data.date}{' '}
          · {c.row.data.description} · ₹{c.row.data.amount} ·{' '}
          {c.reasons.join(', ').replaceAll('_', ' ')} {c.row.transactionId}
        </p>
      ))}
      {review.history.map((h, i) => (
        <p key={i}>
          {h.action} · {h.reason}
        </p>
      ))}
      {row.status === 'PENDING_REVIEW' && (
        <Action
          user={user}
          label="Review row"
          submit="Confirm decision"
          build={(v) => {
            const {
              action,
              reason,
              transactionId,
              manual,
              otherAccountId,
              categoryId,
              ack,
              ...edit
            } = v
            return {
              method: 'post',
              url: 'imports/rows/' + id,
              body: {
                action,
                reason,
                version: review.version,
                reviewedMatches: ack === 'yes',
                transactionId:
                  action === 'LINK' ? transactionId || manual : undefined,
                otherAccountId:
                  action === 'TRANSFER' ? otherAccountId : undefined,
                categoryId: ['INCOME', 'EXPENSE'].includes(action)
                  ? categoryId || undefined
                  : undefined,
                correction:
                  action === 'EDIT' ? { ...edit, currency: 'INR' } : undefined,
              },
            }
          }}
        >
          {(v) => (
            <>
              <p>
                {n.date} · {n.description} · {n.direction} ₹{n.amount}
              </p>
              <Field
                label="What should happen?"
                name="action"
                choices={choices}
              />
              {v.action === 'EDIT' && (
                <>
                  <Field
                    name="date"
                    label="Date"
                    type="date"
                    initial={n.date ?? ''}
                  />
                  <Field
                    name="description"
                    label="Description"
                    initial={n.description}
                  />
                  <Field
                    name="amount"
                    type="money"
                    label="Amount (₹)"
                    initial={n.amount ?? ''}
                  />
                  <Field
                    name="direction"
                    label="Direction"
                    choices={{ DEBIT: 'Money out', CREDIT: 'Money in' }}
                    initial={n.direction ?? ''}
                  />
                  <Field
                    name="sourceId"
                    label="Bank transaction ID"
                    initial={n.sourceId ?? ''}
                    optional
                  />
                  <Field
                    name="reference"
                    label="Reference"
                    initial={n.reference ?? ''}
                    optional
                  />
                </>
              )}
              {v.action === 'LINK' && (
                <>
                  <Field
                    name="transactionId"
                    label="Nearby transaction"
                    choices={ledger.map((m) => ({
                      id: m.id,
                      name:
                        m.date +
                        ' · ' +
                        m.description +
                        ' · ' +
                        money(m.signedAmount),
                    }))}
                    optional
                  />
                  {!v.transactionId && (
                    <Field name="manual" label="Existing transaction ID" />
                  )}
                </>
              )}
              {v.action === 'TRANSFER' && (
                <Field
                  name="otherAccountId"
                  label="Other account"
                  choices={data.accounts.filter(
                    (a) => a.active && a.id !== row.accountId,
                  )}
                />
              )}
              {['INCOME', 'EXPENSE'].includes(v.action) && (
                <Field
                  name="categoryId"
                  label="Category"
                  optional
                  choices={data.categories.filter(
                    (c) => c.active && c.kind === v.action,
                  )}
                />
              )}
              {['INCOME', 'EXPENSE'].includes(v.action) &&
                n.description?.trim() && (
                  <ImportAssistant
                    user={user}
                    kind={v.action}
                    description={n.description}
                  />
                )}
              {candidates &&
                ['INCOME', 'EXPENSE', 'TRANSFER'].includes(v.action) && (
                  <Field
                    name="ack"
                    label="Have you checked the matches?"
                    choices={{ yes: 'Yes, this is a separate transaction' }}
                  />
                )}
              <Field name="reason" label="Why?" />
            </>
          )}
        </Action>
      )}
    </>
  )
}
function Unresolved({ ids, user }: { ids: string[]; user: string }) {
  const [count, set] = useState(10)
  return (
    <>
      {ids.slice(0, count).map((id) => (
        <Read<Review> key={id} user={user} url={'imports/rows/' + id}>
          {(v) => (
            <p>
              Row {v.evidence.row.sourceRow} · {v.evidence.row.data.description}{' '}
              · {v.evidence.row.data.date}
            </p>
          )}
        </Read>
      ))}
      {ids.length > count && (
        <button onClick={() => set(count + 10)}>Show more rows</button>
      )}
    </>
  )
}
function Compare({ user, data }: Props) {
  const [account, set] = useState('')
  const [from, start] = useState(today().slice(0, 8) + '01')
  const [to, end] = useState(today())
  return (
    <>
      <h2>Compare with your records</h2>
      <div className="filters">
        <select
          aria-label="Compare account"
          value={account}
          onChange={(e) => set(e.target.value)}
        >
          <option value="">Choose account</option>
          {data.accounts.map((a) => (
            <option key={a.id} value={a.id}>
              {a.name}
            </option>
          ))}
        </select>
        <label>
          From
          <input
            type="date"
            value={from}
            onChange={(e) => start(e.target.value)}
          />
        </label>
        <label>
          To
          <input type="date" value={to} onChange={(e) => end(e.target.value)} />
        </label>
      </div>
      {account && from && to && (
        <Read<Report>
          user={user}
          url={
            'imports/reconciliation?accountId=' +
            account +
            '&from=' +
            from +
            '&to=' +
            to
          }
        >
          {(r) => (
            <section>
              <p>
                Statement {money(r.statementNet)} · Recorded{' '}
                {money(r.ledgerNet)}
              </p>
              <b>Difference {money(r.difference)}</b>
              <p>
                {r.unresolvedRows.length} unresolved · {r.undatedRows.length}{' '}
                missing dates · {r.unmatchedLedger.length} unmatched
                transactions
              </p>
              <Unresolved
                ids={[...r.unresolvedRows, ...r.undatedRows]}
                user={user}
              />
              {r.unmatchedLedger.map((m) => (
                <p key={m.id}>
                  {m.date} · {m.description} · {money(m.signedAmount)} · {m.id}
                </p>
              ))}
            </section>
          )}
        </Read>
      )}
    </>
  )
}
