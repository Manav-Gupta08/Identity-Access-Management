import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { SignInChart } from './charts/SignInChart'
import { niceScale } from './charts/scale'
import { ConfirmDialog } from './Dialog'
import { TextField } from './Field'
import { ListInput } from './ListInput'
import { Menu } from './Menu'
import { Table } from './Table'

describe('TextField', () => {
  it('announces its error and hint with the input', () => {
    render(<TextField label="Email" hint="Your work address" error="Enter an address" />)
    const input = screen.getByRole('textbox', { name: 'Email' })
    expect(input).toBeInvalid()
    expect(input).toHaveAccessibleDescription('Your work address Enter an address')
  })
})

describe('Menu', () => {
  const setup = () => {
    const select = vi.fn<(item: string) => void>()
    render(
      <Menu
        trigger={(props) => (
          <button type="button" {...props}>
            More
          </button>
        )}
        items={[
          { label: 'Suspend', onSelect: () => select('suspend') },
          { label: 'Unlock', disabled: true, onSelect: () => select('unlock') },
          { label: 'Remove', onSelect: () => select('remove') },
        ]}
      />,
    )
    return { select, user: userEvent.setup() }
  }

  it('works with the keyboard alone and skips disabled items', async () => {
    const { select, user } = setup()
    await user.tab()
    await user.keyboard('{Enter}')
    expect(screen.getByRole('menuitem', { name: 'Suspend' })).toHaveFocus()
    await user.keyboard('{ArrowDown}')
    expect(screen.getByRole('menuitem', { name: 'Remove' })).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(select).toHaveBeenCalledExactlyOnceWith('remove')
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
  })

  it('returns focus to its button on Escape', async () => {
    const { user } = setup()
    await user.click(screen.getByRole('button', { name: 'More' }))
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('menu')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'More' })).toHaveFocus()
  })
})

describe('ListInput', () => {
  function Example() {
    const [value, setValue] = useState<string[]>(['openid'])
    return (
      <ListInput
        label="Scopes"
        value={value}
        onChange={setValue}
        check={(entry) => (entry.includes('*') ? 'No wildcards' : undefined)}
      />
    )
  }
  const entries = () =>
    within(screen.getByRole('list', { name: 'Scopes' }))
      .getAllByRole('listitem')
      .map((item) => item.textContent)

  it('adds several values at once without duplicates', async () => {
    const user = userEvent.setup()
    render(<Example />)
    await user.type(screen.getByRole('textbox', { name: 'Scopes' }), 'email openid profile{Enter}')
    expect(entries()).toEqual(['openid', 'email', 'profile'])
    await user.click(screen.getByRole('button', { name: 'Remove email' }))
    expect(entries()).toEqual(['openid', 'profile'])
  })

  it('explains a refused value and keeps it for correction', async () => {
    const user = userEvent.setup()
    render(<Example />)
    const input = screen.getByRole('textbox', { name: 'Scopes' })
    await user.type(input, 'all*{Enter}')
    expect(input).toHaveAccessibleDescription('No wildcards')
    expect(input).toHaveValue('all*')
    expect(entries()).toEqual(['openid'])
  })
})

describe('ConfirmDialog', () => {
  it('blocks a second click while the action runs', () => {
    render(
      <ConfirmDialog
        title="Delete?"
        action="Delete"
        busy
        onConfirm={vi.fn<() => void>()}
        onClose={vi.fn<() => void>()}
      >
        <p>Gone for good.</p>
      </ConfirmDialog>,
    )
    expect(
      within(screen.getByRole('dialog')).getByRole('button', { name: 'Delete' }),
    ).toBeDisabled()
  })
})

describe('Table', () => {
  const columns = [{ header: 'Name', cell: (row: { name: string }) => row.name }]
  const shared = {
    label: 'People',
    columns,
    rowKey: (row: { name: string }) => row.name,
    empty: 'Nobody',
  }

  it('tells loading, empty and failed apart', () => {
    const { rerender } = render(<Table {...shared} rows={undefined} />)
    expect(screen.getByRole('table', { name: 'People' })).toHaveAttribute('aria-busy', 'true')
    rerender(<Table {...shared} rows={[]} />)
    expect(screen.getByText('Nobody')).toBeInTheDocument()
    rerender(<Table {...shared} rows={undefined} error={new Error('x')} />)
    expect(screen.getByRole('alert')).toHaveTextContent('could not be loaded')
  })
})

describe('SignInChart', () => {
  const hour = 3_600_000
  const start = Math.floor(Date.now() / hour) * hour
  const buckets = Array.from({ length: 6 }, (_, index) => ({
    start: new Date(start - (6 - index) * hour).toISOString(),
    succeeded: index * 3,
    failed: index === 5 ? 2 : 0,
  }))

  it('can be read with the arrow keys', async () => {
    const user = userEvent.setup()
    render(<SignInChart buckets={buckets} />)
    await user.tab()
    await user.tab()
    expect(screen.getByRole('img', { name: /15 succeeded, 2 failed/ })).toHaveFocus()
    await user.keyboard('{ArrowLeft}')
    expect(screen.getByRole('img', { name: /12 succeeded, 0 failed/ })).toHaveFocus()
  })

  it('offers the same numbers as a table', async () => {
    const user = userEvent.setup()
    render(<SignInChart buckets={buckets} />)
    await user.click(screen.getByRole('button', { name: 'Show table' }))
    const rows = within(screen.getByRole('table', { name: 'Sign-ins over time' })).getAllByRole(
      'row',
    )
    expect(rows).toHaveLength(buckets.length + 1)
    expect(rows[1]).toHaveTextContent(/152$/)
  })

  it('uses round tick values that cover the data', () => {
    expect(niceScale(0)).toEqual({ ticks: [0, 1], max: 1 })
    expect(niceScale(7).ticks).toEqual([0, 2, 4, 6, 8])
    expect(niceScale(130).ticks).toEqual([0, 50, 100, 150])
  })
})
