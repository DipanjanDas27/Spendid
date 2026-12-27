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
