import { useQuery } from '@tanstack/react-query'
import { Plus, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { Button, IconButton } from '@/components/Button'
import { Dialog, DialogActions } from '@/components/Dialog'
import { ErrorState, Notice, Spinner } from '@/components/Feedback'
import { CheckField, SelectField, TextAreaField, TextField } from '@/components/Field'
import { useAction } from '@/hooks/useAction'
import { useCan } from '@/hooks/useSession'
import { http } from '@/services/http'
import { messageOf } from '@/services/problems'
import { queries } from '@/services/queries'
import type { AccessPolicy, AccessPolicyInput, Condition } from '@/services/types'
import {
  attributeName,
  fromConditions,
  operatorNames,
  operatorsFor,
  type Rule,
  ruleProblem,
  type RuleSet,
  toConditions,
  valueHint,
} from './conditions'

const APPLICATION_ACCESS = 'application.access'
const CUSTOM = 'custom'
const CUSTOM_PREFIX = 'user.attributes.'
const newRule: Rule = { attribute: 'user.department', operator: 'EQUALS', value: '' }

export function PolicyDialog({ policy, onClose }: { policy?: AccessPolicy; onClose: () => void }) {
  const can = useCan()
  const vocabulary = useQuery(queries.vocabulary)
  const permissions = useQuery({ ...queries.permissions(), enabled: can('roles.read') })
  const applications = useQuery({
    ...queries.applications({ size: 100 }),
    enabled: can('applications.read'),
  })

  const stored = policy
    ? fromConditions(policy.conditions)
    : { match: 'all' as const, rules: [newRule] }
  const [name, setName] = useState(policy?.name ?? '')
  const [description, setDescription] = useState(policy?.description ?? '')
  const [effect, setEffect] = useState(policy?.effect ?? 'DENY')
  const [target, setTarget] = useState<'applications' | 'management'>(
    !policy || policy.actions.includes(APPLICATION_ACCESS) ? 'applications' : 'management',
  )
  const [applicationId, setApplicationId] = useState(policy?.applicationId ?? '')
  const [actions, setActions] = useState(
    policy?.actions.filter((action) => action !== APPLICATION_ACCESS) ?? [],
  )
  const [ruleSet, setRuleSet] = useState<RuleSet | undefined>(stored)
  const [json, setJson] = useState(
    policy && !stored ? JSON.stringify(policy.conditions, null, 2) : '',
  )
  const [enabled, setEnabled] = useState(policy?.enabled ?? true)
  const [problem, setProblem] = useState<string>()

  const save = useAction({
    run: (input: AccessPolicyInput) =>
      policy
        ? http.put<AccessPolicy>(`/api/v1/access-policies/${policy.id}`, {
            ...input,
            version: policy.version,
          })
        : http.post<AccessPolicy>('/api/v1/access-policies', input),
    refresh: [['policies']],
    done: policy ? 'Policy saved' : 'Policy created',
    onDone: onClose,
    quiet: true,
  })

  function submit() {
    let conditions: Condition
    if (ruleSet) {
      const broken = ruleSet.rules.map(ruleProblem).find(Boolean)
      if (broken) return setProblem(`A condition is incomplete. ${broken}.`)
      conditions = toConditions(ruleSet)
    } else {
      try {
        conditions = JSON.parse(json) as Condition
      } catch {
        return setProblem('The conditions are not valid JSON.')
      }
    }
    if (!name.trim()) return setProblem('Enter a name.')
    if (target === 'management' && actions.length === 0) {
      return setProblem('Choose at least one management action.')
    }
    setProblem(undefined)
    save.mutate({
      name: name.trim(),
      ...(description.trim() && { description: description.trim() }),
      effect: target === 'management' ? 'DENY' : effect,
      ...(target === 'applications' && applicationId && { applicationId }),
      actions: target === 'applications' ? [APPLICATION_ACCESS] : actions,
      conditions,
      enabled,
    })
  }

  const change = (index: number, update: Partial<Rule>) =>
    ruleSet &&
    setRuleSet({
      ...ruleSet,
      rules: ruleSet.rules.map((rule, other) => (other === index ? { ...rule, ...update } : rule)),
    })
  const error = problem ?? (save.error ? messageOf(save.error) : undefined)

  return (
    <Dialog title={policy ? `Edit ${policy.name}` : 'Create access policy'} onClose={onClose} wide>
      {vocabulary.isError ? (
        <ErrorState error={vocabulary.error} />
      ) : !vocabulary.data ? (
        <Spinner />
      ) : (
        <form
          noValidate
          className="grid gap-5"
          onSubmit={(event) => {
            event.preventDefault()
            submit()
          }}
        >
          {error && <Notice tone="danger" text={error} />}
          <div className="grid gap-4 sm:grid-cols-2">
            <TextField
              label="Name"
              autoComplete="off"
              maxLength={120}
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
            <TextField
              label="Description (optional)"
              autoComplete="off"
              maxLength={500}
              value={description}
              onChange={(event) => setDescription(event.target.value)}
            />
            <SelectField
              label="Controls"
              value={target}
              onChange={(event) => setTarget(event.target.value as typeof target)}
            >
              <option value="applications">Signing in to applications</option>
              {(permissions.data || target === 'management') && (
                <option value="management">Management of this organization</option>
              )}
            </SelectField>
            {target === 'applications' && (
              <>
                <SelectField
                  label="Effect"
                  hint={
                    effect === 'ALLOW'
                      ? 'Once an application has an allow policy, everyone else is kept out.'
                      : 'Keeps out everyone who matches, whatever else allows them.'
                  }
                  value={effect}
                  onChange={(event) => setEffect(event.target.value as typeof effect)}
                >
                  <option value="DENY">Deny when it matches</option>
                  <option value="ALLOW">Allow only when it matches</option>
                </SelectField>
                <SelectField
                  label="Application"
                  value={applicationId}
                  onChange={(event) => setApplicationId(event.target.value)}
                >
                  <option value="">All applications</option>
                  {policy?.applicationId && !applications.data && (
                    <option value={policy.applicationId}>{policy.applicationName}</option>
                  )}
                  {applications.data?.items.map((application) => (
                    <option key={application.id} value={application.id}>
                      {application.name}
                    </option>
                  ))}
                </SelectField>
              </>
            )}
          </div>
          {target === 'management' && (
            <fieldset>
              <legend className="mb-1.5 text-[13px] font-medium">Deny these actions</legend>
              <div className="grid max-h-56 gap-2 overflow-y-auto rounded-md border border-line p-4 sm:grid-cols-2">
                {permissions.data
                  // Restricting policy management could lock everyone out of undoing it.
                  ?.filter((permission) => !permission.key.startsWith('policies.'))
                  .map((permission) => (
                    <CheckField
                      key={permission.key}
                      label={<span className="font-normal">{permission.description}</span>}
                      checked={actions.includes(permission.key)}
                      onChange={(event) =>
                        setActions(
                          event.target.checked
                            ? [...actions, permission.key]
                            : actions.filter((action) => action !== permission.key),
                        )
                      }
                    />
                  ))}
              </div>
            </fieldset>
          )}

          <fieldset className="grid gap-3">
            <legend className="mb-1.5 flex w-full items-center justify-between text-[13px] font-medium">
              Conditions
              <button
                type="button"
                className="text-primary-text hover:underline"
                onClick={() => {
                  if (ruleSet) {
                    setJson(JSON.stringify(toConditions(ruleSet), null, 2))
                    setRuleSet(undefined)
                    return
                  }
                  try {
                    const parsed = fromConditions(JSON.parse(json) as Condition)
                    if (parsed) setRuleSet(parsed)
                    setProblem(parsed ? undefined : 'Nested conditions can only be edited as JSON.')
                  } catch {
                    setProblem('The conditions are not valid JSON.')
                  }
                }}
              >
                {ruleSet ? 'Edit as JSON' : 'Use the form'}
              </button>
            </legend>
            {ruleSet ? (
              <>
                <select
                  aria-label="How conditions combine"
                  className="control w-auto justify-self-start"
                  value={ruleSet.match}
                  onChange={(event) =>
                    setRuleSet({ ...ruleSet, match: event.target.value as 'all' | 'any' })
                  }
                >
                  <option value="all">All of these are true</option>
                  <option value="any">Any of these is true</option>
                </select>
                {ruleSet.rules.map((rule, index) => (
                  <RuleRow
                    // Rows have no identity of their own; they are only added at the end or removed.
                    // oxlint-disable-next-line react/no-array-index-key
                    key={index}
                    rule={rule}
                    attributes={vocabulary.data.attributes}
                    onChange={(update) => change(index, update)}
                    {...(ruleSet.rules.length > 1 && {
                      onRemove: () =>
                        setRuleSet({
                          ...ruleSet,
                          rules: ruleSet.rules.filter((_, other) => other !== index),
                        }),
                    })}
                  />
                ))}
                <Button
                  size="sm"
                  icon={Plus}
                  className="justify-self-start"
                  onClick={() => setRuleSet({ ...ruleSet, rules: [...ruleSet.rules, newRule] })}
                >
                  Add condition
                </Button>
              </>
            ) : (
              <TextAreaField
                label="Conditions as JSON"
                hint="Combine comparisons with all, any and not, up to six levels deep."
                className="[&_textarea]:font-mono [&_textarea]:text-[13px]"
                rows={10}
                spellCheck={false}
                value={json}
                onChange={(event) => setJson(event.target.value)}
              />
            )}
          </fieldset>
          <CheckField
            label="Enforce this policy"
            hint="Takes effect on the next request once saved."
            checked={enabled}
            onChange={(event) => setEnabled(event.target.checked)}
          />
          <DialogActions>
            <Button onClick={onClose}>Cancel</Button>
            <Button type="submit" variant="primary" busy={save.isPending}>
              {policy ? 'Save policy' : 'Create policy'}
            </Button>
          </DialogActions>
        </form>
      )}
    </Dialog>
  )
}

function RuleRow({
  rule,
  attributes,
  onChange,
  onRemove,
}: {
  rule: Rule
  attributes: string[]
  onChange: (update: Partial<Rule>) => void
  onRemove?: () => void
}) {
  const custom = rule.attribute.startsWith(CUSTOM_PREFIX)
  const operators = operatorsFor(rule.attribute)
  const choices = operators.includes(rule.operator) ? operators : [rule.operator, ...operators]
  return (
    <div className="grid gap-2 rounded-md border border-line p-3 sm:grid-cols-[1.2fr_0.8fr_1.4fr_auto]">
      <div className="grid content-start gap-2">
        <select
          aria-label="Attribute"
          className="control"
          value={custom ? CUSTOM : rule.attribute}
          onChange={(event) => {
            const attribute = event.target.value === CUSTOM ? CUSTOM_PREFIX : event.target.value
            onChange({ attribute, operator: operatorsFor(attribute)[0]! })
          }}
        >
          {attributes.map((attribute) => (
            <option key={attribute} value={attribute}>
              {attributeName(attribute)}
            </option>
          ))}
          <option value={CUSTOM}>Custom attribute</option>
        </select>
        {custom && (
          <input
            aria-label="Name of the custom attribute"
            className="control"
            placeholder="cost_center"
            value={rule.attribute.slice(CUSTOM_PREFIX.length)}
            onChange={(event) => onChange({ attribute: CUSTOM_PREFIX + event.target.value.trim() })}
          />
        )}
      </div>
      <select
        aria-label="Comparison"
        className="control"
        value={rule.operator}
        onChange={(event) => onChange({ operator: event.target.value })}
      >
        {choices.map((operator) => (
          <option key={operator} value={operator}>
            {operatorNames[operator] ?? operator}
          </option>
        ))}
      </select>
      <input
        aria-label="Value"
        className="control"
        placeholder={valueHint(rule.operator)}
        value={rule.value}
        onChange={(event) => onChange({ value: event.target.value })}
      />
      {onRemove && <IconButton icon={Trash2} label="Remove condition" onClick={onRemove} />}
    </div>
  )
}
