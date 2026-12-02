import { screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderApp, signInAs } from '../test/utils'

describe('AppLayout', () => {
  it('shows a technician their name, role and menu, with the current page selected', async () => {
    signInAs('tech1')
    renderApp('/machines')

    const nav = await screen.findByRole('navigation', { name: 'Main' })
    expect(within(nav).getAllByRole('link').map((link) => link.textContent)).toEqual(['Reports', 'New report', 'Machines'])
    expect(within(nav).getByRole('link', { name: 'Machines' })).toHaveAttribute('aria-current', 'page')
    expect(within(nav).getByRole('link', { name: 'Reports' })).not.toHaveAttribute('aria-current')

    const header = screen.getByRole('banner')
    expect(within(header).getByText('tech1')).toBeInTheDocument()
    expect(within(header).getByText('Technician')).toBeInTheDocument()
    expect(document.querySelector('.app')).toHaveAttribute('data-role', 'TECHNICIAN')
  })

  it('gives managers the Add user tab and their own colour', async () => {
    signInAs('manager1')
    renderApp('/reports')

    const nav = await screen.findByRole('navigation', { name: 'Main' })
    expect(within(nav).getByRole('link', { name: 'Add user' })).toHaveAttribute('href', '/users/new')
    expect(within(screen.getByRole('banner')).getByText('Manager')).toBeInTheDocument()
    expect(document.querySelector('.app')).toHaveAttribute('data-role', 'MANAGER')
  })

  it('keeps Reports selected only on the list, not on New report', async () => {
    signInAs('tech1')
    renderApp('/reports/new')

    const nav = await screen.findByRole('navigation', { name: 'Main' })
    expect(within(nav).getByRole('link', { name: 'New report' })).toHaveAttribute('aria-current', 'page')
    expect(within(nav).getByRole('link', { name: 'Reports' })).not.toHaveAttribute('aria-current')
  })

  it('signs out', async () => {
    signInAs('tech1')
    const { user } = renderApp('/reports')

    await user.click(await screen.findByRole('button', { name: 'Sign out' }))
    expect(await screen.findByRole('heading', { name: 'Sign in' })).toBeInTheDocument()
  })
})
