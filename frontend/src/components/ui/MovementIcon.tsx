import {
  ArrowDownLeft,
  ArrowUpRight,
  ArrowLeftRight,
  Landmark,
  HandCoins,
  Users,
  Undo2,
  Wallet,
  Receipt,
} from 'lucide-react'
const icons: Record<string, typeof Wallet> = {
  INCOME: ArrowDownLeft,
  EXPENSE: ArrowUpRight,
  REFUND: Undo2,
  TRANSFER: ArrowLeftRight,
  LOAN_ORIGINATION: Landmark,
  LOAN_REPAYMENT: HandCoins,
  EVENT_EXPENSE: Receipt,
  EVENT_SETTLEMENT: Users,
  OPENING: Wallet,
  REVERSAL: Undo2,
}
export function MovementIcon({ kind }: { kind: string }) {
  const Icon = icons[kind] ?? Wallet
  return (
    <i className={'movement ' + kind.toLowerCase()}>
      <Icon size={18} />
    </i>
  )
}
