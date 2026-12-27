import type { Entry, RecordItem, Resource } from '../types/workspace'
import type { Command } from './auth'
export type Editor =
  | { resource: Resource; item?: RecordItem }
  | {
      mode: 'New transaction' | 'Refund' | 'Correct' | 'Reverse'
      entry?: Entry
    }
export type Fields = {
  name: string
  kind: string
  type: string
  active: boolean
  parentId: string
  date: string
  amount: string
  account: string
  destination: string
  payee: string
  description: string
  reason: string
  splits: { amount: string; category: string }[]
}
export function command(editor: Editor, v: Fields): Command {
  if ('resource' in editor) {
    const { resource, item } = editor
    const base = { name: v.name.trim() }
    const extra = resource === 'payees' ? { type: v.type || null } : {}
    if (item)
      return {
        url: resource + '/' + item.id,
        method: 'put',
        body: { ...base, ...extra, active: v.active },
      }
    const body =
      resource === 'accounts'
        ? {
            ...base,
            kind: v.kind,
            openedOn: v.date,
            openingBalance: v.amount,
            currency: 'INR',
          }
        : resource === 'categories'
          ? { ...base, kind: v.kind, parentId: v.parentId || null }
          : { ...base, ...extra }
    return { url: resource, method: 'post', body }
  }
  const { entry, mode } = editor
  const correction = 'transactions/' + entry?.id + '/corrections'
  if (mode === 'Reverse')
    return {
      method: 'post',
      url: correction,
      body: { action: 'REVERSE', reason: v.reason },
    }
  if (mode === 'Correct' && entry?.kind === 'OPENING')
    return {
      url: correction,
      method: 'post',
      body: { action: 'REPLACE', reason: v.reason, openingBalance: v.amount },
    }
  const base = {
    amount: v.amount,
    effectiveDate: v.date,
    currency: 'INR',
    description: v.description,
  }
  const details = {
    ...base,
    accountId: v.account,
    splits: v.splits.map((s) => ({
      amount: v.splits.length === 1 ? v.amount : s.amount,
      categoryId: s.category || null,
    })),
  }
  const transfer = v.kind === 'TRANSFER',
    refund = v.kind === 'REFUND'
  const body = transfer
    ? {
        ...base,
        sourceAccountId: v.account,
        destinationAccountId: v.destination,
      }
    : refund
      ? {
          ...details,
          expenseId: mode === 'Refund' ? entry?.id : entry?.refundOf,
        }
      : { ...details, kind: v.kind, payeeId: v.payee || null }
  if (mode === 'Correct')
    return {
      method: 'post',
      url: correction,
      body: {
        action: 'REPLACE',
        reason: v.reason,
        [transfer ? 'transfer' : refund ? 'refund' : 'posting']: body,
      },
    }
  return {
    method: 'post',
    url: transfer ? 'transfers' : refund ? 'refunds' : 'transactions',
    body,
  }
}
