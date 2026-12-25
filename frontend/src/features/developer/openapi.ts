/** The parts of the OpenAPI document this page shows. */

interface Schema {
  $ref?: string
  type?: string
  format?: string
  enum?: string[]
  items?: Schema
  properties?: Record<string, Schema>
  required?: string[]
  additionalProperties?: Schema | boolean
}

interface RawOperation {
  tags?: string[]
  operationId?: string
  summary?: string
  description?: string
  parameters?: { name: string; in: string; required?: boolean; schema?: Schema }[]
  requestBody?: { content?: Record<string, { schema?: Schema }> }
  responses?: Record<string, { content?: Record<string, { schema?: Schema }> }>
  'x-access'?: string
  'x-step-up'?: boolean
}

export interface OpenApiDocument {
  paths: Record<string, Record<string, RawOperation>>
  components?: { schemas?: Record<string, Schema> }
}

export interface Property {
  name: string
  type: string
  required: boolean
}

export interface Operation {
  id: string
  method: string
  path: string
  title: string
  /** The permission it needs, or "self" for the caller's own account, or "public". */
  access: string
  /** Needs a recent identity confirmation, which only a person can give. */
  stepUp: boolean
  parameters: (Property & { place: string })[]
  body: Property[]
  response: Property[]
  responseType?: string
  status: string
}

const refName = (ref: string) => ref.slice(ref.lastIndexOf('/') + 1)

function typeOf(schema: Schema | undefined): string {
  if (!schema) return 'any'
  if (schema.$ref) return refName(schema.$ref)
  if (schema.enum) return schema.enum.join(' | ')
  if (schema.type === 'array') return `${typeOf(schema.items)}[]`
  if (schema.type === 'object' && typeof schema.additionalProperties === 'object') {
    return `map of ${typeOf(schema.additionalProperties)}`
  }
  return schema.format ?? schema.type ?? 'any'
}

function propertiesOf(document: OpenApiDocument, schema: Schema | undefined): Property[] {
  const target = schema?.type === 'array' ? schema.items : schema
  const resolved = target?.$ref ? document.components?.schemas?.[refName(target.$ref)] : target
  return Object.entries(resolved?.properties ?? {}).map(([name, property]) => ({
    name,
    type: typeOf(property),
    required: resolved?.required?.includes(name) ?? false,
  }))
}

const firstSchema = (content?: Record<string, { schema?: Schema }>) =>
  content && Object.values(content)[0]?.schema

/** "replaceRoles_1" becomes "Replace roles". */
function titleOf(operation: RawOperation): string {
  const words = (operation.summary ?? operation.operationId ?? '')
    .replace(/_\d+$/, '')
    .replaceAll(/([a-z])([A-Z])/g, '$1 $2')
    .toLowerCase()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

/** Groups operations by the resource they act on: /api/v1/users/{id}/roles belongs to "users". */
export function operationsByResource(document: OpenApiDocument): [string, Operation[]][] {
  const groups = new Map<string, Operation[]>()
  for (const [path, methods] of Object.entries(document.paths)) {
    const resource = path.replace(/^\/api\/v1\//, '').split('/')[0]!
    for (const [method, raw] of Object.entries(methods)) {
      const [status, response] = Object.entries(raw.responses ?? {}).find(([code]) =>
        code.startsWith('2'),
      ) ?? ['200', undefined]
      const schema = firstSchema(response?.content)
      const operation: Operation = {
        id: `${method} ${path}`,
        method: method.toUpperCase(),
        path,
        title: titleOf(raw),
        access: raw['x-access'] ?? 'self',
        stepUp: raw['x-step-up'] ?? false,
        parameters: (raw.parameters ?? []).map((parameter) => ({
          name: parameter.name,
          type: typeOf(parameter.schema),
          required: parameter.required ?? false,
          place: parameter.in,
        })),
        body: propertiesOf(document, firstSchema(raw.requestBody?.content)),
        response: propertiesOf(document, schema),
        ...(schema && { responseType: typeOf(schema) }),
        status,
      }
      groups.set(resource, [...(groups.get(resource) ?? []), operation])
    }
  }
  for (const operations of groups.values()) operations.sort((a, b) => a.path.localeCompare(b.path))
  return [...groups].toSorted(([a], [b]) => a.localeCompare(b))
}
