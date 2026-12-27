// @vitest-environment jsdom
import { it, expect, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { Provider } from 'react-redux'
import { store } from '../store'
import { api } from '../services/api'
import * as client from '../services/auth'
import Reports from '../pages/reports/Reports'

it('changes the selected date without leaving stale totals, including a refund-only month', async () => {
  const flow = {
    income: '0.00',
    expenses: '0.00',
    netCashFlow: '0.00',
    inflow: '0.00',
    outflow: '0.00',
    refunds: '0.00',
    transfersOut: '0.00',
    eventPayments: '0.00',
    eventExpenseShare: '0.00',
    eventContributions: '0.00',
    eventCollections: '0.00',
    loanPrincipalIn: '0.00',
    loanPrincipalOut: '0.00',
    interestReceived: '0.00',
    interestPaid: '0.00',
  }
  const previous = {
    from: '2025-01-01',
    to: '2025-01-31',
    flow,
    categories: [],
  }
  const spy = vi
    .spyOn(client, 'request')
    .mockImplementation(async (_, url) => ({
      previous,
      selected: url.endsWith('2025-02-14')
        ? {
            from: '2025-02-01',
            to: '2025-02-28',
            flow: {
              ...flow,
              expenses: '-0.05',
              refunds: '0.05',
              netCashFlow: '0.05',
              inflow: '0.05',
            },
            categories: [
              { kind: 'EXPENSE', id: null, name: null, amount: '-0.05' },
            ],
          }
        : { ...previous, from: '2025-03-01' },
    }))
  try {
    render(
      <Provider store={store}>
        <MemoryRouter>
          <Reports
            user="owner"
            data={{
              accounts: [],
              categories: [],
              payees: [],
              totalBalance: '0.00',
            }}
            overview={false}
            open={() => {}}
          />
        </MemoryRouter>
      </Provider>,
    )
    await screen.findByText('No expenses in this period.')
    const input = screen.getByLabelText('Date in period')
    fireEvent.change(input, { target: { value: '2025-02-14' } })
    await screen.findByText('Uncategorized')
    expect(spy).toHaveBeenCalledWith(
      'owner',
      'reports?period=MONTH&date=2025-02-14',
    )
    expect(screen.getAllByText('₹-0.05')).toHaveLength(3)
    expect(screen.getByText('View transactions').getAttribute('href')).toBe(
      '/transactions?from=2025-02-01&to=2025-02-28',
    )
    fireEvent.change(input, { target: { value: '' } })
    expect(screen.queryByText('Uncategorized')).toBeNull()
  } finally {
    cleanup()
    spy.mockRestore()
    store.dispatch(api.util.resetApiState())
  }
})
