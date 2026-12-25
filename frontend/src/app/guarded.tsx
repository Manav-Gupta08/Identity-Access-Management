import { Lock } from 'lucide-react'
import type { ComponentType } from 'react'
import { EmptyState } from '@/components/Feedback'
import { PageHeader } from '@/components/Panel'
import { useCan } from '@/hooks/useSession'

/** Shows a screen only to people allowed to load its data, and says so plainly to everyone else. */
export function guarded(Page: ComponentType, permission: string): ComponentType {
  return function GuardedPage() {
    const can = useCan()
    if (can(permission)) return <Page />
    return (
      <>
        <PageHeader title="No access" />
        <EmptyState icon={Lock} title="You do not have access to this page">
          It needs the <code className="font-mono text-[13px]">{permission}</code> permission. An
          administrator of your organization can grant it.
        </EmptyState>
      </>
    )
  }
}
