import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { Button } from '@/components/Button'
import { Dialog, DialogActions } from '@/components/Dialog'
import { Notice } from '@/components/Feedback'
import { TextField } from '@/components/Field'
import { useAction } from '@/hooks/useAction'
import { useEnter } from '@/hooks/useSession'
import { http } from '@/services/http'
import { showProblem } from '@/services/problems'
import { auth } from '@/services/session'
import { organizationSchema, type OrganizationInput, slugify } from './organizationForm'

export function NewOrganizationDialog({ onClose }: { onClose: () => void }) {
  const enter = useEnter()
  const form = useForm<OrganizationInput>({
    resolver: zodResolver(organizationSchema),
    defaultValues: { name: '', slug: '' },
  })
  const { errors, dirtyFields } = form.formState
  const create = useAction({
    run: async (input: OrganizationInput) => {
      await http.post('/api/v1/auth/organizations', input)
      return auth.switchOrganization(input.slug)
    },
    quiet: true,
    done: (_, { name }) => `${name} is ready`,
    onDone: () => {
      onClose()
      void enter('/')
    },
  })
  return (
    <Dialog
      title="New organization"
      description="You become its owner. Members, applications and policies are kept apart from your other organizations."
      onClose={onClose}
    >
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          create.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Name"
          autoComplete="organization"
          error={errors.name?.message}
          {...form.register('name', {
            onChange: (event) => {
              if (!dirtyFields.slug) form.setValue('slug', slugify(event.target.value))
            },
          })}
        />
        <TextField
          label="Identifier"
          hint="Appears in sign-in links and cannot be changed later."
          autoComplete="off"
          error={errors.slug?.message}
          {...form.register('slug')}
        />
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={create.isPending}>
            Create organization
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}
