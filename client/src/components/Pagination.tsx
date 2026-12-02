import { Link } from 'react-router'

interface PaginationProps {
  /** The current page, from 1 */
  page: number
  totalPages: number
  /** The link to a page, e.g. the same URL with `?page=` changed */
  linkTo(page: number): string
}

/** Previous and Next links around "Page 2 of 5". Links, so each page has its own URL and Back works. */
export function Pagination({ page, totalPages, linkTo }: PaginationProps) {
  if (totalPages <= 1) return null
  return (
    <nav className="pagination" aria-label="Pages">
      {page > 1 ? (
        <Link className="button button-small" to={linkTo(page - 1)} rel="prev">
          Previous
        </Link>
      ) : (
        <span className="button button-small" aria-disabled="true">
          Previous
        </span>
      )}
      <span className="pagination-at" aria-current="page">
        Page {page} of {totalPages}
      </span>
      {page < totalPages ? (
        <Link className="button button-small" to={linkTo(page + 1)} rel="next">
          Next
        </Link>
      ) : (
        <span className="button button-small" aria-disabled="true">
          Next
        </span>
      )}
    </nav>
  )
}
