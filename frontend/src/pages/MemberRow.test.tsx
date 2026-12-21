import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { Member } from '../api'
import { MemberRow } from './MemberRow'

const child: Member = { id: 'c1', familyId: 'f1', name: 'Kid', email: 'kid@example.com', role: 'CHILD', color: '#00ff00' }

afterEach(() => {
  cleanup()
  vi.restoreAllMocks()
})

const renderRow = (props: { isParent: boolean; isSelf: boolean }) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ul>
        <MemberRow member={child} {...props} />
      </ul>
    </QueryClientProvider>,
  )

const ok = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status })

describe('MemberRow', () => {
  it('lets a parent edit a member via PATCH', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok(200, { ...child, name: 'Kiddo' }))
    renderRow({ isParent: true, isSelf: false })
    fireEvent.click(screen.getByText('Edit'))
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Kiddo' } })
    fireEvent.click(screen.getByText('Save'))
    await waitFor(() => expect(fetchMock).toHaveBeenCalled())
    const [url, init] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/family/members/c1')
    expect(init?.method).toBe('PATCH')
    expect(JSON.parse(init?.body as string).name).toBe('Kiddo')
  })

  it('only removes after confirmation and shows API errors', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(ok(409, { detail: 'Cannot remove the last parent' }))
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    renderRow({ isParent: true, isSelf: false })
    fireEvent.click(screen.getByText('Remove'))
    expect(fetchMock).not.toHaveBeenCalled()
    fireEvent.click(screen.getByText('Remove'))
    expect(confirm).toHaveBeenCalledTimes(2)
    expect((await screen.findByRole('alert')).textContent).toBe('Cannot remove the last parent')
    expect(fetchMock.mock.calls[0][1]?.method).toBe('DELETE')
  })

  it('limits non-parents to editing themselves, without role or removal', () => {
    renderRow({ isParent: false, isSelf: true })
    expect(screen.queryByText('Remove')).toBeNull()
    expect(screen.queryByText('Reset password')).toBeNull()
    fireEvent.click(screen.getByText('Edit'))
    expect(screen.queryByLabelText('Role')).toBeNull()
  })
})
