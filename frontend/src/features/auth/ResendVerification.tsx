import { Button } from '@/components/Button'
import { Notice } from '@/components/Feedback'
import { useAction } from '@/hooks/useAction'
import { http } from '@/services/http'

export function ResendVerification({ email }: { email: string }) {
  const resend = useAction({ run: () => http.post('/api/v1/auth/email/resend', { email }) })
  return (
    <Notice
      tone="warning"
      title="Verify your email address first"
      text={
        resend.isSuccess
          ? `If ${email} still needs verifying, a new link is on its way.`
          : `We sent a link to ${email} when you registered.`
      }
    >
      {!resend.isSuccess && (
        <div className="mt-1.5">
          <Button size="sm" busy={resend.isPending} onClick={() => resend.mutate()}>
            Send a new link
          </Button>
        </div>
      )}
    </Notice>
  )
}
