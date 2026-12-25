import { useNavigate, useParams } from 'react-router'
import { PageHeader } from '@/components/Panel'
import { RoleManager } from './RoleManager'

export function RolesPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  return (
    <>
      <PageHeader
        title="Roles and permissions"
        description="What members may do in this organization. Roles for a single application live on that application's page."
      />
      <RoleManager
        {...(id && { selected: id })}
        onSelect={(role) => void navigate(role ? `/roles/${role}` : '/roles', { replace: true })}
      />
    </>
  )
}
