import { useQueryClient } from '@tanstack/react-query'
import { Dialog } from '@/components/Dialog'
import { sessionQuery } from '@/services/session'
import { useStepUp } from '@/stores/stepUp'
import { StepUpForm } from './StepUpForm'

/** Opens whenever the server refuses a request until the person confirms who they are. */
export function StepUpDialog() {
  const { open, settle } = useStepUp()
  const client = useQueryClient()
  if (!open) return null
  return (
    <Dialog
      title="Confirm it is you"
      description="This change is sensitive, so it needs a recent proof of your identity."
      onClose={() => settle(false)}
    >
      <StepUpForm
        onDone={() => {
          settle(true)
          void client.invalidateQueries({ queryKey: sessionQuery.queryKey })
        }}
      />
    </Dialog>
  )
}
