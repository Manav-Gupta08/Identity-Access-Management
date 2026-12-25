export function Logo() {
  return (
    <span className="inline-flex items-center gap-2.5">
      <svg viewBox="0 0 32 32" className="size-7 shrink-0" aria-hidden>
        <rect width="32" height="32" rx="8" className="fill-primary" />
        <g fill="none" stroke="#fff" strokeWidth="2" strokeLinejoin="round" strokeLinecap="round">
          <path d="M16 6.5 24 9.6v6.1c0 4.9-3.3 8.3-8 9.8-4.7-1.5-8-4.9-8-9.8V9.6z" />
          <path d="M16 16v4.2" />
        </g>
        <circle cx="16" cy="14" r="2.4" fill="#fff" />
      </svg>
      <span className="text-[13px] leading-[1.15rem] font-semibold tracking-tight">
        Identity and
        <br /> Access Management
      </span>
    </span>
  )
}
