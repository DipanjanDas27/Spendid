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
import { store } from '../store'
import App from '../App'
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
    let payload = config.data
    if (payload instanceof FormData) {
      const parts: string[] = []
      for (const [key, file] of payload.entries()) {
        if (typeof file === 'string') throw Error('Expected file')
        const text = await new Promise<string>((resolve, reject) => {
          const reader = new FileReader()
          reader.onload = () => resolve(String(reader.result))
          reader.onerror = reject
          reader.readAsText(file)
        })
        parts.push(
          '--boundary\r\nContent-Disposition: form-data; name="' +
            key +
            '"; filename="' +
            file.name +
            '"\r\nContent-Type: ' +
            file.type +
            '\r\n\r\n' +
            text +
            '\r\n',
        )
      }
      payload = parts.join('') + '--boundary--\r\n'
      headers.set('Content-Type', 'multipart/form-data; boundary=boundary')
    }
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
        req.end(payload)
      },
    )
    const data = response.data
    if (response.status >= 400)
      throw new axios.AxiosError(
        'Request failed',
        'ERR_BAD_REQUEST',
        config,
        undefined,
        {
          config,
          data: JSON.parse(data || '{}'),
          status: response.status,
          statusText: '',
          headers: {},
        },
      )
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
        <MemoryRouter initialEntries={['/accounts']}>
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
    async function submit(
      label: string,
      values: Record<string, string>,
      file?: File,
    ) {
      fireEvent.click(await screen.findByText(label))
      const dialog = within(screen.getByRole('dialog'))
      if (file)
        fireEvent.change(dialog.getByLabelText(/CSV or Excel/), {
          target: { files: [file] },
        })
      for (const [field, value] of Object.entries(values)) {
        const input = dialog.getByLabelText(field)
        const option =
          input instanceof HTMLSelectElement
            ? Array.from(input.options).find((o) => o.text === value)
            : null
        fireEvent.change(input, { target: { value: option?.value ?? value } })
      }
      // jsdom's file selection mock leaves its native required flag unsatisfied.
      if (file)
        fireEvent.submit(screen.getByRole('dialog').querySelector('form')!)
      else
        fireEvent.click(
          dialog.getByRole('button', {
            name: /^(Save|Upload for review|Confirm decision)$/,
          }),
        )
      await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    }
    fireEvent.click(screen.getByText('Shared events'))
    await submit('New event', { 'Event name': 'Trip' })
    await submit('Add person', { Name: 'Sam' })
    await screen.findByText(/Sam · Paid/)
    await submit('Add bill', {
      'What was it for?': 'Dinner',
      'Bill total (₹)': '60',
      'Who paid?': 'Me',
      Account: 'Wallet',
      'Split by': 'Equal shares',
    })
    await screen.findByText('Sam owes Me ₹30.00')
    await submit('Record payment', {
      'Who paid?': 'Sam',
      'Who received it?': 'Me',
      Account: 'Wallet',
      'Total paid (₹)': '10',
      'Dinner · ₹30.00 left': '10',
    })
    await screen.findByText('Sam owes Me ₹20.00')
    fireEvent.click(screen.getByText('Loans'))
    await submit('New loan', {
      Direction: 'I lent money',
      'New person': 'Jo',
      Account: 'Wallet',
      'Loan amount (₹)': '50',
    })
    await submit('Set due dates', { 'Due date 1': '2099-01-01' })
    await screen.findByText(/Next due 2099-01-01/)
    await submit('Record repayment', {
      Account: 'Wallet',
      'Toward loan (₹)': '15',
      'Interest (₹)': '2',
    })
    await screen.findByText(/₹35.00 left · ₹2.00 interest/)
    fireEvent.click(screen.getByText('Funds & budgets'))
    await submit('New fund', {
      'Fund name': 'Holiday',
      'Savings goal (₹, optional)': '200',
    })
    await submit('Move money', { Action: 'Set aside', 'Amount (₹)': '40' })
    await screen.findByText('Holiday · ₹40.00')
    await submit('Set budget', {
      'Expense category': 'Food',
      'Monthly limit (₹)': '100',
    })
    await screen.findByText('₹100.00 left')
    fireEvent.click(screen.getByText('Statements'))
    const date = new Date().toLocaleDateString('sv-SE', {
      timeZone: 'Asia/Kolkata',
    })
    await submit(
      'Upload statement',
      {
        Account: 'Wallet',
        'Date order': 'Year / month / day (2025-01-31)',
        Date: 'Date',
        Description: 'Description',
        'Money out': 'Debit',
        'Money in': 'Credit',
      },
      new File(
        ['Date,Description,Debit,Credit\n' + date + ',Lunch,90.50,'],
        'bank.csv',
        { type: 'text/csv' },
      ),
    )
    fireEvent.click(await screen.findByText(/#2 · Lunch/))
    await screen.findByText('Possible matches')
    await submit('Review row', {
      'What should happen?': 'Link an existing transaction',
      'Nearby transaction': date + ' · Lunch · ₹-90.50',
      'Why?': 'Same purchase',
    })
    await screen.findByText(/· LINKED/)
    fireEvent.click(screen.getByText('Accounts'))
    await screen.findByText('₹337.00')
    fireEvent.click(screen.getByText('Statements'))
    const file = new File(
      ['Date,Description,Debit,Credit\n' + date + ',Snacks,6.00,'],
      'snacks.csv',
      { type: 'text/csv' },
    )
    const mapping = {
      Account: 'Wallet',
      'Date order': 'Year / month / day (2025-01-31)',
      Date: 'Date',
      Description: 'Description',
      'Money out': 'Debit',
      'Money in': 'Credit',
    }
    await submit('Upload statement', mapping, file)
    fireEvent.click(await screen.findByText(/#2 · Snacks/))
    await submit('Review row', {
      'What should happen?': 'Record an expense',
      Category: 'Food',
      'Why?': 'Checked receipt',
    })
    await screen.findByText(/· CONFIRMED/)
    await submit('Upload statement', mapping, file)
    await screen.findByText(/· CONFIRMED/)
    const compare = screen.getByLabelText('Compare account')
    fireEvent.change(compare, {
      target: {
        value: (within(compare).getByText('Wallet') as HTMLOptionElement).value,
      },
    })
    await screen.findByText(/0 unresolved/)
    fireEvent.click(screen.getByText('Funds & budgets'))
    await submit('Set budget', {
      'Expense category': 'Food',
      'Monthly limit (₹)': '7',
    })
    await screen.findByText('80% used · ₹1.00 left')
    fireEvent.click(screen.getByText('Accounts'))
    await screen.findByText('₹331.00')
    fireEvent.click(screen.getByText('Loans'))
    await submit('New loan', {
      Direction: 'I borrowed money',
      'Existing person': 'Jo',
      Account: 'Wallet',
      'Loan amount (₹)': '25',
    })
    await screen.findByText(/Jo · Owes you ₹35.00 · You owe ₹25.00/)
    fireEvent.click(screen.getByText('Shared events'))
    await screen.findByText('Sam owes Me ₹20.00')
    fireEvent.click(screen.getByText('Add bill'))
    const split = within(screen.getByRole('dialog'))
    fireEvent.change(split.getByLabelText('Bill total (₹)'), {
      target: { value: '25' },
    })
    for (const [method, unit, values] of [
      ['PERCENTAGE', 'Share (%)', ['60', '40']],
      ['CUSTOM', 'Share (₹)', ['15', '10']],
    ] as const) {
      fireEvent.change(split.getByLabelText('Split by'), {
        target: { value: method },
      })
      split
        .getAllByLabelText(unit)
        .forEach((field, i) =>
          fireEvent.change(field, { target: { value: values[i] } }),
        )
      fireEvent.click(split.getByText('Preview shares'))
      await split.findByText('Sam · ₹10.00')
      await split.findByText('Me · ₹15.00')
    }
  },
  30000,
)
