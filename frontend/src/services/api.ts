import type { Entry, Workspace, RecordItem } from '../types/workspace'
import { createApi, fakeBaseQuery } from '@reduxjs/toolkit/query/react'
import { request, type Command } from './auth'
import axios from 'axios'

export type Interval = 'DAY' | 'MONTH' | 'YEAR'
export type Period = {
  from: string
  to: string
  categories: {
    kind: 'INCOME' | 'EXPENSE'
    id: string | null
    name: string | null
    amount: string
  }[]
  flow: Record<
    | 'income'
    | 'expenses'
    | 'netCashFlow'
    | 'inflow'
    | 'outflow'
    | 'refunds'
    | 'transfersIn'
    | 'transfersOut'
    | 'eventPayments'
    | 'eventExpenseShare'
    | 'eventContributions'
    | 'eventCollections'
    | 'loanPrincipalIn'
    | 'loanPrincipalOut'
    | 'interestReceived'
    | 'interestPaid',
    string
  >
}
export type Report = {
  selected: Period
  previous: Period
  currentBalances: Record<string, string>
  currentAllocated: string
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
    report: b.query<Report, { user: string; date: string; period?: Interval }>({
      providesTags: ['Money'],
      queryFn: ({ user, date, period = 'MONTH' }) =>
        load(() =>
          request<Report>(user, 'reports?period=' + period + '&date=' + date),
        ),
    }),
    save: b.mutation<{ id: string }, Command & { user: string; key: string }>({
      invalidatesTags: (result) => (result ? ['Money'] : []),
      queryFn: (args) =>
        load(() => request<{ id: string }>(args.user, args.url, args)),
    }),
  }),
})
