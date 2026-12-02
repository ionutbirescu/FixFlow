import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { EmptyState, Loading, LoadError } from './PageStates'

describe('Loading', () => {
  it('is a status message with a loading bar', () => {
    const { container } = render(<Loading>Loading the reports…</Loading>)
    expect(screen.getByRole('status')).toHaveTextContent('Loading the reports…')
    expect(container.querySelector('.progress')).toHaveAttribute('aria-hidden', 'true')
  })
})

describe('EmptyState', () => {
  it('shows the title, the explanation and the action', () => {
    render(
      <EmptyState title="No reports yet" action={<button type="button">Report a fault</button>}>
        Photograph a faulty machine.
      </EmptyState>,
    )
    expect(screen.getByText('No reports yet')).toBeInTheDocument()
    expect(screen.getByText('Photograph a faulty machine.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Report a fault' })).toBeInTheDocument()
  })

  it('leaves out what it isn’t given', () => {
    const { container } = render(<EmptyState title="Nothing here" />)
    expect(container.querySelector('.empty-state-text')).toBeNull()
    expect(container.querySelector('.empty-state-action')).toBeNull()
  })
})

describe('LoadError', () => {
  it('is an alert with the message, and Try again calls back', async () => {
    const onRetry = vi.fn()
    render(<LoadError message="Can't reach the server." onRetry={onRetry} />)

    expect(screen.getByRole('alert')).toHaveTextContent("Can't reach the server.")
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(onRetry).toHaveBeenCalledOnce()
  })
})
