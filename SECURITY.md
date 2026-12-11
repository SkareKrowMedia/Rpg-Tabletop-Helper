# Security policy

## Reporting a vulnerability

Please do not open a public issue for a security problem.

Report it privately through GitHub:

1. Open the repository's **Security** tab.
2. Choose **Report a vulnerability**.
3. Describe the problem, the steps to reproduce it, and the version you tested.

You can expect an acknowledgement within a few days. This is a small volunteer project, so a fix
may take longer. Please give us time to release a fix before you disclose the problem.

## Scope

The app runs on a local network and stores its data in a SQLite file on the host. These areas
matter most:

- player and GM tokens, and join approval;
- what one player can read (Scriptora, Bestiary, towns, notes, messages);
- the service worker's offline cache, which must stay scoped per person;
- the host's TLS certificate and the one-time GM console link.

## Supported versions

The latest release is the supported version. Older releases may not get fixes.
