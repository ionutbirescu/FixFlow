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
