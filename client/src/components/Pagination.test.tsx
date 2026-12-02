import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'
import { Pagination } from './Pagination'

const linkTo = (page: number) => `/reports?page=${page}`

function renderPagination(page: number, totalPages: number) {
  return render(
    <MemoryRouter>
      <Pagination page={page} totalPages={totalPages} linkTo={linkTo} />
    </MemoryRouter>,
  )
}

describe('Pagination', () => {
  it('shows nothing when everything fits on one page', () => {
    const { container } = renderPagination(1, 1)
    expect(container).toBeEmptyDOMElement()
  })

  it('links to the next page from the first, with no way back', () => {
    renderPagination(1, 3)
    const pages = screen.getByRole('navigation', { name: 'Pages' })

    expect(within(pages).getByText('Page 1 of 3')).toHaveAttribute('aria-current', 'page')
    expect(within(pages).getByRole('link', { name: 'Next' })).toHaveAttribute('href', '/reports?page=2')
    expect(within(pages).queryByRole('link', { name: 'Previous' })).not.toBeInTheDocument()
    expect(within(pages).getByText('Previous')).toHaveAttribute('aria-disabled', 'true')
  })

  it('links both ways from a middle page', () => {
    renderPagination(2, 3)
    expect(screen.getByRole('link', { name: 'Previous' })).toHaveAttribute('href', '/reports?page=1')
    expect(screen.getByRole('link', { name: 'Next' })).toHaveAttribute('href', '/reports?page=3')
  })

  it('has no Next on the last page', () => {
    renderPagination(3, 3)
    expect(screen.queryByRole('link', { name: 'Next' })).not.toBeInTheDocument()
    expect(screen.getByText('Next')).toHaveAttribute('aria-disabled', 'true')
  })
})
