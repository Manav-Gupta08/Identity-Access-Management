import { type QueryKey, useMutation, useQueryClient } from '@tanstack/react-query'
import { messageOf } from '@/services/problems'
import { toast } from '@/stores/toasts'

interface ActionOptions<Input, Output> {
  run: (input: Input) => Promise<Output>
  /** Cached data the action makes outdated. */
  refresh?: QueryKey[]
  done?: string | ((output: Output, input: Input) => string)
  onDone?: (output: Output, input: Input) => void
  /** Leaves showing the error to the caller, for forms and dialogs that have a place for it. */
  quiet?: boolean
}

/** A write to the server: runs it, refreshes what it changed and reports the outcome. */
export function useAction<Input = void, Output = void>({
  run,
  refresh = [],
  done,
  onDone,
  quiet = false,
}: ActionOptions<Input, Output>) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: run,
    onSuccess: async (output, input) => {
      await Promise.all(refresh.map((queryKey) => client.invalidateQueries({ queryKey })))
      if (done) toast.success(typeof done === 'string' ? done : done(output, input))
      onDone?.(output, input)
    },
    onError: (error) => {
      if (!quiet) toast.error(messageOf(error))
    },
  })
}
