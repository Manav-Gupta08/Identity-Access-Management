import { clsx } from 'clsx'
import { NavLink } from 'react-router'

/** Sections of one resource. Each has its own address, so they can be linked and revisited. */
export function Tabs({ label, items }: { label: string; items: { to: string; label: string }[] }) {
  return (
    <nav aria-label={label} className="mb-6 overflow-x-auto border-b border-line">
      <ul className="flex gap-5">
        {items.map((item) => (
          <li key={item.to}>
            <NavLink
              to={item.to}
              end
              className={({ isActive }) =>
                clsx(
                  '-mb-px block border-b-2 px-0.5 py-2.5 font-medium whitespace-nowrap transition-colors focus-visible:outline-offset-[-2px]',
                  isActive
                    ? 'border-primary text-text'
                    : 'border-transparent text-muted hover:text-text',
                )
              }
            >
              {item.label}
            </NavLink>
          </li>
        ))}
      </ul>
    </nav>
  )
}
