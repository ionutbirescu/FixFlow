import { useEffect, useState } from 'react'
import { errorMessage, isApiError } from '../api/errors'
import { getMachineHistory } from '../api/machines'
import type { MaintenanceEventDto } from '../api/types'

export type MachineHistoryState =
  | { status: 'loading' }
  | { status: 'not-found' }
  | { status: 'error'; message: string }
  | { status: 'ready'; events: MaintenanceEventDto[] }

/** A machine's maintenance log, newest first (`GET /machines/{id}/history` on S2). */
export function useMachineHistory(id: string): MachineHistoryState {
  const [state, setState] = useState<{ id: string; value: MachineHistoryState } | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    getMachineHistory(id, { signal: controller.signal }).then(
      (events) => setState({ id, value: { status: 'ready', events } }),
      (error: unknown) => {
        if (controller.signal.aborted) return
        // 400: not even a UUID
        const value: MachineHistoryState =
          isApiError(error, 404) || isApiError(error, 400)
            ? { status: 'not-found' }
            : { status: 'error', message: errorMessage(error, "Couldn't load the maintenance history.") }
        setState({ id, value })
      },
    )
    return () => controller.abort()
  }, [id])

  // A result for another machine is stale: this one is still loading
  return state?.id === id ? state.value : { status: 'loading' }
}
