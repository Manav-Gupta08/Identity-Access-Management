import { Moon, Sun } from 'lucide-react'
import { type ReactNode, Suspense, useEffect } from 'react'
import { Outlet } from 'react-router'
import { IconButton } from '@/components/Button'
import { Spinner } from '@/components/Feedback'
import { useTheme } from '@/stores/theme'
import { Logo } from './Logo'

export function ThemeButton() {
  const { theme, toggle } = useTheme()
  return (
    <IconButton
      icon={theme === 'dark' ? Sun : Moon}
      label={theme === 'dark' ? 'Use light theme' : 'Use dark theme'}
      onClick={toggle}
    />
  )
}

/** The frame around everything that happens before someone is inside the application. */
export function AuthLayout() {
  return (
    <div className="flex min-h-dvh flex-col">
      <header className="flex items-center justify-between px-5 py-4 sm:px-8">
        <Logo />
        <ThemeButton />
      </header>
      <main className="flex flex-1 justify-center px-5 pt-[8vh] pb-16">
        <div className="w-full max-w-sm">
          <Suspense fallback={<Spinner />}>
            <Outlet />
          </Suspense>
        </div>
      </main>
    </div>
  )
}

/** Heading, content and closing links shared by the pages in this layout. */
export function AuthPage({
  title,
  description,
  children,
  footer,
}: {
  title: string
  description?: ReactNode
  children?: ReactNode
  footer?: ReactNode
}) {
  useEffect(() => {
    document.title = `${title} · Identity and Access Management`
  }, [title])
  return (
    <>
      <h1 className="text-2xl font-semibold tracking-tight text-balance">{title}</h1>
      {description && <div className="mt-2 text-muted">{description}</div>}
      {children && <div className="mt-7 grid gap-4">{children}</div>}
      {footer && <div className="mt-7 grid gap-2 text-muted">{footer}</div>}
    </>
  )
}

export const linkStyle = 'font-medium text-primary-text underline-offset-4 hover:underline'
