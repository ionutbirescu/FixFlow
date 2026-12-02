// The three states every page that loads data goes through before it has something to show:
// loading, empty, and failed. Use these rather than ad-hoc markup, so they look and sound the same everywhere.
import type { ReactNode } from 'react'

/**
 * A loading message over a running bar. It is announced at once, but only appears after a moment, so an
 * answer that comes quickly doesn't make the page flicker.
 */
export function Loading({ children }: { children: ReactNode }) {
  return (
    <div className="loading" role="status">
      <span>{children}</span>
      <div className="progress" aria-hidden="true" />
    </div>
  )
}

/** Nothing to show yet: what that means, and usually the way to change it. */
export function EmptyState({ title, children, action }: { title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="empty-state">
      <p className="empty-state-title">{title}</p>
      {children && <p className="empty-state-text">{children}</p>}
      {action && <div className="empty-state-action">{action}</div>}
    </div>
  )
}

/** A failed load, with a button to try again. */
export function LoadError({ message, onRetry }: { message: string; onRetry(): void }) {
  return (
    <div className="notice notice-error notice-row" role="alert">
      <span>{message}</span>
      <button className="button button-small" type="button" onClick={onRetry}>
        Try again
      </button>
    </div>
  )
}
