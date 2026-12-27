import { configureStore } from '@reduxjs/toolkit'
import { createApi, fakeBaseQuery } from '@reduxjs/toolkit/query/react'
import { request, type Command } from './identity/auth'
import axios from 'axios'

export type Resource = 'accounts' | 'categories' | 'payees'
export type RecordItem = {
  id: string
  name: string
  active: boolean
  kind?: string
  type?: string | null
  parentId?: string | null
}
export type Account = RecordItem & {
  balance: string
  openedOn: string
  kind: 'BANK' | 'CASH'
}
export type Workspace = {
  accounts: Account[]
  totalBalance: string
  categories: RecordItem[]
  payees: RecordItem[]
}
export type Entry = {
  id: string
  kind: string
  effectiveDate: string
  description: string
  amount: string
  payeeId: string | null
  refundOf: string | null
  reversedBy: string | null
  lines: {
    ledgerKind: string
    accountId: string | null
    categoryId: string | null
    debit: string
    credit: string
  }[]
}
type Period = {
  flow: { income: string; expenses: string; netCashFlow: string }
}
type Report = {
  selected: Period
  previous: Period
  currentBalances: Record<string, string>
}
export function message(e: unknown) {
  if (axios.isAxiosError(e))
    return (
      e.response?.data?.detail ??
      (e.response
        ? 'Check the details and try again.'
        : 'Connection interrupted. Retry with the same details.')
    )
  return 'Could not reach your account. Please retry.'
}
async function load<T>(work: () => Promise<T>) {
  try {
    return { data: await work() }
  } catch (e) {
    return { error: String(message(e)) }
  }
}
export const api = createApi({
  baseQuery: fakeBaseQuery<string>(),
  tagTypes: ['Money'],
  endpoints: (b) => ({
    workspace: b.query<Workspace, string>({
      providesTags: ['Money'],
      queryFn: (user) =>
        load(async () => {
          const [overview, categories, payees] = await Promise.all([
            request<Pick<Workspace, 'accounts' | 'totalBalance'>>(
              user,
              'accounts',
            ),
            request<RecordItem[]>(user, 'categories'),
            request<RecordItem[]>(user, 'payees'),
          ])
          return { ...overview, categories, payees }
        }),
    }),
    read: b.query<unknown, { user: string; url: string }>({
      providesTags: ['Money'],
      keepUnusedDataFor: 0,
      queryFn: ({ user, url }) => load(() => request<unknown>(user, url)),
    }),
    history: b.query<
      { items: Entry[]; hasMore: boolean },
      { user: string; params: string }
    >({
      providesTags: ['Money'],
      queryFn: ({ user, params }) =>
        load(() =>
          request<{ items: Entry[]; hasMore: boolean }>(
            user,
            'transactions?' + params,
          ),
        ),
    }),
    report: b.query<Report, { user: string; date: string }>({
      providesTags: ['Money'],
      queryFn: ({ user, date }) =>
        load(() => request<Report>(user, 'reports?period=MONTH&date=' + date)),
    }),
    save: b.mutation<{ id: string }, Command & { user: string; key: string }>({
      invalidatesTags: (result) => (result ? ['Money'] : []),
      queryFn: (args) =>
        load(() => request<{ id: string }>(args.user, args.url, args)),
    }),
  }),
})
export const store = configureStore({
  reducer: { [api.reducerPath]: api.reducer },
  middleware: (g) => g().concat(api.middleware),
  devTools: false,
})
export function today() {
  return new Date().toLocaleDateString('sv-SE', { timeZone: 'Asia/Kolkata' })
}
export function money(value: string) {
  const [whole, paise] = value.split('.')
  return (
    '₹' +
    BigInt(whole)
      .toLocaleString('en-IN')
      .replace(/^0$/, whole === '-0' ? '-0' : '0') +
    '.' +
    paise
  )
}
