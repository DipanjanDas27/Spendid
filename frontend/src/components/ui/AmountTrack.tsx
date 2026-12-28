// Decorative scale only. The adjacent labels retain the exact API amounts.
export function AmountTrack({
  value,
  limit,
  tone = 'normal',
}: {
  value: string
  limit: string
  tone?: string
}) {
  const max = BigInt(limit.replace('.', ''))
  if (max <= 0n) return null
  const used = BigInt(value.replace('.', ''))
  const bounded = used < 0n ? 0n : used > max ? max : used
  return (
    <div className={'amount-track ' + tone} aria-hidden="true">
      <div style={{ width: Number((bounded * 10000n) / max) / 100 + '%' }} />
    </div>
  )
}
