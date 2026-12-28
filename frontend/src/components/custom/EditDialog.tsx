import { Assistant } from './Assistant'
import { useEffect, useRef } from 'react'
import { useForm, useFieldArray, useWatch } from 'react-hook-form'
import { X, Trash2 } from 'lucide-react'
import { api } from '../../services/api'
import { today } from '../../lib/format'
import { type Workspace, type RecordItem } from '../../types/workspace'
import { command, type Fields, type Editor } from '../../services/commands'

const names = { accounts: 'account', categories: 'category', payees: 'payee' }
const decimal = '[0-9]{1,15}([.][0-9]{1,2})?'
export function EditDialog({
  editor,
  user,
  data,
  close,
}: {
  editor: Editor
  user: string
  data: Workspace
  close: () => void
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    return () => el.close()
  }, [])
  const resource = 'resource' in editor ? editor.resource : null
  const item = 'resource' in editor ? editor.item : undefined
  const entry = 'entry' in editor ? editor.entry : undefined
  const mode = 'mode' in editor ? editor.mode : null
  const title = resource ? (item ? 'Edit ' : 'Add ') + names[resource] : mode
  const lines = entry?.lines ?? []
  const splits = lines
    .filter((l) => l.ledgerKind.startsWith('GENERAL_'))
    .map((l) => ({
      category: l.categoryId ?? '',
      amount: l.debit === '0.00' ? l.credit : l.debit,
    }))
  const {
    register,
    setValue,
    control,
    handleSubmit,
    formState: { isSubmitting },
  } = useForm<Fields>({
    defaultValues: {
      name: item?.name,
      type: item?.type ?? '',
      active: item?.active ?? true,
      kind:
        resource === 'accounts'
          ? 'BANK'
          : mode === 'Refund'
            ? 'REFUND'
            : (entry?.kind ?? 'EXPENSE'),
      date: mode === 'Refund' ? today() : (entry?.effectiveDate ?? today()),
      amount: entry?.amount ?? (resource === 'accounts' ? '0.00' : ''),
      account:
        lines.find(
          (l) =>
            l.accountId && (entry?.kind !== 'TRANSFER' || l.credit !== '0.00'),
        )?.accountId ?? data.accounts.find((a) => a.active)?.id,
      destination:
        lines.find((l) => l.accountId && l.debit !== '0.00')?.accountId ?? '',
      payee: entry?.payeeId ?? '',
      description:
        mode === 'Refund'
          ? 'Refund · ' + entry?.description
          : (entry?.description ?? ''),
      splits: splits.length ? splits : [{ category: '', amount: '' }],
    },
  })
  const description = useWatch({ control, name: 'description' })
  const kind = useWatch({ control, name: 'kind' })
  const { fields, append, remove } = useFieldArray({ control, name: 'splits' })
  const [save, state] = api.useSaveMutation()
  const retry = useRef({ body: '', key: '' })
  const submit = async (values: Fields) => {
    const payload = command(editor, values)
    const body = JSON.stringify(payload)
    if (retry.current.body !== body)
      retry.current = { body, key: crypto.randomUUID() }
    const result = await save({ ...payload, user, key: retry.current.key })
    if (result.data) close()
  }
  const options = (list: RecordItem[]) =>
    list
      .filter((a) => a.active)
      .map((a) => (
        <option key={a.id} value={a.id}>
          {a.name}
        </option>
      ))
  const categories = data.categories.filter(
    (c) => c.kind === (kind === 'REFUND' ? 'EXPENSE' : kind),
  )
  const date = (
    <label>
      Date
      <input type="date" max={today()} required {...register('date')} />
    </label>
  )
  const amount = (
    <label>
      {resource ? 'Opening balance' : 'Total amount'} (₹)
      <input
        inputMode="decimal"
        pattern={decimal}
        required
        {...register('amount')}
      />
    </label>
  )
  return (
    <dialog
      ref={dialog}
      onCancel={(e) => {
        e.preventDefault()
        if (!isSubmitting) close()
      }}
      aria-label={title ?? ''}
    >
      <form onSubmit={(event) => handleSubmit(submit)(event)}>
        <header>
          <h2>{title}</h2>
          <button
            type="button"
            className="icon"
            aria-label="Close"
            disabled={isSubmitting}
            onClick={close}
          >
            <X />
          </button>
        </header>
        {resource ? (
          <>
            <label>
              Name
              <input required maxLength={150} {...register('name')} />
            </label>
            {resource === 'payees' ? (
              <label>
                Type (optional)
                <input maxLength={30} {...register('type')} />
              </label>
            ) : (
              !item && (
                <label>
                  Type
                  <select {...register('kind')}>
                    {resource === 'accounts' ? (
                      <>
                        <option value="BANK">Bank</option>
                        <option value="CASH">Cash</option>
                      </>
                    ) : (
                      <>
                        <option value="EXPENSE">Expense</option>
                        <option value="INCOME">Income</option>
                      </>
                    )}
                  </select>
                </label>
              )
            )}
            {item ? (
              <label className="check">
                <input type="checkbox" {...register('active')} />
                Active · uncheck to archive
              </label>
            ) : resource === 'accounts' ? (
              <>
                {date}
                {amount}
              </>
            ) : (
              resource === 'categories' && (
                <label>
                  Parent category
                  <select {...register('parentId')}>
                    <option value="">None</option>
                    {options(categories)}
                  </select>
                </label>
              )
            )}
          </>
        ) : (
          <>
            {mode === 'Reverse' ? (
              <p>
                Undo “{entry?.description}” for ₹{entry?.amount}? The original
                will stay in your history.
              </p>
            ) : kind === 'OPENING' ? (
              amount
            ) : (
              <>
                {mode === 'New transaction' && (
                  <label>
                    Type
                    <select {...register('kind')}>
                      <option value="EXPENSE">Expense</option>
                      <option value="INCOME">Income</option>
                      <option value="TRANSFER">
                        Transfer / ATM withdrawal
                      </option>
                    </select>
                  </label>
                )}
                <label>
                  Description
                  <input {...register('description')} />
                </label>
                <div className="pair">
                  {amount}
                  {date}
                </div>
                <label>
                  {kind === 'TRANSFER' ? 'From account' : 'Account'}
                  <select required {...register('account')}>
                    <option value="">Choose account</option>
                    {options(data.accounts)}
                  </select>
                </label>
                {kind === 'TRANSFER' ? (
                  <label>
                    To account
                    <select required {...register('destination')}>
                      <option value="">Choose account</option>
                      {options(data.accounts)}
                    </select>
                  </label>
                ) : (
                  <>
                    {kind !== 'REFUND' && (
                      <label>
                        Payee
                        <select {...register('payee')}>
                          <option value="">None</option>
                          {options(data.payees)}
                        </select>
                      </label>
                    )}
                    {fields.length === 1 &&
                      (kind === 'EXPENSE' || kind === 'INCOME') &&
                      description?.trim() && (
                        <Assistant
                          user={user}
                          task={{ kind, description }}
                          apply={(id) =>
                            setValue('splits.0.category', id, {
                              shouldDirty: true,
                            })
                          }
                        />
                      )}
                    {fields.map((f, i) => (
                      <div key={f.id} className="pair">
                        <label>
                          Category
                          <select {...register(`splits.${i}.category`)}>
                            <option value="">Uncategorized</option>
                            {options(categories)}
                          </select>
                        </label>
                        {fields.length > 1 && (
                          <>
                            <label>
                              Split (₹)
                              <input
                                required
                                inputMode="decimal"
                                pattern={decimal}
                                {...register(`splits.${i}.amount`)}
                              />
                            </label>
                            <button
                              type="button"
                              className="icon"
                              aria-label="Remove split"
                              onClick={() => remove(i)}
                            >
                              <Trash2 size={16} />
                            </button>
                          </>
                        )}
                      </div>
                    ))}
                    <button
                      className="link"
                      type="button"
                      onClick={() => append({ amount: '', category: '' })}
                    >
                      + Split across categories
                    </button>
                  </>
                )}
              </>
            )}
            {(mode === 'Reverse' || mode === 'Correct') && (
              <label>
                Reason
                <input required {...register('reason')} />
              </label>
            )}
          </>
        )}
        {state.error && <p role="alert">{String(state.error)}</p>}
        <button disabled={isSubmitting}>
          {isSubmitting
            ? 'Saving…'
            : mode === 'Reverse'
              ? 'Confirm reversal'
              : 'Save'}
        </button>
      </form>
    </dialog>
  )
}
