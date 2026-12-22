# Security policy

This extension rewrites the links of Keycloak's password reset and account emails, so we take security reports
seriously.

## Reporting a vulnerability

**Please do not open a public issue.** Report it privately through
[GitHub private vulnerability reporting](https://github.com/cloud-iam/Keycloak-URL-Shortener/security/advisories/new).

Please include:

- the extension version and the Keycloak version
- the email and realm configuration needed to reproduce (an exported realm is ideal)
- the steps to reproduce, and what an attacker gains

## What happens next

1. We acknowledge your report within 3 business days.
2. We confirm the issue and agree on a fix and a disclosure date with you. We aim to release a fix within 30 days for serious issues.
3. We release the fix, then publish a GitHub security advisory (with a CVE when relevant). We credit you in the advisory unless you prefer otherwise.

## Supported versions

Only the latest release receives security fixes. The extension supports Keycloak 26.8.3 and later.

## Scope

In scope: anything that makes a short link redirect anywhere other than the realm's action-token endpoint, lets
someone guess, enumerate or obtain a short link they didn't receive, makes a short link outlive its action token,
gets the extension to store content it didn't take from a genuine action link, or leaks a short link or its target.

The [security model](README.md#security-model) describes what the extension relies on, such as a fixed hostname and
a rate limit at the reverse proxy.
