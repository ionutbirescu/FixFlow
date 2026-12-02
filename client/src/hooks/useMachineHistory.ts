import { useCallback, useEffect, useState } from 'react'
import { errorMessage, isApiError } from '../api/errors'
import { getMachineHistory } from '../api/machines'
import type { MaintenanceEventDto } from '../api/types'

export type MachineHistoryState =
  | { status: 'loading' }
  | { status: 'not-found' }
  | { status: 'error'; message: string }
  | { status: 'ready'; events: MaintenanceEventDto[] }

/** A machine's maintenance log, newest first (`GET /machines/{id}/history` on S2). */
export function useMachineHistory(id: string): MachineHistoryState & { retry(): void } {
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState<{ key: string; value: MachineHistoryState } | null>(null)
  const key = `${id}#${attempt}`

  useEffect(() => {
    const controller = new AbortController()
    getMachineHistory(id, { signal: controller.signal }).then(
      (events) => setState({ key, value: { status: 'ready', events } }),
      (error: unknown) => {
        if (controller.signal.aborted) return
        // 400: not even a UUID
        const value: MachineHistoryState =
          isApiError(error, 404) || isApiError(error, 400)
            ? { status: 'not-found' }
            : { status: 'error', message: errorMessage(error, "Couldn't load the maintenance history.") }
        setState({ key, value })
      },
    )
    return () => controller.abort()
  }, [id, key])

  const retry = useCallback(() => setAttempt((count) => count + 1), [])
  // A result for another machine, or from before a retry, is stale: this one is still loading
  return { ...(state?.key === key ? state.value : { status: 'loading' }), retry }
}
