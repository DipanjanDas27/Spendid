import { expect, it } from 'vitest'
import { command, type Fields } from './commands'
import type { Entry } from '../types/workspace'
const values: Fields = {
  name: 'Cafe',
  kind: 'EXPENSE',
  type: '',
  active: true,
  parentId: '',
  date: '2025-03-12',
  amount: '10.01',
  account: 'bank',
  destination: 'cash',
  payee: 'cafe',
  description: 'Meal',
  reason: 'Wrong amount',
  splits: [
    { category: 'food', amount: '8.00' },
    { category: 'tip', amount: '2.01' },
  ],
}
const entry: Entry = {
  id: 'original',
  kind: 'EXPENSE',
  effectiveDate: values.date,
  amount: '10.01',
  description: 'Meal',
  lines: [],
  reversedBy: null,
  payeeId: null,
  refundOf: null,
}
it('keeps split amounts exact for a replacement', () => {
  expect(command({ mode: 'Correct', entry }, values)).toMatchObject({
    url: 'transactions/original/corrections',
    body: {
      action: 'REPLACE',
      reason: 'Wrong amount',
      posting: {
        amount: '10.01',
        splits: [
          { categoryId: 'food', amount: '8.00' },
          { categoryId: 'tip', amount: '2.01' },
        ],
      },
    },
  })
})
it('sends an ATM withdrawal as one transfer', () => {
  const result = command(
    { mode: 'New transaction' },
    { ...values, kind: 'TRANSFER' },
  )
  expect(result.url).toBe('transfers')
  expect(result.body).toMatchObject({
    sourceAccountId: 'bank',
    destinationAccountId: 'cash',
  })
  expect(result.body).not.toHaveProperty('splits')
})
it('links a partial refund to its expense and updates a single split', () => {
  expect(
    command(
      { mode: 'Refund', entry },
      { ...values, kind: 'REFUND', amount: '3.01', splits: [values.splits[0]] },
    ),
  ).toMatchObject({
    url: 'refunds',
    body: { expenseId: 'original', splits: [{ amount: '3.01' }] },
  })
})
