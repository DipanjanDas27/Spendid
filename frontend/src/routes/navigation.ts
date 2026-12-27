import { lazy } from 'react'
import {
  CalendarDays,
  HandCoins,
  PiggyBank,
  FileSpreadsheet,
  Wallet,
  ArrowLeftRight,
  Tags,
  Users,
} from 'lucide-react'
const Events = lazy(() =>
  import('../pages/events/Events').then((m) => ({ default: m.Events })),
)
const Loans = lazy(() =>
  import('../pages/loans/Loans').then((m) => ({ default: m.Loans })),
)
const Planning = lazy(() =>
  import('../pages/planning/Planning').then((m) => ({ default: m.Planning })),
)
const Imports = lazy(() =>
  import('../pages/imports/Imports').then((m) => ({ default: m.Imports })),
)
export const features = [
  ['events', 'Shared events', CalendarDays, Events],
  ['loans', 'Loans', HandCoins, Loans],
  ['planning', 'Funds & budgets', PiggyBank, Planning],
  ['imports', 'Statements', FileSpreadsheet, Imports],
] as const
export const pages = {
  accounts: ['Accounts', Wallet, 'Add account'],
  transactions: ['Transactions', ArrowLeftRight, 'New transaction'],
  categories: ['Categories', Tags, 'Add category'],
  payees: ['Payees', Users, 'Add payee'],
} as const
