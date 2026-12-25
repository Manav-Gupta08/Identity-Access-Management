import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { Button } from '@/components/Button'
import { DialogActions } from '@/components/Dialog'
import { Notice } from '@/components/Feedback'
import { CheckField, SelectField, TextAreaField, TextField } from '@/components/Field'
import { showProblem } from '@/services/problems'
import type { ApplicationSettings, ApplicationType, AuthMethod } from '@/services/types'
import { methodNames } from './labels'

const schema = z.object({
  name: z.string().trim().min(1, 'Enter a name').max(120, 'Use at most 120 characters'),
  description: z.string().trim().max(500, 'Use at most 500 characters'),
  launchUrl: z
    .string()
    .trim()
    .max(2048, 'This address is too long')
    .regex(/^$|^https?:\/\/\S+$/, 'Enter an address starting with http:// or https://'),
  audience: z
    .string()
    .trim()
    .max(255, 'Use at most 255 characters')
    .regex(/^[^\s"<>\\]*$/, 'Leave out spaces and quotes'),
  assignmentRequired: z.boolean(),
  requiredAssuranceLevel: z.enum(['1', '2']),
  allowedAuthMethods: z.array(z.enum(['PASSWORD', 'TOTP', 'RECOVERY_CODE', 'PASSKEY'])),
})
type Input = z.infer<typeof schema>

/** Settings shared by registering and editing an application. */
export function ApplicationForm({
  type,
  initial,
  action,
  busy,
  onSubmit,
  onCancel,
}: {
  type: ApplicationType
  initial?: ApplicationSettings
  action: string
  busy: boolean
  onSubmit: (settings: ApplicationSettings, onError: (error: unknown) => void) => void
  onCancel?: () => void
}) {
  const form = useForm<Input>({
    resolver: zodResolver(schema),
    defaultValues: {
      name: initial?.name ?? '',
      description: initial?.description ?? '',
      launchUrl: initial?.launchUrl ?? '',
      audience: initial?.audience ?? '',
      assignmentRequired: initial?.assignmentRequired ?? false,
      requiredAssuranceLevel: initial?.requiredAssuranceLevel === 2 ? '2' : '1',
      allowedAuthMethods: initial?.allowedAuthMethods ?? [],
    },
  })
  const { errors, isDirty } = form.formState
  const people = type !== 'MACHINE'
  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={form.handleSubmit((input) =>
        onSubmit(
          {
            ...input,
            description: input.description || undefined,
            launchUrl: input.launchUrl || undefined,
            audience: input.audience || undefined,
            requiredAssuranceLevel: Number(input.requiredAssuranceLevel),
          } as ApplicationSettings,
          (error) => showProblem(error, form),
        ),
      )}
    >
      {errors.root?.message && <Notice tone="danger" text={errors.root.message} />}
      <TextField
        label="Name"
        autoComplete="off"
        error={errors.name?.message}
        {...form.register('name')}
      />
      <TextAreaField
        label="Description (optional)"
        rows={2}
        error={errors.description?.message}
        {...form.register('description')}
      />
      {people && (
        <TextField
          label="Start address (optional)"
          hint="Where members land when they open the application from their account."
          type="url"
          placeholder="https://app.example.com"
          error={errors.launchUrl?.message}
          {...form.register('launchUrl')}
        />
      )}
      <TextField
        label="API audience (optional)"
        hint="Goes into the aud claim of access tokens. The client ID is used when this is empty."
        placeholder="https://api.example.com"
        error={errors.audience?.message}
        {...form.register('audience')}
      />
      {people && (
        <>
          <CheckField
            label="Only for assigned members"
            hint="Members need a role in this application to sign in to it."
            {...form.register('assignmentRequired')}
          />
          <SelectField
            label="Sign-in strength"
            hint="Members below this level are asked for a second factor before they continue."
            {...form.register('requiredAssuranceLevel')}
          >
            <option value="1">Any accepted sign-in</option>
            <option value="2">Two factors or a passkey</option>
          </SelectField>
          <fieldset className="grid gap-2">
            <legend className="mb-1.5 text-[13px] font-medium">
              Accept only sign-ins that used (optional)
            </legend>
            <div className="grid gap-2 sm:grid-cols-2">
              {(Object.keys(methodNames) as AuthMethod[]).map((method) => (
                <CheckField
                  key={method}
                  label={methodNames[method]}
                  value={method}
                  {...form.register('allowedAuthMethods')}
                />
              ))}
            </div>
            <p className="text-[13px] text-muted">With nothing selected, every method counts.</p>
          </fieldset>
        </>
      )}
      <DialogActions>
        {onCancel && <Button onClick={onCancel}>Cancel</Button>}
        <Button type="submit" variant="primary" busy={busy} disabled={Boolean(initial) && !isDirty}>
          {action}
        </Button>
      </DialogActions>
    </form>
  )
}
