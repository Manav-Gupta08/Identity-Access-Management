import { describe, expect, it } from 'vitest'
import { operationsByResource } from './openapi'

describe('operationsByResource', () => {
  it('groups operations and resolves their schemas', () => {
    const groups = operationsByResource({
      paths: {
        '/api/v1/users/{id}/roles': {
          put: {
            operationId: 'replaceRoles_1',
            'x-access': 'users.roles.manage',
            'x-step-up': true,
            parameters: [
              {
                name: 'id',
                in: 'path',
                required: true,
                schema: { type: 'string', format: 'uuid' },
              },
            ],
            requestBody: {
              content: {
                'application/json': { schema: { $ref: '#/components/schemas/ReplaceRoles' } },
              },
            },
            responses: { 204: {} },
          },
        },
        '/api/v1/applications': { get: { operationId: 'list', responses: { 200: {} } } },
      },
      components: {
        schemas: {
          ReplaceRoles: {
            type: 'object',
            required: ['roleIds'],
            properties: { roleIds: { type: 'array', items: { type: 'string', format: 'uuid' } } },
          },
        },
      },
    })
    expect(groups.map(([resource]) => resource)).toEqual(['applications', 'users'])
    expect(groups[1]?.[1][0]).toMatchObject({
      method: 'PUT',
      title: 'Replace roles',
      access: 'users.roles.manage',
      stepUp: true,
      status: '204',
      parameters: [{ name: 'id', type: 'uuid', required: true, place: 'path' }],
      body: [{ name: 'roleIds', type: 'uuid[]', required: true }],
      response: [],
    })
  })
})
