import { PageHeader } from '@/components/Panel'
import { Tabs } from '@/components/Tabs'
import type { ReactNode } from 'react'

export function SecurityHeader({ actions }: { actions?: ReactNode }) {
  return (
    <>
      <PageHeader
        title="Security center"
        description="Sign-ins, suspicious activity and every administrative change."
        actions={actions}
      />
      <Tabs
        label="Security center"
        items={[
          { to: '/security', label: 'Overview' },
          { to: '/security/audit', label: 'Audit log' },
          { to: '/security/sign-ins', label: 'Sign-in history' },
        ]}
      />
    </>
  )
}
