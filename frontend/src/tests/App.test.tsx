// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react'
import { Provider } from 'react-redux'
import { MemoryRouter } from 'react-router-dom'
import { api } from '../services/api'
import { store } from '../store'
import { money } from '../lib/format'
import App from '../App'
import * as auth from '../services/auth'

HTMLDialogElement.prototype.showModal = function () {
  this.open = true
}
HTMLDialogElement.prototype.close = function () {
  this.open = false
}
afterEach(() => {
  cleanup()
  store.dispatch(api.util.resetApiState())
  vi.restoreAllMocks()
})
function mount() {
  render(
    <Provider store={store}>
      <MemoryRouter initialEntries={['/accounts']}>
        <App />
      </MemoryRouter>
    </Provider>,
  )
}
it('protects accounts until sign-in', async () => {
  vi.spyOn(auth, 'loginState').mockResolvedValue('signedOut')
  mount()
  expect((await screen.findByRole('link')).getAttribute('href')).toBe(
    '/oauth2/authorization/google',
  )
  expect(screen.queryByText('Total balance · INR')).toBeNull()
})
it('navigates and signs out without leaving balances on screen', async () => {
  vi.spyOn(auth, 'loginState').mockResolvedValue({
    userId: 'test',
    csrfHeader: 'header',
    csrfToken: 'test',
  })
  vi.spyOn(auth, 'logout').mockResolvedValue()
  vi.spyOn(auth, 'request').mockImplementation(async (_, url) =>
    url.startsWith('reports')
      ? {
          selected: {
            flow: { income: '0.00', expenses: '0.00', netCashFlow: '0.00' },
          },
        }
      : url === 'accounts'
        ? { accounts: [], totalBalance: '123456.78' }
        : url.startsWith('transactions')
          ? { items: [], hasMore: false }
          : [],
  )
  mount()
  await screen.findByText('₹1,23,456.78')
  fireEvent.click(screen.getByText('Transactions'))
  await screen.findByText('No transactions found')
  fireEvent.click(screen.getByText('Sign out'))
  await screen.findByText('Continue with Google')
  expect(screen.queryByText('Transactions')).toBeNull()
})
it('formats decimal strings without losing paise', () => {
  expect(money('999999999999999.99')).toBe('₹99,99,99,99,99,99,999.99')
  expect(money('-0.05')).toBe('₹-0.05')
})
it('reuses the request key after connection failure', async () => {
  vi.spyOn(auth, 'loginState').mockResolvedValue({
    userId: 'test',
    csrfHeader: 'header',
    csrfToken: 'test',
  })
  const keys: string[] = []
  vi.spyOn(auth, 'request').mockImplementation(async (_, url, write) => {
    if (write) {
      keys.push(write.key)
      if (keys.length === 1) throw Error()
      return { id: 'saved' }
    }
    return url.startsWith('reports')
      ? {
          selected: {
            flow: { income: '0.00', expenses: '0.00', netCashFlow: '0.00' },
          },
        }
      : url === 'accounts'
        ? { accounts: [], totalBalance: '0.00' }
        : []
  })
  mount()
  fireEvent.click(await screen.findByText('Add account'))
  const form = within(screen.getByRole('dialog'))
  fireEvent.change(form.getByLabelText('Name'), {
    target: { value: 'Savings' },
  })
  fireEvent.click(form.getByText('Save'))
  await form.findByRole('alert')
  fireEvent.click(form.getByText('Save'))
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  expect(keys).toEqual([expect.any(String), keys[0]])
})
