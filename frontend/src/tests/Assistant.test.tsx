// @vitest-environment jsdom
import { afterEach, expect, it, vi } from 'vitest'
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { Assistant } from '../components/custom/Assistant'
import * as auth from '../services/auth'

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})
const draft = { kind: 'EXPENSE', description: 'Lunch' }
const provider = { destination: 'api.openai.com', model: 'test' }
const preview = {
  ...provider,
  data: { description: 'Lunch', categories: ['Food'] },
}

it('requires separate approval and application without submitting the transaction', async () => {
  const send = vi
    .spyOn(auth, 'request')
    .mockResolvedValueOnce({ preview })
    .mockResolvedValueOnce({ suggestion: { id: 'food', name: 'Food' } })
  const apply = vi.fn()
  const save = vi.fn()
  render(
    <form onSubmit={save}>
      <Assistant user="user" task={draft} apply={apply} />
    </form>,
  )
  expect(send).not.toHaveBeenCalled()
  fireEvent.click(screen.getByText(/Preview AI/))
  await screen.findByText('Lunch')
  expect(screen.getByText('Food')).toBeTruthy()
  expect(send.mock.calls[0][2]?.body).toEqual(draft)
  fireEvent.click(screen.getByText('Send to AI'))
  const use = await screen.findByText('Use Food')
  expect(send.mock.calls[1][2]?.body).toEqual({ ...draft, approved: preview })
  expect(apply).not.toHaveBeenCalled()
  fireEvent.click(use)
  expect(apply).toHaveBeenCalledWith('food')
  expect(save).not.toHaveBeenCalled()
})

it('discards previews on edit or cancellation', async () => {
  const send = vi.spyOn(auth, 'request').mockResolvedValue({ preview })
  const view = render(<Assistant user="user" task={draft} />)
  fireEvent.click(screen.getByText(/Preview AI/))
  fireEvent.click(await screen.findByText('Cancel'))
  expect(send).toHaveBeenCalledTimes(1)
  fireEvent.click(screen.getByText(/Preview AI/))
  await screen.findByText('Send to AI')
  view.rerender(
    <Assistant user="user" task={{ ...draft, description: 'Taxi' }} />,
  )
  expect(screen.queryByText('Send to AI')).toBeNull()
  expect(send).toHaveBeenCalledTimes(2)
})

it('shows exact monthly totals before requesting a highlight and clears failed approvals', async () => {
  const data = {
    previousMonth: '2025-01',
    selectedMonth: '2025-02',
    totalsINR: [{ metric: 'Income', selected: '10.01', previous: '1.20' }],
  }
  const send = vi
    .spyOn(auth, 'request')
    .mockResolvedValueOnce({ preview: { ...provider, data } })
    .mockRejectedValueOnce(new Error('private'))
  render(<Assistant user="user" task={{ month: '2025-02' }} />)
  fireEvent.click(screen.getByText(/Preview AI/))
  await screen.findByText('10.01')
  expect(screen.getByText('1.20')).toBeTruthy()
  expect(send.mock.calls[0][1]).toBe('assistant/insights')
  fireEvent.click(screen.getByText('Send to AI'))
  await screen.findByText(/fresh preview/)
  expect(screen.queryByText('Send to AI')).toBeNull()
  expect(screen.queryByText('private')).toBeNull()
})
