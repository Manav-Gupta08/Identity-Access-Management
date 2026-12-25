/** What the standard scopes mean, in the words shown to the person sharing their data. */
const descriptions: Record<string, string> = {
  openid: 'Confirm who you are',
  profile: 'See your name',
  email: 'See your email address',
  roles: 'See your roles and permissions in this application',
  offline_access: 'Keep access while you are not using it',
}

export const describeScope = (scope: string) => descriptions[scope] ?? scope
