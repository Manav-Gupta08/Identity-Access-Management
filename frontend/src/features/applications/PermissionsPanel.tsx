import { zodResolver } from '@hookform/resolvers/zod'
import { useQuery } from '@tanstack/react-query'
import { ListChecks, Plus } from 'lucide-react'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { ConfirmDialog, Dialog, DialogActions } from '@/components/Dialog'
import { EmptyState, Notice } from '@/components/Feedback'
import { TextField } from '@/components/Field'
import { Panel } from '@/components/Panel'
import { Table } from '@/components/Table'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { http } from '@/services/http'
import { messageOf, showProblem } from '@/services/problems'
import { queries } from '@/services/queries'
import type { Permission } from '@/services/types'

const refresh = [['permissions'], ['roles']]

/** What people can be allowed to do inside one application. Its roles combine these. */
export function PermissionsPanel({ applicationId }: { applicationId: string }) {
  const can = useCan()
  const manage = can('applications.manage')
  const permissions = useQuery(queries.permissions(applicationId))
  const [adding, setAdding] = useState(false)
  const [removing, setRemoving] = useState<Permission>()
  const remove = useAction({
    run: (permission: Permission) =>
      http.delete(
        `/api/v1/applications/${applicationId}/permissions/${encodeURIComponent(permission.key)}`,
      ),
    refresh,
    done: 'Permission removed',
    onDone: () => setRemoving(undefined),
    quiet: true,
  })
  return (
    <Panel
      title="Permissions"
      description="Sent to the application in the permissions claim when it asks for the roles scope."
      flush
      actions={
        manage && (
          <Button size="sm" icon={Plus} onClick={() => setAdding(true)}>
            Add permission
          </Button>
        )
      }
    >
      <Table
        label="Permissions"
        rows={permissions.data}
        rowKey={(permission) => permission.key}
        error={permissions.error}
        retry={() => void permissions.refetch()}
        columns={[
          {
            header: 'Key',
            cell: (permission) => <code className="font-mono text-[13px]">{permission.key}</code>,
          },
          { header: 'Description', cell: (permission) => permission.description },
          {
            header: 'Actions',
            quiet: true,
            cell: (permission) =>
              manage && (
                <span className="flex justify-end">
                  <Button size="sm" variant="ghost" onClick={() => setRemoving(permission)}>
                    Remove
                  </Button>
                </span>
              ),
          },
        ]}
        empty={
          <EmptyState icon={ListChecks} title="No permissions defined">
            Define what can be done in this application, then group it into roles.
          </EmptyState>
        }
      />
      {adding && <AddPermission applicationId={applicationId} onClose={() => setAdding(false)} />}
      {removing && (
        <ConfirmDialog
          title={`Remove ${removing.key}?`}
          action="Remove permission"
          danger
          busy={remove.isPending}
          error={remove.error ? messageOf(remove.error) : undefined}
          onConfirm={() => remove.mutate(removing)}
          onClose={() => setRemoving(undefined)}
        >
          <p>Every role that includes it loses it immediately.</p>
        </ConfirmDialog>
      )}
    </Panel>
  )
}

const schema = z.object({
  key: z
    .string()
    .trim()
    .max(100, 'Use at most 100 characters')
    .regex(
      /^[a-z][a-z0-9_-]*(\.[a-z0-9_-]+)+$/,
      'Use dotted lowercase words such as invoices.read',
    ),
  description: z
    .string()
    .trim()
    .min(1, 'Describe what it allows')
    .max(255, 'Use at most 255 characters'),
})

function AddPermission({ applicationId, onClose }: { applicationId: string; onClose: () => void }) {
  const form = useForm({
    resolver: zodResolver(schema),
    defaultValues: { key: '', description: '' },
  })
  const { errors } = form.formState
  const add = useAction({
    run: (input: z.infer<typeof schema>) =>
      http.post(`/api/v1/applications/${applicationId}/permissions`, input),
    refresh,
    done: 'Permission added',
    onDone: onClose,
    quiet: true,
  })
  return (
    <Dialog title="Add permission" onClose={onClose}>
      <form
        noValidate
        className="grid gap-4"
        onSubmit={form.handleSubmit((input) =>
          add.mutate(input, { onError: (error) => showProblem(error, form) }),
        )}
      >
        {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
        <TextField
          label="Key"
          placeholder="invoices.read"
          autoComplete="off"
          error={errors.key?.message}
          {...form.register('key')}
        />
        <TextField
          label="Description"
          placeholder="View invoices"
          autoComplete="off"
          error={errors.description?.message}
          {...form.register('description')}
        />
        <DialogActions>
          <Button onClick={onClose}>Cancel</Button>
          <Button type="submit" variant="primary" busy={add.isPending}>
            Add permission
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  )
}
