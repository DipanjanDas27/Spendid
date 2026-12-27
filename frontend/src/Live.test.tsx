// @vitest-environment jsdom
/// <reference types="node" />
import { expect, it, vi } from 'vitest'
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import { Provider } from 'react-redux'
import { MemoryRouter } from 'react-router-dom'
import { store } from './store'
import App from './App'
vi.mock('axios', async (importOriginal) => {
  const { default: axios } = await importOriginal<typeof import('axios')>()
  const cookies = new Map(
    (process.env.SPENDID_TEST_SESSION ?? '')
      .split('; ')
      .map((s) => [s.split('=')[0], s]),
  )
  axios.defaults.adapter = async (config) => {
    const headers = new Headers({
      Cookie: Array.from(cookies.values()).join('; '),
    })
    for (const [key, value] of Object.entries(config.headers.toJSON()))
      headers.set(key, String(value))
    const http = await import('node:http')
    const response = await new Promise<{ status: number; data: string }>(
      (resolve, reject) => {
        const req = http.request(
          'http://localhost:' +
            Number(process.env.SPENDID_TEST_PORT) +
            '/api/' +
            config.url?.replace(/^\//, ''),
          {
            method: config.method,
            headers: Object.fromEntries(headers.entries()),
          },
          (res) => {
            for (const raw of res.headers['set-cookie'] ?? []) {
              const value = raw.split(';')[0]
              cookies.set(value.split('=')[0], value)
            }
            let text = ''
            res.on('data', (chunk) => (text += chunk))
            res.on('end', () =>
              resolve({ status: res.statusCode!, data: text }),
            )
          },
        )
        req.on('error', reject)
        req.end(config.data)
      },
    )
    const data = response.data
    if (response.status >= 400) throw Error(response.status + ' ' + data)
    return {
      config,
      data,
      status: response.status,
      statusText: '',
      headers: {},
    }
  }
  return { default: axios }
})
HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}
it.skipIf(!process.env.SPENDID_TEST_SESSION)(
  'saves real entries',
  async () => {
    render(
      <Provider store={store}>
        <MemoryRouter>
          <App />
        </MemoryRouter>
      </Provider>,
    )
    async function save(label: string, values: Record<string, string>) {
      const scope =
        label === 'Correct'
          ? within(screen.getByText('ATM').closest('details')!)
          : screen
      fireEvent.click(await scope.findByText(label))
      const dialog = within(screen.getByRole('dialog'))
      for (const [field, value] of Object.entries(values))
        fireEvent.change(dialog.getByLabelText(field), { target: { value } })
      fireEvent.click(dialog.getByText('Save'))
      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    }
    await save('Add account', {
      Name: 'Wallet',
      'Opening balance (₹)': '500.00',
    })
    await screen.findByText('Wallet')
    fireEvent.click(screen.getByText('Categories'))
    await save('Add category', { Name: 'Food' })
    await screen.findByText('Food')
    fireEvent.click(screen.getByText('Payees'))
    await save('Add payee', { Name: 'Cafe' })
    await screen.findByText('Cafe')
    fireEvent.click(screen.getByText('Transactions'))
    await save('New transaction', {
      Description: 'Lunch',
      'Total amount (₹)': '90.50',
    })
    fireEvent.click(await screen.findByText('Lunch'))
    await save('Refund', { 'Total amount (₹)': '10.50' })
    await screen.findByText('Refund · Lunch')
    fireEvent.click(screen.getByText('Accounts'))
    await screen.findAllByText('₹420.00')
    await save('Add account', { Name: 'Cash', Type: 'CASH' })
    await screen.findByText('Cash')
    fireEvent.click(screen.getByText('Transactions'))
    fireEvent.click(await screen.findByText('New transaction'))
    const form = within(screen.getByRole('dialog'))
    const change = (label: string, value: string) =>
      fireEvent.change(form.getByLabelText(label), { target: { value } })
    change('Type', 'TRANSFER')
    change(
      'To account',
      (
        form.getByText('Cash', {
          selector: 'select[name=destination] option',
        }) as HTMLOptionElement
      ).value,
    )
    change('Description', 'ATM')
    change('Total amount (₹)', '20')
    fireEvent.click(form.getByText('Save'))
    fireEvent.click(await screen.findByText('ATM'))
    await save('Correct', {
      'Total amount (₹)': '25',
      Reason: 'Checked receipt',
    })
    await screen.findByText('₹25.00')
    fireEvent.click(screen.getByText('Accounts'))
    await screen.findByText('₹395.00')
    await screen.findByText('₹420.00')
  },
  15000,
)
