const escape = (value) =>
  String(value).replace(/[&<>"']/g, (character) => `&#${character.charCodeAt(0)};`)

const invoices = [
  { number: 'INV-1041', customer: 'Harbor Coffee', amount: '€1,280.00' },
  { number: 'INV-1042', customer: 'Pine & Sons', amount: '€460.50' },
  { number: 'INV-1043', customer: 'Studio Lumen', amount: '€3,905.00' },
]

const action = (session, path, label, look = '') =>
  `<form method="post" action="${path}"><input type="hidden" name="csrf" value="${session.csrf}"><button class="${look}">${label}</button></form>`

function signedOut({ issuer }) {
  return `
    <h1>Invoices</h1>
    <p>This application has no user accounts of its own. It relies on the identity provider at ${escape(issuer)}.</p>
    <p><a class="button" href="/login">Sign in with your work account</a></p>`
}

function signedIn({ session }) {
  const { claims } = session
  const permissions = claims.permissions ?? []
  const list = permissions.includes('invoices.read')
    ? `<table>
        <thead><tr><th>Invoice</th><th>Customer</th><th class="end">Amount</th></tr></thead>
        <tbody>${invoices
          .map(
            ({ number, customer, amount }) =>
              `<tr><td>${number}</td><td>${escape(customer)}</td><td class="end">${amount}</td></tr>`,
          )
          .join('')}</tbody>
      </table>
      ${
        session.approved
          ? '<p>All invoices are approved.</p>'
          : permissions.includes('invoices.approve')
            ? action(session, '/invoices/approve', 'Approve all', 'primary')
            : '<p>Your role can view invoices but not approve them.</p>'
      }`
    : '<p>Your roles do not include viewing invoices.</p>'
  return `
    <h1>Hello, ${escape(claims.name ?? claims.email ?? claims.sub)}</h1>
    <p>Roles here: ${(claims.roles ?? []).map(escape).join(', ') || 'none'}</p>
    ${list}
    <h2>What the identity provider told this application</h2>
    <pre>${escape(JSON.stringify(claims, null, 2))}</pre>
    <div class="row">
      ${session.tokens.refresh_token ? action(session, '/refresh', 'Refresh access') : ''}
      ${action(session, '/logout', 'Sign out')}
    </div>`
}

export const page = (view) => `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Demo invoices</title>
  <link rel="stylesheet" href="/style.css">
</head>
<body><main>
  ${view.problem ? `<p class="problem" role="alert">${escape(view.problem)}</p>` : ''}
  ${view.session ? signedIn(view) : view.problem ? '<p><a href="/">Back to the start</a></p>' : signedOut(view)}
</main></body>
</html>`

export const style = `
:root { color-scheme: light dark; font: 16px/1.5 system-ui, sans-serif; }
main { max-width: 42rem; margin: 10vh auto; padding: 0 1.25rem; }
h1 { font-size: 1.6rem; margin: 0 0 .5rem; }
h2 { font-size: 1rem; margin: 2.5rem 0 .5rem; }
table { width: 100%; border-collapse: collapse; margin: 1.5rem 0; }
th, td { text-align: left; padding: .5rem 0; border-bottom: 1px solid light-dark(#ddd, #333); }
.end { text-align: right; font-variant-numeric: tabular-nums; }
pre { overflow-x: auto; padding: 1rem; border-radius: 6px; background: light-dark(#f4f4f5, #1c1c1f); font-size: .85rem; }
button, .button { display: inline-block; font: inherit; padding: .45rem .9rem; border-radius: 6px; border: 1px solid light-dark(#bbb, #555); background: transparent; color: inherit; cursor: pointer; text-decoration: none; }
.primary, .button { background: #0f766e; border-color: #0f766e; color: #fff; }
.row { display: flex; gap: .5rem; }
.problem { padding: .75rem 1rem; border-left: 3px solid #dc2626; background: light-dark(#fef2f2, #2a1616); }
`
