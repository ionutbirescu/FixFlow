import { isRouteErrorResponse, Link, useRouteError } from 'react-router'

/**
 * The router's error boundary: shown when a page throws while rendering. `framed` is the one inside the app's
 * frame, so the menu stays and the user can go elsewhere. Without it, it stands alone, for a crash in the frame
 * itself or on the login page.
 */
export function ErrorPage({ framed = false }: { framed?: boolean }) {
  const error = useRouteError()
  const detail = isRouteErrorResponse(error)
    ? `${error.status} ${error.statusText}`
    : error instanceof Error
      ? error.message
      : null

  const content = (
    <>
      <h1>Something went wrong</h1>
      <p>
        {framed
          ? 'This page crashed. Reload it, or pick another page from the menu.'
          : 'The page crashed. Reload to try again.'}
      </p>
      {detail && <pre className="error-detail">{detail}</pre>}
      <div className="form-actions">
        <button className="button button-primary" type="button" onClick={() => window.location.reload()}>
          Reload
        </button>
        {framed && (
          <Link className="button" to="/reports">
            Back to reports
          </Link>
        )}
      </div>
    </>
  )

  return framed ? (
    <section className="page-message">{content}</section>
  ) : (
    <main className="panel page-message">{content}</main>
  )
}
