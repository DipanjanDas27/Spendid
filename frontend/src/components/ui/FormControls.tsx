import { useEffect, useRef, useState, type ReactNode } from 'react'
import {
  useForm,
  useWatch,
  FormProvider,
  useFormContext,
} from 'react-hook-form'
import { X } from 'lucide-react'
import { api, message } from '../../services/api'
import { today } from '../../lib/format'
import { type Workspace } from '../../types/workspace'
import { request, type Command } from '../../services/auth'
import { useDispatch } from 'react-redux'

export type Props = { user: string; data: Workspace }
export type Values = Record<string, string>
type Option = { id: string; name: string }
export function Read<T>({
  user,
  url,
  children,
}: {
  user: string
  url: string
  children: (value: T) => ReactNode
}) {
  const q = api.useReadQuery({ user, url })
  if (q.error)
    return <button onClick={q.refetch}>Couldn’t load data · Retry</button>
  if (!q.currentData) return <p>Loading…</p>
  return children(q.currentData as T)
}
export function Field({
  name,
  label,
  choices,
  optional = false,
  initial,
  type = 'text',
  hint,
}: {
  name: string
  label: string
  choices?: Option[] | Record<string, string>
  optional?: boolean
  initial?: string
  type?: string
  hint?: string
}) {
  const { register } = useFormContext<Values>()
  const props = {
    ...register(name),
    required: !optional,
    defaultValue: initial ?? (type === 'date' ? today() : undefined),
  }
  const options = Array.isArray(choices)
    ? choices
    : Object.entries(choices ?? {}).map(([id, name]) => ({ id, name }))
  return (
    <label>
      {label}
      {choices ? (
        <select {...props}>
          <option value="">{optional ? 'None' : 'Choose…'}</option>
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
      ) : (
        <input
          {...props}
          type={type === 'money' ? 'text' : type}
          placeholder={hint}
          inputMode={type === 'money' ? 'decimal' : undefined}
          pattern={type === 'money' ? '[0-9]{1,15}([.][0-9]{1,2})?' : undefined}
        />
      )}
    </label>
  )
}
export function Account({
  data,
  label = 'Account',
  name = 'accountId',
}: {
  data: Workspace
  label?: string
  name?: string
}) {
  return (
    <Field
      name={name}
      label={label}
      choices={data.accounts.filter((a) => a.active)}
    />
  )
}
export function Action({
  user,
  label,
  build,
  children,
  done,
  submit = 'Save',
}: {
  user: string
  label: string
  build: (v: Values, form: HTMLFormElement) => Command
  children: ReactNode | ((v: Values) => ReactNode)
  done?: (id: string) => void
  submit?: string
}) {
  const [open, set] = useState(false)
  return (
    <>
      <button onClick={() => set(true)}>{label}</button>
      {open && (
        <Panel
          {...{ user, label, build, children, done, submit }}
          close={() => set(false)}
        />
      )}
    </>
  )
}
function Panel({
  user,
  label,
  build,
  children,
  done,
  submit,
  close,
}: React.ComponentProps<typeof Action> & { close: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  const retry = useRef({ signature: '', key: '', file: null as File | null })
  const form = useForm<Values>({ shouldUnregister: true })
  const fields = useWatch({ control: form.control }) as Values
  const dispatch = useDispatch()
  const [error, fail] = useState('')
  const busy = form.formState.isSubmitting
  useEffect(() => {
    const d = ref.current!
    d.showModal()
    return () => d.close()
  }, [])
  async function save(v: Values) {
    const node = ref.current!.querySelector('form')!
    try {
      const cmd = build(v, node)
      const file =
        node.querySelector<HTMLInputElement>('input[type=file]')?.files?.[0] ??
        null
      const signature = JSON.stringify([cmd, v])
      if (retry.current.signature !== signature || file !== retry.current.file)
        retry.current = { signature, file, key: crypto.randomUUID() }
      const result = await request<{ id: string }>(user, cmd.url, {
        ...cmd,
        key: retry.current.key,
      })
      dispatch(api.util.invalidateTags(['Money']))
      close()
      done?.(result.id)
    } catch (e) {
      fail(String(message(e)))
    }
  }
  return (
    <dialog
      ref={ref}
      aria-label={label}
      onCancel={(e) => {
        e.preventDefault()
        if (!busy) close()
      }}
    >
      <FormProvider {...form}>
        <form onSubmit={(e) => form.handleSubmit(save)(e)}>
          <header>
            <h2>{label}</h2>
            <button
              disabled={busy}
              className="icon"
              aria-label="Close"
              type="button"
              onClick={close}
            >
              <X />
            </button>
          </header>
          {typeof children === 'function' ? children(fields) : children}
          {error && <p role="alert">{error}</p>}
          <button disabled={busy}>{busy ? 'Saving…' : submit}</button>
        </form>
      </FormProvider>
    </dialog>
  )
}
