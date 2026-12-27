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
