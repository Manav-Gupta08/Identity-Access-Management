import { create } from 'zustand'

interface StepUpState {
  open: boolean
  /** Opens the confirmation dialog, or joins the one already open. Resolves to whether it succeeded. */
  ask: () => Promise<boolean>
  settle: (confirmed: boolean) => void
}

let waiting: ((confirmed: boolean) => void)[] = []

export const useStepUp = create<StepUpState>((set) => ({
  open: false,
  ask: () =>
    new Promise<boolean>((resolve) => {
      waiting.push(resolve)
      set({ open: true })
    }),
  settle: (confirmed) => {
    const resolvers = waiting
    waiting = []
    set({ open: false })
    for (const resolve of resolvers) resolve(confirmed)
  },
}))
