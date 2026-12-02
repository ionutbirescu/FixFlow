import { useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'

/** Navigation state that shows a one-time notice on the next page: "Deleted CNC Lathe 01." */
export interface FlashState {
  notice: string
}

export function flash(notice: string): FlashState {
  return { notice }
}

/**
 * The notice the previous page sent with `navigate(to, { state: flash('…') })`, or `null`. It is read once,
 * then taken out of the history entry, so a reload or coming Back doesn't show it again.
 */
export function useFlash(): string | null {
  const location = useLocation()
  const navigate = useNavigate()
  const [notice] = useState(() => {
    const value = (location.state as Partial<FlashState> | null)?.notice
    return typeof value === 'string' ? value : null
  })

  // Once: the replace changes `location` again, and the notice must stay on screen until the page changes
  const cleared = useRef(false)
  useEffect(() => {
    if (!notice || cleared.current) return
    cleared.current = true
    navigate(location, { replace: true, state: null })
  }, [notice, navigate, location])

  return notice
}
