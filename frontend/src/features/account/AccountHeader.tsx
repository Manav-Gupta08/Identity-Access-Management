import { PageHeader } from '@/components/Panel'
import { Tabs } from '@/components/Tabs'
import { useSession } from '@/hooks/useSession'

export function AccountHeader() {
  const { requiredActions } = useSession()
  return (
    <>
      <PageHeader title="My account" description="Your profile, sign-in methods and access." />
      {requiredActions.length === 0 && (
        <Tabs
          label="My account"
          items={[
            { to: '/account', label: 'Profile' },
            { to: '/account/security', label: 'Security' },
            { to: '/account/sessions', label: 'Sessions' },
            { to: '/account/applications', label: 'Applications' },
            { to: '/account/activity', label: 'Sign-in history' },
          ]}
        />
      )}
    </>
  )
}
